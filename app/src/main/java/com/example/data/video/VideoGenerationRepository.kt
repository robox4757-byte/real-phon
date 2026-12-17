package com.example.data.video

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.data.ai.AiRepository
import com.example.data.local.VideoProjectDao
import com.example.data.local.VideoProjectEntity
import com.example.data.local.VideoProjectStatus
import com.example.domain.ClipSummaryItem
import com.example.domain.CommandParser
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.File
import java.util.concurrent.TimeUnit

data class VideoApiConfigStatus(
    val isConfigured: Boolean,
    val baseUrl: String,
    val missingReason: String? = null
)

class VideoGenerationRepository(
    private val context: Context,
    private val videoProjectDao: VideoProjectDao,
    private val aiRepository: AiRepository,
    private val stitcher: Mp4ClipStitcher = Mp4ClipStitcher()
) {
    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val clipListType = Types.newParameterizedType(List::class.java, ClipSummaryItem::class.java)
    private val clipListAdapter = moshi.adapter<List<ClipSummaryItem>>(clipListType)

    private val okHttpClient: OkHttpClient by lazy {
        val logger = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
        }
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .addInterceptor(logger)
            .build()
    }

    fun observeProjects(): Flow<List<VideoProjectEntity>> = videoProjectDao.observeProjects()

    fun getApiConfigStatus(): VideoApiConfigStatus {
        val key = runCatching { BuildConfig.VIDEO_API_KEY }.getOrDefault("").trim()
        val rawUrl = runCatching { BuildConfig.VIDEO_API_BASE_URL }.getOrDefault("").trim()
        val normalizedUrl = if (rawUrl.endsWith("/")) rawUrl else "$rawUrl/"

        val keyMissing = key.isEmpty() || key == PLACEHOLDER_API_KEY
        val urlPlaceholder = rawUrl.isEmpty() || rawUrl.contains("your-video-provider.com", ignoreCase = true)

        return when {
            keyMissing && urlPlaceholder -> VideoApiConfigStatus(
                isConfigured = false,
                baseUrl = normalizedUrl,
                missingReason = "VIDEO_API_KEY and VIDEO_API_BASE_URL are set to template placeholders. Configure both in the AI Studio Secrets panel."
            )
            keyMissing -> VideoApiConfigStatus(
                isConfigured = false,
                baseUrl = normalizedUrl,
                missingReason = "VIDEO_API_KEY is missing. Add your video provider API key in the AI Studio Secrets panel."
            )
            urlPlaceholder -> VideoApiConfigStatus(
                isConfigured = false,
                baseUrl = normalizedUrl,
                missingReason = "VIDEO_API_BASE_URL is still using the placeholder URL. Set your video provider endpoint in the AI Studio Secrets panel."
            )
            else -> VideoApiConfigStatus(
                isConfigured = true,
                baseUrl = normalizedUrl
            )
        }
    }

    fun decodeClips(json: String): List<ClipSummaryItem> {
        return runCatching { clipListAdapter.fromJson(json).orEmpty() }.getOrDefault(emptyList())
    }

    suspend fun deleteProject(project: VideoProjectEntity) {
        withContext(Dispatchers.IO) {
            project.outputFilePath?.let { path ->
                runCatching { File(path).delete() }
            }
            videoProjectDao.deleteProjectById(project.id)
        }
    }

    suspend fun generateVideoProject(
        prompt: String,
        totalSeconds: Int,
        resolution: String = "1080p"
    ): VideoProjectEntity = withContext(Dispatchers.IO) {
        val clampedSeconds = totalSeconds.coerceIn(
            CommandParser.MIN_TOTAL_SECONDS,
            CommandParser.MAX_TOTAL_SECONDS
        )
        val storyboard = aiRepository.buildStoryboardPlan(prompt, clampedSeconds)
        val clipItems = storyboard.clips.map {
            ClipSummaryItem(
                clipIndex = it.clipIndex,
                durationSeconds = it.durationSeconds,
                status = "PLANNED",
                scenePrompt = it.scenePrompt
            )
        }.toMutableList()

        var project = VideoProjectEntity(
            prompt = prompt,
            totalSeconds = clampedSeconds,
            resolution = resolution,
            clipCount = clipItems.size,
            completedClips = 0,
            clipsSummaryJson = clipListAdapter.toJson(clipItems),
            status = VideoProjectStatus.PLANNING.name,
            statusDetail = "Planned ${clipItems.size} consistent clip(s) totaling ${clampedSeconds}s."
        )
        val insertedId = videoProjectDao.insertProject(project)
        project = project.copy(id = insertedId)

        val configStatus = getApiConfigStatus()
        if (!configStatus.isConfigured) {
            val updatedClips = clipItems.map { it.copy(status = "CONFIG_REQUIRED") }
            val blockedProject = project.copy(
                clipsSummaryJson = clipListAdapter.toJson(updatedClips),
                status = VideoProjectStatus.CONFIG_REQUIRED.name,
                statusDetail = configStatus.missingReason ?: "Video API credentials not configured."
            )
            videoProjectDao.updateProject(blockedProject)
            return@withContext blockedProject
        }

        val apiKey = BuildConfig.VIDEO_API_KEY.trim()
        val api = createApiClient(configStatus.baseUrl)
        val tempFiles = mutableListOf<File>()

        try {
            val bearer = "Bearer $apiKey"
            for (index in clipItems.indices) {
                val clip = clipItems[index]
                clipItems[index] = clip.copy(status = "RENDERING")
                project = project.copy(
                    status = VideoProjectStatus.RENDERING.name,
                    statusDetail = "Rendering clip ${clip.clipIndex}/${clipItems.size} (${clip.durationSeconds}s)...",
                    clipsSummaryJson = clipListAdapter.toJson(clipItems)
                )
                videoProjectDao.updateProject(project)

                val createResp = api.generateClip(
                    bearerToken = bearer,
                    request = VideoGenerateRequest(
                        prompt = clip.scenePrompt,
                        duration = clip.durationSeconds,
                        resolution = resolution
                    )
                )
                val taskId = createResp.id
                    ?: throw IllegalStateException("Provider did not return a task ID for clip ${clip.clipIndex}.")

                val videoUrl = pollForClipUrl(api, bearer, taskId, clip.clipIndex)
                val tempClipFile = File(context.cacheDir, "temp_clip_${insertedId}_${clip.clipIndex}.mp4")
                downloadFile(videoUrl, tempClipFile)
                tempFiles.add(tempClipFile)

                clipItems[index] = clip.copy(status = "DOWNLOADED")
                project = project.copy(
                    completedClips = index + 1,
                    statusDetail = "Downloaded clip ${clip.clipIndex}/${clipItems.size}.",
                    clipsSummaryJson = clipListAdapter.toJson(clipItems)
                )
                videoProjectDao.updateProject(project)
            }

            project = project.copy(
                status = VideoProjectStatus.STITCHING.name,
                statusDetail = "Stitching ${tempFiles.size} clip(s) into LowKey_AI_Video_${insertedId}.mp4..."
            )
            videoProjectDao.updateProject(project)

            val videosDir = File(context.filesDir, "videos").apply { mkdirs() }
            val outputFile = File(videosDir, "LowKey_AI_Video_${insertedId}.mp4")
            stitcher.stitchClips(tempFiles, outputFile)

            val stitchedClips = clipItems.map { it.copy(status = "STITCHED") }
            val completed = project.copy(
                clipsSummaryJson = clipListAdapter.toJson(stitchedClips),
                status = VideoProjectStatus.COMPLETED.name,
                statusDetail = "Saved ${outputFile.name} (${clampedSeconds}s, ${clipItems.size} clip(s)).",
                outputFilePath = outputFile.absolutePath
            )
            videoProjectDao.updateProject(completed)
            completed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Video generation failed", e)
            val failed = project.copy(
                status = VideoProjectStatus.FAILED.name,
                statusDetail = e.localizedMessage ?: "Video generation failed."
            )
            videoProjectDao.updateProject(failed)
            failed
        } finally {
            tempFiles.forEach { file -> runCatching { file.delete() } }
        }
    }

    private suspend fun pollForClipUrl(
        api: VideoProviderApi,
        bearer: String,
        taskId: String,
        clipIndex: Int
    ): String {
        val maxAttempts = 60 // Up to 10 minutes with 10s interval
        repeat(maxAttempts) {
            val statusResp = api.getTaskStatus(bearerToken = bearer, taskId = taskId)
            when (statusResp.status?.uppercase()) {
                "SUCCEEDED" -> {
                    val url = statusResp.output?.firstOrNull().orEmpty()
                    if (url.isBlank()) {
                        throw IllegalStateException("Clip $clipIndex succeeded without an output video URL.")
                    }
                    return url
                }
                "FAILED" -> {
                    val reason = statusResp.error ?: "Clip $clipIndex failed to render on provider."
                    throw IllegalStateException(reason)
                }
                else -> delay(POLL_INTERVAL_MS)
            }
        }
        throw IllegalStateException("Clip $clipIndex timed out while rendering.")
    }

    private fun downloadFile(url: String, target: File) {
        val request = Request.Builder().url(url).build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Failed to download clip (HTTP ${response.code}).")
            }
            val body = response.body ?: throw IllegalStateException("Empty clip download body.")
            target.outputStream().use { out ->
                body.byteStream().copyTo(out)
            }
        }
    }

    private fun createApiClient(baseUrl: String): VideoProviderApi {
        val retrofit = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
        return retrofit.create(VideoProviderApi::class.java)
    }

    companion object {
        private const val TAG = "VideoGenRepository"
        private const val PLACEHOLDER_API_KEY = "YOUR_VIDEO_API_KEY_HERE"
        private const val POLL_INTERVAL_MS = 10_000L
    }
}
