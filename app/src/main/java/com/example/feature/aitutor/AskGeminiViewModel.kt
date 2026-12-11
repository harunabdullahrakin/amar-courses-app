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
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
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
    val courseContext: String? = null,
    val isLoading: Boolean = false,
    val streamingStage: String = "",
    val errorMessage: String? = null,
    val lastFailedPrompt: String? = null,
    val lastFailedImage: Bitmap? = null,
    val lastFailedMode: TutorPromptMode = TutorPromptMode.AUTO
)

@HiltViewModel
class AskGeminiViewModel @Inject constructor(
    private val geminiTutorService: GeminiTutorService
) : ViewModel() {

    private val _uiState = MutableStateFlow(AskGeminiUiState())
    val uiState: StateFlow<AskGeminiUiState> = _uiState.asStateFlow()

    private val conversationHistory = mutableListOf<Content>()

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

    fun attachImageFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching { decodeDownscaledBitmap(context, uri) }.getOrNull()
            }
            if (bitmap != null) {
                _uiState.update { it.copy(attachedImage = bitmap, errorMessage = null) }
            } else {
                _uiState.update { it.copy(errorMessage = "Could not load the selected image.") }
            }
        }
    }

    fun clearAttachedImage() {
        _uiState.update { it.copy(attachedImage = null) }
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
                attachedImage = null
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
            overrideMode = state.lastFailedMode,
            isRetry = true
        )
    }

    fun sendMessage(
        overridePrompt: String? = null,
        overrideImage: Bitmap? = null,
        overrideMode: TutorPromptMode? = null,
        isRetry: Boolean = false
    ) {
        val current = _uiState.value
        if (current.isLoading) return
        if (!geminiTutorService.isConfigured()) {
            _uiState.update { it.copy(errorMessage = "The AI tutor is unavailable in this build. Install a build with Firebase set up to use it.") }
            return
        }

        val prompt = (overridePrompt ?: current.inputText).trim()
        val image = if (overridePrompt != null) overrideImage else current.attachedImage
        val mode = overrideMode ?: current.selectedMode
        if (prompt.isEmpty() && image == null) return

        val effectivePrompt = prompt.ifEmpty {
            "Explain and solve the question shown in this image with interactive steps and a graph if helpful."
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
                isLoading = true,
                streamingStage = "Analyzing your question...",
                errorMessage = null,
                lastFailedPrompt = null,
                lastFailedImage = null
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
                    courseContext = courseContext,
                    onResetAttempt = {
                        _uiState.update { state ->
                            state.copy(
                                isLoading = true,
                                streamingStage = "Connecting to Gemini..."
                            )
                        }
                    },
                    onStageUpdate = { stage ->
                        _uiState.update { state -> state.copy(streamingStage = stage) }
                    }
                )

                if (result.rawJson.isNotBlank()) {
                    conversationHistory.add(
                        content("user") {
                            if (image != null) image(image)
                            text(effectivePrompt)
                        }
                    )
                    conversationHistory.add(
                        content("model") { text(result.answer.summary) }
                    )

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
                            errorMessage = "Gemini returned an empty response. Please try again.",
                            lastFailedPrompt = effectivePrompt,
                            lastFailedImage = image,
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
                        errorMessage = e.localizedMessage ?: "Failed to reach Gemini. Please try again.",
                        lastFailedPrompt = effectivePrompt,
                        lastFailedImage = image,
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
