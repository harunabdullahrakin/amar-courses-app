package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.feature.aitutor.AmarAiScreenContent
import com.example.feature.aitutor.AskGeminiUiState
import com.example.feature.aitutor.ChatAuthor
import com.example.feature.aitutor.InteractiveStep
import com.example.feature.aitutor.StructuredTutorAnswer
import com.example.feature.aitutor.TutorChatMessage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class AmarAiTimelineUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun amarAiEmptyState_showsComposerAndAnimatedStarters() {
        var pickedPrompt: String? = null

        composeTestRule.setContent {
            AmarCoursesTheme {
                Box(modifier = Modifier.size(width = 412.dp, height = 915.dp)) {
                    AmarAiScreenContent(
                        uiState = AskGeminiUiState(courseContext = "HSC Physics"),
                        onPickStarter = { pickedPrompt = it.prompt }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("ask_gemini_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Amar AI").assertIsDisplayed()
        composeTestRule.onNodeWithText("Studying: HSC Physics").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ask_gemini_attach_image_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ask_gemini_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ask_gemini_send_button").assertIsDisplayed()
        composeTestRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("ask_gemini_starter_0"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ask_gemini_starter_0").assertIsDisplayed().performClick()
        assertEquals(true, pickedPrompt?.isNotBlank())
    }

    @Test
    fun amarAiTimelineReply_togglesShowDetails_andRendersNumberedSteps() {
        val structured = StructuredTutorAnswer(
            summary = "Newton's second law links net force, mass, and acceleration.",
            formulas = listOf("F = m * a"),
            steps = listOf(
                InteractiveStep(
                    title = "Identify net external force",
                    detail = "Sum all vector forces acting on the body.",
                    takeaway = "Only net unbalanced force causes acceleration."
                ),
                InteractiveStep(
                    title = "Divide by mass",
                    detail = "Compute a = F / m in m/s².",
                    takeaway = "Larger mass means smaller acceleration."
                )
            ),
            followUps = listOf("Solve a numerical example")
        )

        val messages = listOf(
            TutorChatMessage(
                id = "u1",
                author = ChatAuthor.USER,
                text = "Explain F = ma simply"
            ),
            TutorChatMessage(
                id = "g1",
                author = ChatAuthor.GEMINI,
                text = structured.summary,
                structured = structured
            )
        )

        composeTestRule.setContent {
            AmarCoursesTheme {
                Box(modifier = Modifier.size(width = 412.dp, height = 915.dp)) {
                    AmarAiScreenContent(
                        uiState = AskGeminiUiState(
                            messages = messages,
                            isLoading = false
                        )
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(400L)
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(800L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Explain F = ma simply").assertIsDisplayed()
        composeTestRule.onNodeWithTag("gemini_interactive_reply").assertIsDisplayed()
        composeTestRule.onNodeWithTag("amar_ai_timeline_step_0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("amar_ai_timeline_step_1").assertIsDisplayed()

        // Details collapsed initially
        composeTestRule.onAllNodesWithTag("amar_ai_worked_steps_card").assertCountEquals(0)

        // Tap Show Details -> expands 4-step worked timeline
        composeTestRule.onNodeWithTag("ask_gemini_message_list")
            .performScrollToNode(hasTestTag("amar_ai_show_details_toggle"))
        composeTestRule.onNodeWithTag("amar_ai_show_details_toggle").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(400L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("amar_ai_worked_steps_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Worked through 4 steps").assertIsDisplayed()
    }
}
