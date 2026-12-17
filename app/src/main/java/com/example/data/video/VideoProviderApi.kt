package com.example.data.video

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

@JsonClass(generateAdapter = true)
data class VideoGenerateRequest(
    @Json(name = "prompt") val prompt: String,
    @Json(name = "duration") val duration: Int,
    @Json(name = "resolution") val resolution: String = "1080p"
)

@JsonClass(generateAdapter = true)
data class VideoGenerateResponse(
    @Json(name = "id") val id: String?
)

@JsonClass(generateAdapter = true)
data class VideoTaskStatusResponse(
    @Json(name = "status") val status: String?,
    @Json(name = "output") val output: List<String>? = null,
    @Json(name = "error") val error: String? = null
)

interface VideoProviderApi {
    @POST("generate")
    suspend fun generateClip(
        @Header("Authorization") bearerToken: String,
        @Body request: VideoGenerateRequest
    ): VideoGenerateResponse

    @GET("tasks/{taskId}")
    suspend fun getTaskStatus(
        @Header("Authorization") bearerToken: String,
        @Path("taskId") taskId: String
    ): VideoTaskStatusResponse
}
