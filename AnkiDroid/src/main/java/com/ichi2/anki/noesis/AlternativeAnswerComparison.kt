// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noesis

import com.ichi2.anki.libanki.Note
import org.json.JSONException
import timber.log.Timber

/** Invalid stored metadata must not break reviewing or become a source of accepted answers. */
internal fun Note.enabledAlternatives(fieldName: String): List<String> =
    try {
        AlternativeAnswerStorage
            .read(this, fieldName)
            ?.takeIf { it.enabled }
            ?.alternatives
            .orEmpty()
    } catch (_: IllegalArgumentException) {
        Timber.w("Invalid Noesis alternative-answer metadata; using primary answer")
        emptyList()
    } catch (_: JSONException) {
        Timber.w("Invalid Noesis alternative-answer JSON; using primary answer")
        emptyList()
    }

/**
 * ANY-answer semantics: the original answer always participates. Empty input reveals only
 * the primary. Alternatives are independent of the normalization master switch; when it is
 * off, literal alternatives use canonical Unicode equivalence and the existing nc modifier.
 * No comparison writes to the collection or selects a scheduler rating.
 */
internal fun compareAcceptedAnswers(
    primary: String,
    alternatives: List<String>,
    provided: String,
    combining: Boolean,
    normalizer: AnswerNormalizer?,
    nativeCompare: (String, String, Boolean) -> String,
): String {
    val primaryHtml = compareTypedAnswer(primary, provided, combining, normalizer, nativeCompare)
    if (alternatives.isEmpty() || provided.isBlank() || isCorrectComparison(primaryHtml)) return primaryHtml

    val literalNormalizer = normalizer ?: AnswerNormalizer(setOf(AnswerNormalizationRule.CANONICAL_UNICODE))
    val normalizedProvided = literalNormalizer.normalize(provided, combining)
    val candidates =
        alternatives.map { alternative ->
            val result = literalNormalizer.compare(alternative, provided, combining)
            if (result.correct) return renderLiteralComparison(alternative, provided, combining, literalNormalizer, result)
            alternative to result
        }
    // Matching above is exhaustive; the bounded distance computation below only selects
    // feedback for wrong answers. It can never make a wrong answer correct.
    val cleanedPrimary = cleanedPrimaryAnswer(primary, combining, nativeCompare) ?: return primaryHtml
    val distance = FeedbackDistance(normalizedProvided)
    var bestScore = distance.score(literalNormalizer.normalize(cleanedPrimary, combining)) ?: return primaryHtml
    var best: Pair<String, NormalizedAnswerComparison>? = null
    for (candidate in candidates) {
        if (candidate.second.expected.isBlank()) continue
        val score = distance.score(candidate.second.expected) ?: return primaryHtml
        // Primary first, then row order for deterministic ties.
        if (score < bestScore) {
            bestScore = score
            best = candidate
        }
    }
    return best?.let { (expected, result) ->
        renderLiteralComparison(expected, provided, combining, literalNormalizer, result)
    } ?: primaryHtml
}

/** Unicode-code-point Levenshtein distance with a total work budget per evaluation. */
private class FeedbackDistance(
    provided: String,
) {
    private val input = provided.toCodePoints()
    private var remaining = 1_000_000L

    fun score(expected: String): Int? {
        val target = expected.toCodePoints()
        val work = (input.size.toLong() + 1) * (target.size.toLong() + 1)
        if (work > remaining) return null
        remaining -= work
        var previous = IntArray(target.size + 1) { it }
        var current = IntArray(target.size + 1)
        for (i in input.indices) {
            current[0] = i + 1
            for (j in target.indices) {
                val substitution = previous[j] + if (input[i] == target[j]) 0 else 1
                current[j + 1] = minOf(previous[j + 1] + 1, current[j] + 1, substitution)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[target.size]
    }
}

private fun String.toCodePoints(): IntArray {
    val result = IntArray(codePointCount(0, length))
    var offset = 0
    for (i in result.indices) {
        val point = codePointAt(offset)
        result[i] = point
        offset += Character.charCount(point)
    }
    return result
}
