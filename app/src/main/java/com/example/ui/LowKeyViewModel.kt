package com.example.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.ai.AiRepository
import com.example.data.ai.AiStreamEvent
import com.example.data.ai.PlaceholderAiRepository
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatRepository
import com.example.data.local.LowKeyDatabase
import com.example.data.local.VideoProjectEntity
import com.example.data.local.VideoProjectStatus
import com.example.data.video.VideoApiConfigStatus
import com.example.data.video.VideoGenerationRepository
import com.example.domain.ClipSummaryItem
import com.example.domain.CommandParser
import com.example.domain.ParsedUserInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LowKeyViewModel(
    private val chatRepository: ChatRepository,
    private val videoRepository: VideoGenerationRepository,
    private val aiRepository: AiRepository
) : ViewModel() {

    val isSampleAiMode: Boolean = aiRepository.isUsingSamplePlaceholder
    val videoApiConfigStatus: VideoApiConfigStatus = videoRepository.getApiConfigStatus()

    val messages: StateFlow<List<ChatMessageEntity>> = chatRepository.observeMessages()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val projects: StateFlow<List<VideoProjectEntity>> = videoRepository.observeProjects()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val _isGeneratingChat = MutableStateFlow(false)
    val isGeneratingChat: StateFlow<Boolean> = _isGeneratingChat.asStateFlow()

    private val _isGeneratingVideo = MutableStateFlow(false)
    val isGeneratingVideo: StateFlow<Boolean> = _isGeneratingVideo.asStateFlow()

    private val _activeStudioProjectId = MutableStateFlow<Long?>(null)
    val activeStudioProjectId: StateFlow<Long?> = _activeStudioProjectId.asStateFlow()

    fun decodeClips(json: String): List<ClipSummaryItem> = videoRepository.decodeClips(json)

    fun submitCommandCenterInput(rawInput: String) {
        val parsed = CommandParser.parse(rawInput)
        viewModelScope.launch {
            when (parsed) {
                is ParsedUserInput.InvalidCommand -> {
                    chatRepository.addMessage(
                        ChatMessageEntity(
                            role = "system",
                            content = parsed.errorMessage,
                            isCommand = false
                        )
                    )
                }

                is ParsedUserInput.Chat -> {
                    val snapshotHistory = messages.value
                    chatRepository.addMessage(
                        ChatMessageEntity(
                            role = "user",
                            content = parsed.message,
                            isCommand = false
                        )
                    )
                    val assistantId = chatRepository.addMessage(
                        ChatMessageEntity(
                            role = "assistant",
                            content = "...",
                            isSamplePlaceholder = isSampleAiMode
                        )
                    )
                    _isGeneratingChat.value = true
                    try {
                        aiRepository.streamChatReply(snapshotHistory, parsed.message).collect { event ->
                            when (event) {
                                is AiStreamEvent.Chunk -> {
                                    chatRepository.updateMessageContent(assistantId, event.accumulatedText)
                                }
                                is AiStreamEvent.Completed -> {
                                    chatRepository.updateMessageContent(assistantId, event.fullText)
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        chatRepository.updateMessageContent(
                            assistantId,
                            "Error generating response: ${e.localizedMessage ?: "Unknown error"}"
                        )
                    } finally {
                        _isGeneratingChat.value = false
                    }
                }

                is ParsedUserInput.VideoCommand -> {
                    chatRepository.addMessage(
                        ChatMessageEntity(
                            role = "user",
                            content = rawInput.trim(),
                            isCommand = true
                        )
                    )
                    val clips = CommandParser.splitDurationIntoClips(parsed.totalSeconds)
                    val ackId = chatRepository.addMessage(
                        ChatMessageEntity(
                            role = "assistant",
                            content = "Understood. Initiating ${parsed.totalSeconds}s video pipeline " +
                                "(${clips.size} clip(s): ${clips.joinToString(" + ") { "${it}s" }})...",
                            isCommand = true,
                            isSamplePlaceholder = isSampleAiMode
                        )
                    )
                    _isGeneratingVideo.value = true
                    try {
                        val project = videoRepository.generateVideoProject(
                            prompt = parsed.prompt,
                            totalSeconds = parsed.totalSeconds,
                            resolution = "1080p"
                        )
                        _activeStudioProjectId.value = project.id
                        val summary = when (project.status) {
                            VideoProjectStatus.COMPLETED.name ->
                                "Video stitched & saved! ${project.statusDetail}"
                            VideoProjectStatus.CONFIG_REQUIRED.name ->
                                "Clip plan ready (${project.clipCount} clips). ${project.statusDetail}"
                            else ->
                                "Pipeline status (${project.status}): ${project.statusDetail}"
                        }
                        chatRepository.addMessage(
                            ChatMessageEntity(
                                role = "assistant",
                                content = summary,
                                isCommand = true,
                                linkedProjectId = project.id
                            )
                        )
                        chatRepository.updateMessageContent(
                            ackId,
                            "Pipeline initialized for \"${parsed.prompt}\" (${parsed.totalSeconds}s, ${clips.size} clip(s))."
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } finally {
                        _isGeneratingVideo.value = false
                    }
                }
            }
        }
    }

    fun launchStudioVideo(prompt: String, totalSeconds: Int, resolution: String) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty() || _isGeneratingVideo.value) return
        viewModelScope.launch {
            _isGeneratingVideo.value = true
            try {
                val project = videoRepository.generateVideoProject(
                    prompt = cleanPrompt,
                    totalSeconds = totalSeconds,
                    resolution = resolution
                )
                _activeStudioProjectId.value = project.id
            } catch (e: CancellationException) {
                throw e
            } finally {
                _isGeneratingVideo.value = false
            }
        }
    }

    fun clearChat() {
        viewModelScope.launch {
            chatRepository.clearAll()
        }
    }

    fun deleteProject(project: VideoProjectEntity) {
        viewModelScope.launch {
            videoRepository.deleteProject(project)
            if (_activeStudioProjectId.value == project.id) {
                _activeStudioProjectId.value = null
            }
        }
    }

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val appContext = context.applicationContext
                val db = LowKeyDatabase.getInstance(appContext)
                val aiRepo: AiRepository = PlaceholderAiRepository()
                val chatRepo = ChatRepository(db.chatDao())
                val videoRepo = VideoGenerationRepository(
                    context = appContext,
                    videoProjectDao = db.videoProjectDao(),
                    aiRepository = aiRepo
                )
                LowKeyViewModel(
                    chatRepository = chatRepo,
                    videoRepository = videoRepo,
                    aiRepository = aiRepo
                )
            }
        }
    }
}
