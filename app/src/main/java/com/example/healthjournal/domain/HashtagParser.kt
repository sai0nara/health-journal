package com.example.healthjournal.domain

/**
 * Pure extraction of inline hashtags from entry text: `#word` tokens where
 * a word is Unicode letters, digits, or underscores. Matching is
 * case-insensitive with dedupe; tags are stored lowercase. No Android
 * dependencies so parsing stays JVM-testable.
 */
object HashtagParser {

    private val hashtag = Regex("#([\\p{L}\\p{N}_]+)")

    /** Lowercase tags found in [text], deduplicated. */
    fun extractHashtags(text: String): Set<String> =
        hashtag.findAll(text)
            .map { it.groupValues[1].lowercase(java.util.Locale.ROOT) }
            .toSet()
}

/**
 * Auto-tags by entry kind, stored in canonical lowercase form.
 * Display resolution (including Russian) happens at the UI layer.
 */
object EntryKindTag {

    const val FITNESS = "fitness"
    const val HEALTH = "health"
    const val MEDICATION = "medication"
    const val NUTRITION = "nutrition"

    /** Default journal description applied to entries logged/updated from Vitals. */
    const val VITALS_DESCRIPTION = "Vitals"

    fun forWorkout(): String = FITNESS

    fun forMeasurement(): String = HEALTH

    fun forVitals(): String = HEALTH

    fun forMedication(): String = MEDICATION

    fun forNutrition(): String = NUTRITION

}
