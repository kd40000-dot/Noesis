// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noesis

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ichi2.anki.RobolectricTest
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class TypedAnswerComparisonTest : RobolectricTest() {
    private fun compare(
        expected: String,
        provided: String,
        vararg rules: AnswerNormalizationRule,
    ): String = compareTypedAnswer(expected, provided, true, AnswerNormalizer(rules.toSet()), col::compareAnswer)

    private fun accepted(
        primary: String,
        alternatives: List<String>,
        provided: String,
        normalizer: AnswerNormalizer? = null,
        combining: Boolean = true,
    ): String = compareAcceptedAnswers(primary, alternatives, provided, combining, normalizer, col::compareAnswer)

    @Test
    fun `primary and every literal alternative are accepted independently of normalization`() {
        val alternatives = listOf("hiểm nguy", "<b> & [sound:literal.mp3]", "😀")
        assertTrue(isCorrectComparison(accepted("nguy hiểm", alternatives, "nguy hiểm")))
        for (answer in alternatives) {
            assertTrue(isCorrectComparison(accepted("nguy hiểm", alternatives, answer)))
        }
        val html = accepted("nguy hiểm", alternatives, alternatives[1])
        assertTrue("&lt;b&gt; &amp; [sound:literal.mp3]" in html)
        assertFalse("<b>" in html)
        assertFalse(isCorrectComparison(accepted("nguy hiểm", alternatives, "& [sound:literal.mp3]")))
    }

    @Test
    fun `normalization applies to all candidates but never accepts a prefix`() {
        val rules = AnswerNormalizer(setOf(AnswerNormalizationRule.IGNORE_CASE, AnswerNormalizationRule.IGNORE_PUNCTUATION))
        val alternatives = listOf("adb devices -l", "adb shell")
        assertTrue(isCorrectComparison(accepted("list devices", alternatives, "ADB devices -l.", rules)))
        assertFalse(isCorrectComparison(accepted("list devices", alternatives, "ADB devices", rules)))
        assertFalse(isCorrectComparison(accepted("list devices", alternatives, "ADB SHELL")))
        assertTrue(isCorrectComparison(accepted("list devices", alternatives, "ADB SHELL", rules)))
    }

    @Test
    fun `nearest answer provides diagnostic and ties favor primary then row order`() {
        val closest =
            accepted(
                "banana",
                listOf("thất bại", "apple"),
                "Thât bại",
                AnswerNormalizer(setOf(AnswerNormalizationRule.IGNORE_CASE)),
            )
        assertTrue("<span class=typeBad>â</span>" in closest)
        assertTrue("<span class=typeMissed>ấ</span>" in closest)
        assertFalse("banana" in closest)
        assertFalse(isCorrectComparison(closest))
        assertEquals(col.compareAnswer("cat", "bat"), accepted("cat", listOf("hat"), "bat"))
        val rowTie = accepted("elephant", listOf("cat", "hat"), "bat")
        assertTrue("<span class=typeMissed>c</span>" in rowTie)
    }

    @Test
    fun `blank input ordinary cards and nc modifier retain intended behavior`() {
        assertEquals(col.compareAnswer("primary", ""), accepted("primary", listOf("alternate"), ""))
        assertEquals(col.compareAnswer("primary", "other"), accepted("primary", emptyList(), "other"))
        assertTrue(isCorrectComparison(accepted("primary", listOf("é"), "e\u0301")))
        assertTrue(isCorrectComparison(accepted("primary", listOf("é"), "e", combining = false)))
        assertFalse(isCorrectComparison(accepted("primary", listOf("é"), "e")))
    }

    @Test
    fun `feedback budget never changes correctness`() {
        val longAnswer = "a".repeat(1100)
        assertTrue(isCorrectComparison(accepted("primary", listOf(longAnswer), longAnswer)))
        assertFalse(isCorrectComparison(accepted("primary", listOf(longAnswer), longAnswer + "b")))
    }

    @Test
    fun `disabled preserves exact upstream output`() {
        val expected = "<b>nguy hiểm.</b>"
        val provided = "Nguy hiểm-"
        assertEquals(col.compareAnswer(expected, provided), compareTypedAnswer(expected, provided, true, null, col::compareAnswer))
    }

    @Test
    fun `correct normalized answer preserves original strings`() {
        val result = compare("nguy hiểm.", "Nguy hiểm-", AnswerNormalizationRule.IGNORE_CASE, AnswerNormalizationRule.IGNORE_PUNCTUATION)
        assertTrue("Nguy hiểm-" in result)
        assertTrue("nguy hiểm." in result)
        assertTrue("class=typeGood" in result)
        assertFalse("class=typeBad" in result)
        assertFalse("class=typeMissed" in result)
    }

    @Test
    fun `vietnamese mismatch highlights only incorrect accented letter`() {
        val result = compare("thất bại", "Thât bại", AnswerNormalizationRule.IGNORE_CASE)
        assertTrue("<span class=typeGood>Th</span>" in result)
        assertTrue("<span class=typeBad>â</span>" in result)
        assertTrue("<span class=typeMissed>ấ</span>" in result)
        assertTrue("<span class=typeGood>t bại</span>" in result)
    }

    @Test
    fun `ignored punctuation stays green while missing suffix stays gray`() {
        val result =
            compare(
                "adb devices -l",
                "ADB devices.",
                AnswerNormalizationRule.IGNORE_CASE,
                AnswerNormalizationRule.IGNORE_PUNCTUATION,
            )
        assertTrue("<span class=typeGood>ADB devices.</span>" in result)
        assertTrue("class=typeMissed" in result)
        assertFalse("class=typeBad" in result)
    }

    @Test
    fun `word order mismatch projects to original positions`() {
        val result = compare("one two", "TWO oxe", AnswerNormalizationRule.IGNORE_CASE, AnswerNormalizationRule.IGNORE_WORD_ORDER)
        assertTrue("<span class=typeGood>TWO o</span>" in result)
        assertTrue("<span class=typeBad>x</span>" in result)
        assertTrue("<span class=typeMissed>n</span>" in result)
    }

    @Test
    fun `missing characters remain incorrect`() {
        val result =
            compare(
                "adb devices -l",
                "ADB devices",
                AnswerNormalizationRule.IGNORE_CASE,
                AnswerNormalizationRule.IGNORE_PUNCTUATION,
            )
        assertTrue("class=typeBad" in result || "class=typeMissed" in result)
    }

    @Test
    fun `uses native expected text stripping and escapes typed text`() {
        val result = compare("[sound:voice.mp3]<b>A</b> &lt;B&gt;", "a <b>", AnswerNormalizationRule.IGNORE_CASE)
        assertTrue("class=typeGood" in result)
        assertTrue("a &lt;b&gt;" in result)
        assertFalse("<b>" in result)
        assertFalse("sound:" in result)
    }

    @Test
    fun `empty input still reveals native answer and punctuation alone is not correct`() {
        assertEquals(col.compareAnswer("word", ""), compare("word", "", AnswerNormalizationRule.IGNORE_CASE))
        val result = compare(".", "-", AnswerNormalizationRule.IGNORE_PUNCTUATION)
        assertFalse("class=typeGood" in result)
    }

    @Test
    fun `explicit canonical disable cannot fall through to native green`() {
        val result = compare("é", "e\u0301")
        assertTrue("class=typeBad" in result)
        assertFalse("class=typeGood" in result)
    }
}
