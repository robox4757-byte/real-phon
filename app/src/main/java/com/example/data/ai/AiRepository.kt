package com.example.data.ai

import com.example.data.local.ChatMessageEntity
import kotlinx.coroutines.flow.Flow

sealed interface AiStreamEvent {
    data class Chunk(val accumulatedText: String) : AiStreamEvent
    data class Completed(val fullText: String) : AiStreamEvent
}

data class ClipSegmentPlan(
    val clipIndex: Int,
    val durationSeconds: Int,
    val scenePrompt: String
)

data class VideoStoryboardPlan(
    val enhancedPrompt: String,
    val clips: List<ClipSegmentPlan>,
    val isSamplePlaceholder: Boolean
)

interface AiRepository {
    val isUsingSamplePlaceholder: Boolean
    fun streamChatReply(history: List<ChatMessageEntity>, userMessage: String): Flow<AiStreamEvent>
    suspend fun buildStoryboardPlan(rawPrompt: String, totalSeconds: Int): VideoStoryboardPlan
}
