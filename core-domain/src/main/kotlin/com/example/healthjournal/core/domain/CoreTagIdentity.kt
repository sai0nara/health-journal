package com.example.healthjournal.core.domain

import java.util.Locale

/** Canonical tag normalization shared by `:app` and `:wear`. */
object CoreTagIdentity {
    fun canonical(tag: String): String = tag.trim().lowercase(Locale.ROOT)

    fun canonicalDistinct(tags: Iterable<String>): List<String> =
        tags.map { canonical(it) }
            .filter { it.isNotEmpty() }
            .distinct()
}
