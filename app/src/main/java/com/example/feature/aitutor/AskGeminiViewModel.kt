package com.example.feature.aitutor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.ai.GeminiTutorService
import com.example.core.ai.TutorTurn
import com.example.core.ai.TutorVideo
import java.io.ByteArrayOutputStream
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

private const val TAG = "AskGeminiViewModel"
private const val MAX_IMAGE_DIMENSION = 1280

enum class ChatAuthor {
    USER,
    GEMINI
}

data class TutorChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val author: ChatAuthor,
    val text: String,
    val structured: StructuredTutorAnswer? = null,
    val attachedBitmap: Bitmap? = null,
    val modeUsed: TutorPromptMode = TutorPromptMode.AUTO
)

data class AskGeminiUiState(
    val messages: List<TutorChatMessage> = emptyList(),
    val inputText: String = "",
    val selectedMode: TutorPromptMode = TutorPromptMode.AUTO,
    val attachedImage: Bitmap? = null,
    val attachedVideo: TutorVideo? = null,
    val courseContext: String? = null,
    val isLoading: Boolean = false,
    val streamingStage: String = "",
    val errorMessage: String? = null,
    val lastFailedPrompt: String? = null,
    val lastFailedImage: Bitmap? = null,
    val lastFailedVideo: TutorVideo? = null,
    val lastFailedMode: TutorPromptMode = TutorPromptMode.AUTO
)

@HiltViewModel
class AskGeminiViewModel @Inject constructor(
    private val geminiTutorService: GeminiTutorService
) : ViewModel() {

    private val _uiState = MutableStateFlow(AskGeminiUiState())
    val uiState: StateFlow<AskGeminiUiState> = _uiState.asStateFlow()

    suspend fun liveTicket(): String = geminiTutorService.liveTicket()

    private val conversationHistory = mutableListOf<TutorTurn>()

    fun setCourseContext(courseTitle: String?) {
        val cleaned = courseTitle?.takeIf { it.isNotBlank() }
        if (cleaned != null && _uiState.value.courseContext != cleaned) {
            _uiState.update { it.copy(courseContext = cleaned) }
        }
    }

    fun onInputChange(value: String) {
        _uiState.update { it.copy(inputText = value) }
    }

    fun selectMode(mode: TutorPromptMode) {
        _uiState.update { it.copy(selectedMode = mode) }
    }

    fun attachMediaFromUri(context: Context, uri: Uri) {
        val type = context.contentResolver.getType(uri)
        if (type !in setOf("video/mp4", "video/webm", "video/quicktime")) {
            attachImageFromUri(context, uri)
            return
        }
        viewModelScope.launch {
            val video = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = checkNotNull(context.contentResolver.openInputStream(uri))
                    stream.use { input ->
                        ByteArrayOutputStream().use { output ->
                            val buffer = ByteArray(32 * 1024)
                            while (true) {
                                val size = input.read(buffer)
                                if (size < 0) break
                                require(output.size() + size <= 8 * 1024 * 1024)
                                output.write(buffer, 0, size)
                            }
                            require(output.size() > 0)
                            TutorVideo(checkNotNull(type), output.toByteArray())
                        }
                    }
                }.getOrNull()
            }
            _uiState.update {
                if (video != null) it.copy(attachedVideo = video, attachedImage = null, errorMessage = null)
                else it.copy(errorMessage = "Choose a supported video up to 8 MB.")
            }
        }
    }

    private fun attachImageFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching { decodeDownscaledBitmap(context, uri) }.getOrNull()
            }
            if (bitmap != null) {
                _uiState.update { it.copy(attachedImage = bitmap, attachedVideo = null, errorMessage = null) }
            } else {
                _uiState.update { it.copy(errorMessage = "Could not load the selected image.") }
            }
        }
    }

    fun clearAttachedImage() {
        _uiState.update { it.copy(attachedImage = null, attachedVideo = null) }
    }

    fun clearChat() {
        conversationHistory.clear()
        _uiState.update {
            it.copy(
                messages = emptyList(),
                isLoading = false,
                streamingStage = "",
                errorMessage = null,
                lastFailedPrompt = null,
                lastFailedImage = null,
                attachedImage = null,
                attachedVideo = null,
                lastFailedVideo = null
            )
        }
    }

    fun sendSuggestedPrompt(prompt: String, mode: TutorPromptMode = _uiState.value.selectedMode) {
        sendMessage(overridePrompt = prompt, overrideImage = null, overrideMode = mode)
    }

    fun retryLastFailed() {
        val state = _uiState.value
        val prompt = state.lastFailedPrompt ?: return
        sendMessage(
            overridePrompt = prompt,
            overrideImage = state.lastFailedImage,
            overrideVideo = state.lastFailedVideo,
            overrideMode = state.lastFailedMode,
            isRetry = true
        )
    }

    fun sendMessage(
        overridePrompt: String? = null,
        overrideImage: Bitmap? = null,
        overrideVideo: TutorVideo? = null,
        overrideMode: TutorPromptMode? = null,
        isRetry: Boolean = false
    ) {
        val current = _uiState.value
        if (current.isLoading) return
        val prompt = (overridePrompt ?: current.inputText).trim()
        val image = if (overridePrompt != null) overrideImage else current.attachedImage
        val video = if (overridePrompt != null) overrideVideo else current.attachedVideo
        val mode = overrideMode ?: current.selectedMode
        if (prompt.isEmpty() && image == null && video == null) return

        val effectivePrompt = prompt.ifEmpty {
            "Explain the attached study material with clear steps."
        }
        val userMessageId = UUID.randomUUID().toString()

        _uiState.update { state ->
            val updatedMessages = if (isRetry) {
                state.messages
            } else {
                state.messages + TutorChatMessage(
                    id = userMessageId,
                    author = ChatAuthor.USER,
                    text = effectivePrompt,
                    attachedBitmap = image,
                    modeUsed = mode
                )
            }
            state.copy(
                messages = updatedMessages,
                inputText = if (overridePrompt == null) "" else state.inputText,
                attachedImage = if (overridePrompt == null) null else state.attachedImage,
                attachedVideo = if (overridePrompt == null) null else state.attachedVideo,
                isLoading = true,
                streamingStage = "Analyzing your question...",
                errorMessage = null,
                lastFailedPrompt = null,
                lastFailedImage = null,
                lastFailedVideo = null
            )
        }

        val historySnapshot = conversationHistory.toList()
        val courseContext = _uiState.value.courseContext

        viewModelScope.launch {
            try {
                val result = geminiTutorService.streamStructuredReply(
                    history = historySnapshot,
                    promptText = effectivePrompt,
                    mode = mode,
                    attachedImage = image,
                    attachedVideo = video,
                    courseContext = courseContext,
                    onResetAttempt = {
                        _uiState.update { state ->
                            state.copy(
                                isLoading = true,
                                streamingStage = "Connecting to Amar Tutor"
                            )
                        }
                    },
                    onStageUpdate = { stage ->
                        _uiState.update { state -> state.copy(streamingStage = stage) }
                    }
                )

                if (result.rawJson.isNotBlank()) {
                    conversationHistory.add(TutorTurn("user", effectivePrompt))
                    conversationHistory.add(TutorTurn("model", result.answer.summary))
                    if (conversationHistory.size > 12) {
                        conversationHistory.subList(0, conversationHistory.size - 12).clear()
                    }

                    val replyMessage = TutorChatMessage(
                        author = ChatAuthor.GEMINI,
                        text = result.answer.summary,
                        structured = result.answer,
                        modeUsed = mode
                    )
                    _uiState.update { state ->
                        state.copy(
                            messages = state.messages + replyMessage,
                            isLoading = false,
                            streamingStage = "",
                            errorMessage = null
                        )
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            streamingStage = "",
                            errorMessage = "Amar Tutor returned an empty response. Please try again.",
                            lastFailedPrompt = effectivePrompt,
                            lastFailedImage = image,
                        lastFailedVideo = video,
                            lastFailedMode = mode
                        )
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini request timed out after fallback attempt", e)
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        streamingStage = "",
                        errorMessage = "Request timed out. Please check your connection and try again.",
                        lastFailedPrompt = effectivePrompt,
                        lastFailedImage = image,
                        lastFailedVideo = video,
                        lastFailedMode = mode
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini tutor request failed", e)
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        streamingStage = "",
                        errorMessage = e.localizedMessage ?: "Failed to reach Amar Tutor. Please try again.",
                        lastFailedPrompt = effectivePrompt,
                        lastFailedImage = image,
                        lastFailedVideo = video,
                        lastFailedMode = mode
                    )
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun decodeDownscaledBitmap(context: Context, uri: Uri): Bitmap {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val maxSide = maxOf(info.size.width, info.size.height)
                if (maxSide > MAX_IMAGE_DIMENSION) {
                    val scale = MAX_IMAGE_DIMENSION.toFloat() / maxSide.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1)
                    )
                }
                decoder.isMutableRequired = false
            }
        } else {
            MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
        }
        val maxSide = maxOf(raw.width, raw.height)
        if (maxSide <= MAX_IMAGE_DIMENSION) return raw
        val scale = MAX_IMAGE_DIMENSION.toFloat() / maxSide.toFloat()
        return Bitmap.createScaledBitmap(
            raw,
            (raw.width * scale).toInt().coerceAtLeast(1),
            (raw.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }
}
