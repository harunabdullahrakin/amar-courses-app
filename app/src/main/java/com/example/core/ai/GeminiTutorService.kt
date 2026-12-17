package com.example.core.ai

import android.graphics.Bitmap
import android.util.Base64
import com.example.data.model.TutorAttachmentDto
import com.example.data.model.TutorChatRequestDto
import com.example.data.model.TutorHistoryDto
import com.example.data.remote.AmarCoursesApiService
import com.example.feature.aitutor.StructuredTutorAnswer
import com.example.feature.aitutor.TutorPromptMode
import com.example.feature.aitutor.parseStructuredTutorAnswer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class TutorReplyResult(val rawJson: String, val answer: StructuredTutorAnswer)
data class TutorTurn(val role: String, val text: String)
data class TutorVideo(val mimeType: String, val bytes: ByteArray)

@Singleton
class GeminiTutorService @Inject constructor(private val api: AmarCoursesApiService) {
    suspend fun liveTicket(): String = api.tutorAppTicket().ticket

    suspend fun streamStructuredReply(
        history: List<TutorTurn>,
        promptText: String,
        mode: TutorPromptMode,
        attachedImage: Bitmap?,
        attachedVideo: TutorVideo?,
        courseContext: String?,
        onResetAttempt: () -> Unit,
        onStageUpdate: (String) -> Unit
    ): TutorReplyResult {
        onResetAttempt()
        onStageUpdate("Preparing your question")
        val prompt = buildString {
            if (!courseContext.isNullOrBlank()) append("Course context: $courseContext\n")
            if (mode != TutorPromptMode.AUTO) append("Requested response mode: ").append(mode.name).append('\n')
            append(promptText)
        }
        val attachment = if (attachedVideo != null) {
            TutorAttachmentDto(attachedVideo.mimeType, Base64.encodeToString(attachedVideo.bytes, Base64.NO_WRAP))
        } else if (attachedImage != null) {
            val jpeg = withContext(Dispatchers.Default) {
                ByteArrayOutputStream().use { bytes ->
                    check(attachedImage.compress(Bitmap.CompressFormat.JPEG, 85, bytes))
                    bytes.toByteArray()
                }
            }
            require(jpeg.size <= 8 * 1024 * 1024) { "Choose a smaller image." }
            TutorAttachmentDto("image/jpeg", Base64.encodeToString(jpeg, Base64.NO_WRAP))
        } else {
            null
        }
        val request = TutorChatRequestDto(prompt, history.takeLast(12).map { TutorHistoryDto(it.role, it.text) }, attachment)
        onStageUpdate("Waiting for Amar Tutor")
        val response = api.askTutor(request)
        if (!response.isSuccessful) {
            throw IllegalStateException(readError(response.errorBody()))
        }
        val payload = response.body()?.use { it.string() }.orEmpty()
        val raw = JSONObject(payload).getJSONObject("answer").toString()
        return TutorReplyResult(raw, parseStructuredTutorAnswer(raw))
    }

    private fun readError(body: ResponseBody?): String {
        val raw = body?.use { it.string() }.orEmpty()
        return runCatching { JSONObject(raw).optString("error") }.getOrNull().orEmpty()
            .ifBlank { "Amar Tutor could not respond. Please try again." }
    }
}
