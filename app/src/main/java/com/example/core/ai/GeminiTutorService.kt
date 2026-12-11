package com.example.core.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.feature.aitutor.StructuredTutorAnswer
import com.example.feature.aitutor.TutorPromptMode
import com.example.feature.aitutor.parseStructuredTutorAnswer
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "GeminiTutorService"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_OUTPUT_TOKENS = 8192

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class TutorReplyResult(
    val rawJson: String,
    val answer: StructuredTutorAnswer
)

/**
 * Firebase AI Logic service powering the Amar Courses Gemini Study Tutor.
 * Generates structured JSON responses containing interactive graphs, expandable step-by-step
 * explanations, formulas, quick-check mini-quizzes, and follow-up suggestions.
 * Uses lazy initialization of gemini-4-hydrogen (ThinkingLevel.LOW) with automatic
 * split-timeout failover to gemini-3.5-flash-lite (ThinkingLevel.MINIMAL).
 */
@Singleton
class GeminiTutorService @Inject constructor(@ApplicationContext private val context: Context) {

    fun isConfigured(): Boolean = FirebaseApp.getApps(context).any { it.name == FirebaseApp.DEFAULT_APP_NAME }

    private val tutorResponseSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "summary" to Schema.string(
                    description = "Clear, concise core answer or concept overview (2-5 sentences) in the student's language."
                ),
                "formulas" to Schema.array(
                    items = Schema.string(description = "A clean key equation or rule, e.g. F = ma or v² = u² + 2as."),
                    description = "Optional list of key formulas or laws relevant to the question."
                ),
                "steps" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "Short headline for this interactive step."),
                            "detail" to Schema.string(description = "Clear explanation or worked calculation for this step."),
                            "takeaway" to Schema.string(description = "One-line key insight or memory tip for this step.")
                        ),
                        optionalProperties = listOf("takeaway")
                    ),
                    description = "Interactive step-by-step breakdown the student can expand and check off."
                ),
                "graph" to Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Descriptive chart title."),
                        "chartType" to Schema.enumeration(
                            values = listOf("LINE", "BAR"),
                            description = "Use LINE for continuous math/physics curves or trends, BAR for discrete comparisons."
                        ),
                        "xLabel" to Schema.string(description = "X-axis label with units if applicable."),
                        "yLabel" to Schema.string(description = "Y-axis label with units if applicable."),
                        "caption" to Schema.string(description = "Short insight explaining what the graph shows."),
                        "points" to Schema.array(
                            items = Schema.obj(
                                properties = mapOf(
                                    "label" to Schema.string(description = "Short tick/point label shown on hover/tap."),
                                    "x" to Schema.double(description = "Numeric x coordinate (or category index 0,1,2... for BAR)."),
                                    "y" to Schema.double(description = "Accurate numeric y value.")
                                )
                            ),
                            description = "9 to 21 mathematically accurate points for LINE curves, or 3 to 7 items for BAR charts."
                        )
                    ),
                    optionalProperties = listOf("caption"),
                    description = "Include whenever a graph, plot, curve, physics motion chart, or data comparison helps or is requested."
                ),
                "quiz" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "question" to Schema.string(description = "Short conceptual or problem-solving MCQ."),
                            "options" to Schema.array(
                                items = Schema.string(description = "Answer choice text without A/B/C prefix."),
                                description = "Exactly 4 concise answer options."
                            ),
                            "correctIndex" to Schema.integer(description = "Zero-based index (0-3) of the correct option."),
                            "explanation" to Schema.string(description = "Short explanation of why the correct option is right.")
                        )
                    ),
                    description = "1 to 2 interactive quick-check questions so the student can test understanding."
                ),
                "followUps" to Schema.array(
                    items = Schema.string(description = "Short next question the student might want to ask."),
                    description = "2 to 3 helpful follow-up prompts."
                )
            ),
            optionalProperties = listOf("formulas", "steps", "graph", "quiz", "followUps")
        )
    }

    private val tutorSystemInstruction: Content by lazy {
        content {
            text(
                "You are the Amar Courses Interactive Study Tutor for Bangladeshi students " +
                    "(SSC, HSC, Engineering, Medical, Varsity admission, and university courses). " +
                    "Always reply strictly following the JSON schema. " +
                    "Language rule: if the student writes in Bangla, write all text fields naturally in Bangla; " +
                    "if they write in English, write in English. " +
                    "Interactive graphs: proactively include a mathematically accurate 'graph' whenever the topic involves " +
                    "functions, calculus, algebra, physics kinematics/waves/circuits, chemistry trends, statistics, or comparisons, " +
                    "or whenever the user asks for a graph/chart/plot. For LINE charts supply 11 to 19 evenly spaced accurate (x, y) points; " +
                    "for BAR charts supply 3 to 6 crisp categories with accurate numeric y values. " +
                    "Interactive steps: break explanations into 3 to 5 clear, digestible 'steps' with punchy takeaways. " +
                    "Quick quiz: include 1 to 2 sharp MCQ items when teaching a concept or when Quiz mode is active. " +
                    "Always include 2 to 3 natural 'followUps' so the student can explore deeper with one tap."
            )
        }
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = tutorSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = tutorResponseSchema
                maxOutputTokens = MAX_OUTPUT_TOKENS
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryModel: GenerativeModel by lazy {
        createModel(modelName = PRIMARY_MODEL_NAME, level = ThinkingLevel.LOW)
    }

    private val fallbackModel: GenerativeModel by lazy {
        createModel(modelName = FALLBACK_MODEL_NAME, level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun streamStructuredReply(
        history: List<Content>,
        promptText: String,
        mode: TutorPromptMode,
        attachedImage: Bitmap?,
        courseContext: String?,
        onResetAttempt: () -> Unit,
        onStageUpdate: (String) -> Unit
    ): TutorReplyResult {
        val modeDirective = when (mode) {
            TutorPromptMode.AUTO -> ""
            TutorPromptMode.GRAPH ->
                "[Mode: Interactive Graph — MUST include an accurate 'graph' with numeric points, plus concise steps.]\n"
            TutorPromptMode.STEP_BY_STEP ->
                "[Mode: Interactive Step-by-Step — provide 4-5 crystal-clear expandable steps, formulas, and a quick check.]\n"
            TutorPromptMode.QUIZ_ME ->
                "[Mode: Quiz Me — provide a brief concept recap and 2 challenging interactive MCQ quiz questions with explanations.]\n"
        }

        val coursePrefix = if (!courseContext.isNullOrBlank() && history.isEmpty()) {
            "[Course context: $courseContext]\n"
        } else {
            ""
        }

        val userTurnContent = content("user") {
            if (attachedImage != null) {
                image(attachedImage)
            }
            text("$coursePrefix$modeDirective$promptText")
        }

        return runWithFallback { model ->
            onResetAttempt()
            onStageUpdate("Analyzing your question...")
            val chat = model.startChat(history = history)
            val accumulated = StringBuilder()
            var lastStage = ""

            chat.sendMessageStream(userTurnContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    val snapshot = accumulated.toString()
                    val nextStage = when {
                        "\"quiz\"" in snapshot -> "Building interactive quick quiz..."
                        "\"graph\"" in snapshot -> "Plotting interactive graph..."
                        "\"steps\"" in snapshot -> "Structuring interactive steps..."
                        "\"formulas\"" in snapshot -> "Extracting key formulas..."
                        else -> "Drafting explanation..."
                    }
                    if (nextStage != lastStage) {
                        lastStage = nextStage
                        onStageUpdate(nextStage)
                    }
                }
            }

            val rawJson = accumulated.toString().trim()
            val parsed = runCatching { parseStructuredTutorAnswer(rawJson) }
                .getOrElse { parseErr ->
                    Log.w(TAG, "Structured JSON parse fallback", parseErr)
                    StructuredTutorAnswer(summary = rawJson)
                }
            TutorReplyResult(rawJson = rawJson, answer = parsed)
        }
    }
}
