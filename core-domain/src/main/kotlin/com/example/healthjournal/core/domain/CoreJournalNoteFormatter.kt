package com.example.healthjournal.core.domain

enum class CoreWatchNoteTag(val rawTag: String) {
    ILLNESS("illness"),
    CHECKUP("checkup"),
    DOCTOR("doctor"),
    EXERCISES("exercises")
}

sealed interface CoreNoteResult {
    data object Blank : CoreNoteResult
    data class TooLong(val length: Int, val maxLength: Int) : CoreNoteResult
    data class Valid(val htmlBody: String, val canonicalTags: List<String>) : CoreNoteResult
}

/** Voice/text note bounds, UTF-8 preserving HTML escaping, and tag canonicalization. */
object CoreJournalNoteFormatter {
    const val MAX_NOTE_LENGTH = 2_000
    const val COUNTER_THRESHOLD = 1_800

    fun shouldShowCounter(length: Int): Boolean = length >= COUNTER_THRESHOLD

    fun escapeHtml(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                '\n' -> append("<br>")
                else -> append(ch)
            }
        }
    }

    fun validateAndFormat(rawText: String, selectedTags: Iterable<CoreWatchNoteTag>): CoreNoteResult {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return CoreNoteResult.Blank
        if (trimmed.length > MAX_NOTE_LENGTH) {
            return CoreNoteResult.TooLong(trimmed.length, MAX_NOTE_LENGTH)
        }
        val escaped = escapeHtml(trimmed)
        val canonicalTags = CoreTagIdentity.canonicalDistinct(selectedTags.map { it.rawTag })
        return CoreNoteResult.Valid(htmlBody = escaped, canonicalTags = canonicalTags)
    }
}
