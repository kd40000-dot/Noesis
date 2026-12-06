// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noesis

import com.ichi2.anki.libanki.Collection
import com.ichi2.anki.libanki.DeckId
import org.jsoup.parser.Parser

/** Read a single snapshot for the card's home deck. Disabled means exact upstream behavior. */
internal fun Collection.answerNormalizer(deckId: DeckId): AnswerNormalizer? {
    val settings = answerNormalizationSettings().snapshot(AnswerNormalizationRule.entries, deckId)
    if (settings.getValue(AnswerNormalizationRule.ENABLED).value.not()) return null
    return AnswerNormalizer(settings.filterValues { it.value }.keys)
}

/**
 * Use the backend's blank-input rendering to recover its cleaned expected text.
 * This retains upstream HTML, media, entity and cloze handling without a second HTML stripper.
 * Never interpret learner input as HTML.
 */
internal fun compareTypedAnswer(
    expected: String,
    provided: String,
    combining: Boolean,
    normalizer: AnswerNormalizer?,
    nativeCompare: (String, String, Boolean) -> String,
): String {
    if (normalizer == null || provided.isEmpty()) return nativeCompare(expected, provided, combining)

    val expectedText = cleanedPrimaryAnswer(expected, combining, nativeCompare) ?: return incorrectHtml(provided, expected)
    val result = normalizer.compare(expectedText, provided, combining)

    if (result.correct) return correctHtml(provided, expectedText)

    // Prefer the exact upstream diff if no normalization changed either side.
    if (result.expected == expectedText && result.provided == provided) {
        val native = nativeCompare(expected, provided, combining)
        if ("class=typeBad" in native || "class=typeMissed" in native) return native
    }
    val projectedProvided = normalizer.project(provided, result.provided, combining)
    val projectedExpected = normalizer.project(expectedText, result.expected, combining)
    if (projectedProvided != null && projectedExpected != null) {
        val mismatch = projectedMismatch(projectedProvided, projectedExpected, ::escape)
        if (mismatch != null) return "$PREFIX${mismatch.provided}$ARROW${mismatch.expected}$SUFFIX"
    }

    // Rare context-sensitive transformations or very large inputs may not admit a safe
    // projection. Preserve native diagnostics where they still show a mismatch.
    val native = nativeCompare(expected, provided, combining)
    if ("class=typeBad" in native || "class=typeMissed" in native) return native
    return incorrectHtml(provided, expectedText)
}

/** The primary field is HTML; alternative rows are literal text and never use this cleaner. */
internal fun cleanedPrimaryAnswer(
    expected: String,
    combining: Boolean,
    nativeCompare: (String, String, Boolean) -> String,
): String? {
    val reveal = nativeCompare(expected, "", combining)
    if (!reveal.startsWith(PREFIX) || !reveal.endsWith(SUFFIX)) return null
    val encoded = reveal.removePrefix(PREFIX).removeSuffix(SUFFIX)
    if ('<' in encoded || '>' in encoded) return null
    return Parser.unescapeEntities(encoded, false)
}

internal fun isCorrectComparison(html: String): Boolean =
    html.startsWith(PREFIX) &&
        html.endsWith(SUFFIX) &&
        "<span class=typeGood>" in html &&
        "<span class=typeBad>" !in html &&
        "<span class=typeMissed>" !in html

internal fun renderLiteralComparison(
    expected: String,
    provided: String,
    combining: Boolean,
    normalizer: AnswerNormalizer,
    result: NormalizedAnswerComparison,
): String {
    if (result.correct) return correctHtml(provided, expected)
    val projectedProvided = normalizer.project(provided, result.provided, combining)
    val projectedExpected = normalizer.project(expected, result.expected, combining)
    if (projectedProvided != null && projectedExpected != null) {
        val mismatch = projectedMismatch(projectedProvided, projectedExpected, ::escape)
        if (mismatch != null) return "$PREFIX${mismatch.provided}$ARROW${mismatch.expected}$SUFFIX"
    }
    return incorrectHtml(provided, expected)
}

private fun correctHtml(
    provided: String,
    expected: String,
): String {
    val expectedHtml = good(expected)
    return if (provided == expected) {
        "$PREFIX$expectedHtml$SUFFIX"
    } else {
        "$PREFIX${good(provided)}$ARROW$expectedHtml$SUFFIX"
    }
}

private const val PREFIX = "<code id=typeans>"
private const val SUFFIX = "</code>"
private const val ARROW = "<br><span id=typearrow>&darr;</span><br>"

private fun good(text: String): String = "<span class=typeGood>${escape(text)}</span>"

private fun incorrectHtml(
    provided: String,
    expected: String,
): String =
    "<code id=typeans><span class=typeBad>${escape(provided)}</span>$ARROW" +
        "<span class=typeMissed>${escape(expected)}</span></code>"

private fun escape(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
