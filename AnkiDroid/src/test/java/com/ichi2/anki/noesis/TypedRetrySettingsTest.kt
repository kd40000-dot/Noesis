// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noesis

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ichi2.anki.RobolectricTest
import com.ichi2.anki.noesis.TypedRetrySetting.ENABLED
import com.ichi2.anki.noesis.TypedRetrySetting.REQUIRE_CORRECT
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class TypedRetrySettingsTest : RobolectricTest() {
    @Test
    fun `retry is opt in and other defaults match approved behavior`() {
        val deck = addDeck("Language")
        assertEquals(TypedRetryOptions(), col.typedRetryOptions(deck))
        assertFalse(col.typedRetrySettings().global(ENABLED))
    }

    @Test
    fun `global toggle and independent deck overrides persist`() {
        val a = addDeck("Language A")
        val b = addDeck("Language B")
        col.typedRetrySettings().setGlobal(ENABLED, true)
        col.typedRetrySettings().setDeckOverride(ENABLED, a, false)
        col.typedRetrySettings().setDeckOverride(REQUIRE_CORRECT, b, true)
        assertFalse(col.typedRetryOptions(a).enabled)
        assertTrue(col.typedRetryOptions(b).enabled)
        assertTrue(col.typedRetryOptions(b).requireCorrect)
        assertFalse(col.typedRetryOptions(a).requireCorrect)
        col.typedRetrySettings().resetDeckOverride(ENABLED, a)
        assertTrue(col.typedRetryOptions(a).enabled)
        assertFalse(col.answerNormalizationSettings().global(AnswerNormalizationRule.ENABLED))
    }

    @Test
    fun `matching the global retry toggle still retains an override`() {
        val deck = addDeck("Language")
        val settings = col.typedRetrySettings()
        settings.setDeckOverride(ENABLED, deck, false)
        settings.setGlobal(ENABLED, true)
        assertEquals(EffectiveBooleanSetting(false, true), settings.forDeck(ENABLED, deck))
        settings.resetDeckOverride(ENABLED, deck)
        assertEquals(EffectiveBooleanSetting(true, false), settings.forDeck(ENABLED, deck))
    }
}
