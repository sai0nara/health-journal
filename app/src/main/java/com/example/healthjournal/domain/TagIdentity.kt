package com.example.healthjournal.domain

import com.example.healthjournal.core.domain.CoreTagIdentity

/**
 * Single canonical form for stored tags: Unicode lowercase under
 * `Locale.ROOT`. Delegates to `:core-domain` for parity with `:wear`.
 */
object TagIdentity {

    fun canonical(tag: String): String = CoreTagIdentity.canonical(tag)

    fun canonicalDistinct(tags: Iterable<String>): List<String> =
        CoreTagIdentity.canonicalDistinct(tags)
}
