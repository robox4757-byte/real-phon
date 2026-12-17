package com.example.data.ai

import com.example.data.local.ChatMessageEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.ceil

/**
 * Sample placeholder implementation of [AiRepository] used when Firebase AI Logic is not enabled.
 * Clearly labels responses as sample placeholders and explains command-center capabilities.
 */
class PlaceholderAiRepository : AiRepository {
    override val isUsingSamplePlaceholder: Boolean = true

    override fun streamChatReply(
        history: List<ChatMessageEntity>,
        userMessage: String
    ): Flow<AiStreamEvent> = flow {
        val trimmed = userMessage.trim()
        val reply = buildSampleReply(trimmed, history.size)
        val tokens = reply.split(" ")
        val builder = StringBuilder()
        for (i in tokens.indices) {
            if (i > 0) builder.append(' ')
            builder.append(tokens[i])
            emit(AiStreamEvent.Chunk(builder.toString()))
            delay(22L)
        }
        emit(AiStreamEvent.Completed(builder.toString()))
    }

    override suspend fun buildStoryboardPlan(
        rawPrompt: String,
        totalSeconds: Int
    ): VideoStoryboardPlan {
        val clamped = totalSeconds.coerceIn(1, 30)
        val maxClipLength = 10
        val clipCount = ceil(clamped / maxClipLength.toDouble()).toInt()
        var remaining = clamped
        val clips = mutableListOf<ClipSegmentPlan>()
        for (index in 1..clipCount) {
            val dur = minOf(maxClipLength, remaining)
            remaining -= dur
            clips.add(
                ClipSegmentPlan(
                    clipIndex = index,
                    durationSeconds = dur,
                    scenePrompt = "Consistent scene: $rawPrompt"
                )
            )
        }
        return VideoStoryboardPlan(
            enhancedPrompt = "[Sample Director Plan — Firebase Required] $rawPrompt",
            clips = clips,
            isSamplePlaceholder = true
        )
    }

    private fun buildSampleReply(prompt: String, historyCount: Int): String {
        val lower = prompt.lowercase()
        val prefix = "[Sample AI Response — Firebase Required]\n"
        return when {
            lower.contains("help") || lower.contains("command") -> {
                prefix + "LowKey AI 4.0 Command Center is ready (Turn ${historyCount + 1}). " +
                    "To generate a multi-clip video directly from chat, type:\n" +
                    "VIDEO: A futuristic chess match | 15\n\n" +
                    "Videos between 1 and 30 seconds are automatically split into 10s clips, rendered via your configured Video API, and stitched into an MP4. Enable Firebase to connect this chat to live Gemini."
            }
            lower.contains("video") || lower.contains("scene") || lower.contains("idea") -> {
                prefix + "Sample Video Concept: Try running `VIDEO: Neon cyberpunk rain over Tokyo rooftop, slow dolly shot | 20` — " +
                    "this splits into two 10s consistent scenes and stitches them into `LowKey_AI_Video.mp4`. Enable Firebase to unlock live Gemini prompt brainstorming."
            }
            else -> {
                prefix + "Received: \"$prompt\". I'm currently running in Sample AI Mode because Firebase setup was skipped. " +
                    "Enable Firebase to connect live Gemini AI Logic, or launch a video pipeline anytime using `VIDEO: [prompt] | [seconds]` or the Video Studio tab."
            }
        }
    }
}
