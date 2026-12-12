package com.example.domain.model

data class McqCatalog(
    val level: String,
    val values: List<String>,
    val examTypes: List<String>,
    val boards: List<String>,
    val years: List<Int>,
    val tags: List<String>
) {
    val isEmptyBank: Boolean
        get() = values.isEmpty() &&
            examTypes.isEmpty() &&
            boards.isEmpty() &&
            years.isEmpty() &&
            tags.isEmpty()
}

data class McqQuestion(
    val id: String,
    val question: String,
    val choices: List<String>,
    val subject: String? = null,
    val chapter: String? = null,
    val topic: String? = null,
    val examType: String? = null,
    val board: String? = null,
    val examYear: Int? = null,
    val tags: List<String> = emptyList()
)

data class McqQuestionsPage(
    val questions: List<McqQuestion>,
    val nextAfter: String?
)

data class McqAnswerFeedback(
    val correct: Boolean,
    val correctIndex: Int,
    val explanation: String?
)

data class McqFilterSelection(
    val subject: String? = null,
    val chapter: String? = null,
    val topic: String? = null,
    val examType: String? = null,
    val board: String? = null,
    val year: Int? = null,
    val tag: String? = null
) {
    val hasActiveFilters: Boolean
        get() = subject != null ||
            chapter != null ||
            topic != null ||
            examType != null ||
            board != null ||
            year != null ||
            tag != null
}
