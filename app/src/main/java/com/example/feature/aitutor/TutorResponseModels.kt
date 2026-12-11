package com.example.feature.aitutor

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

enum class TutorPromptMode(val label: String) {
    AUTO("Smart"),
    GRAPH("Graph"),
    STEP_BY_STEP("Steps"),
    QUIZ_ME("Quiz")
}

enum class GraphChartType {
    LINE,
    BAR
}

data class GraphPoint(
    val label: String,
    val x: Double,
    val y: Double
)

data class InteractiveGraphData(
    val title: String,
    val chartType: GraphChartType,
    val xLabel: String,
    val yLabel: String,
    val caption: String,
    val points: List<GraphPoint>
)

data class InteractiveStep(
    val title: String,
    val detail: String,
    val takeaway: String
)

data class QuickQuizQuestion(
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String
)

data class StructuredTutorAnswer(
    val summary: String,
    val formulas: List<String> = emptyList(),
    val steps: List<InteractiveStep> = emptyList(),
    val graph: InteractiveGraphData? = null,
    val quiz: List<QuickQuizQuestion> = emptyList(),
    val followUps: List<String> = emptyList()
)

fun parseStructuredTutorAnswer(rawJson: String): StructuredTutorAnswer {
    val root = JSONObject(rawJson)
    val summary = root.optString("summary").trim()

    val formulas = parseStringList(root.optJSONArray("formulas"))
    val followUps = parseStringList(root.optJSONArray("followUps")).take(4)

    val steps = buildList {
        val stepsArr = root.optJSONArray("steps")
        if (stepsArr != null) {
            for (i in 0 until stepsArr.length()) {
                val obj = stepsArr.optJSONObject(i) ?: continue
                val title = obj.optString("title").trim()
                val detail = obj.optString("detail").trim()
                val takeaway = obj.optString("takeaway").trim()
                if (title.isNotEmpty() || detail.isNotEmpty()) {
                    add(
                        InteractiveStep(
                            title = title.ifEmpty { "Step ${i + 1}" },
                            detail = detail,
                            takeaway = takeaway
                        )
                    )
                }
            }
        }
    }

    val graphObj = root.optJSONObject("graph")
    val graph = graphObj?.let { parseGraph(it) }

    val quiz = buildList {
        val quizArr = root.optJSONArray("quiz")
        if (quizArr != null) {
            for (i in 0 until quizArr.length()) {
                val obj = quizArr.optJSONObject(i) ?: continue
                val question = obj.optString("question").trim()
                val options = parseStringList(obj.optJSONArray("options"))
                if (question.isNotEmpty() && options.size >= 2) {
                    val rawIndex = obj.optInt("correctIndex", 0)
                    val safeIndex = rawIndex.coerceIn(0, options.lastIndex)
                    add(
                        QuickQuizQuestion(
                            question = question,
                            options = options,
                            correctIndex = safeIndex,
                            explanation = obj.optString("explanation").trim()
                        )
                    )
                }
            }
        }
    }

    return StructuredTutorAnswer(
        summary = summary.ifEmpty { rawJson.trim() },
        formulas = formulas,
        steps = steps,
        graph = graph,
        quiz = quiz,
        followUps = followUps
    )
}

private fun parseGraph(obj: JSONObject): InteractiveGraphData? {
    val pointsArr = obj.optJSONArray("points") ?: return null
    val parsedPoints = buildList {
        for (i in 0 until pointsArr.length()) {
            val pt = pointsArr.optJSONObject(i) ?: continue
            val y = pt.optDouble("y", Double.NaN)
            if (y.isNaN() || y.isInfinite()) continue
            val xRaw = pt.optDouble("x", i.toDouble())
            val x = if (xRaw.isNaN() || xRaw.isInfinite()) i.toDouble() else xRaw
            val label = pt.optString("label").trim().ifEmpty { formatCompactNumber(x) }
            add(GraphPoint(label = label, x = x, y = y))
        }
    }
    if (parsedPoints.size < 2) return null

    val chartType = when (obj.optString("chartType").uppercase()) {
        "BAR" -> GraphChartType.BAR
        else -> GraphChartType.LINE
    }
    val orderedPoints = if (chartType == GraphChartType.LINE) {
        parsedPoints.sortedBy { it.x }
    } else {
        parsedPoints
    }

    return InteractiveGraphData(
        title = obj.optString("title").trim().ifEmpty { "Interactive Graph" },
        chartType = chartType,
        xLabel = obj.optString("xLabel").trim().ifEmpty { "X" },
        yLabel = obj.optString("yLabel").trim().ifEmpty { "Y" },
        caption = obj.optString("caption").trim(),
        points = orderedPoints
    )
}

private fun parseStringList(array: JSONArray?): List<String> {
    if (array == null) return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val value = array.optString(i).trim()
            if (value.isNotEmpty()) add(value)
        }
    }
}

fun formatCompactNumber(value: Double): String {
    if (abs(value) >= 10_000.0) {
        return String.format("%.1fk", value / 1000.0)
    }
    val rounded = value.toLong()
    return if (abs(value - rounded.toDouble()) < 1e-6) {
        rounded.toString()
    } else {
        String.format("%.2f", value).trimEnd('0').trimEnd('.')
    }
}
