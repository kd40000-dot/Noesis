// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.preferences

import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ichi2.anki.R
import com.ichi2.anki.RobolectricTest
import com.ichi2.anki.SingleFragmentActivity
import com.ichi2.anki.libanki.DeckId
import com.ichi2.anki.noesis.EffectiveBooleanSetting
import com.ichi2.anki.noesis.TypedRetrySetting.ENABLED
import com.ichi2.anki.noesis.TypedRetrySetting.REQUIRE_CORRECT
import com.ichi2.anki.noesis.typedRetrySettings
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class TypedRetrySettingsFragmentTest : RobolectricTest() {
    @Test
    fun `global switch commits to collection configuration`() {
        val fragment = openSettings()
        val row = fragment.retrySwitch
        assertFalse(row.isChecked)
        row.performClick()
        advanceRobolectricLooperUntil { row.isEnabled && row.isChecked }
        assertTrue(col.typedRetrySettings().global(ENABLED))
    }

    @Test
    fun `deck switch reset restores inheritance even when override equals global`() {
        val id = addDeck("Vietnamese")
        col.typedRetrySettings().setGlobal(ENABLED, true)
        val fragment = openSettings(id)
        val row = fragment.retrySwitch
        val reset = requireNotNull(fragment.findPreference<Preference>(row.key + ".reset"))
        assertTrue(row.isChecked)
        assertFalse(reset.isVisible)
        row.performClick()
        advanceRobolectricLooperUntil { row.isEnabled && !row.isChecked }
        assertTrue(reset.isVisible)
        row.performClick()
        advanceRobolectricLooperUntil { row.isEnabled && row.isChecked }
        assertTrue(reset.isVisible)
        assertEquals(EffectiveBooleanSetting(true, true), col.typedRetrySettings().forDeck(ENABLED, id))
        reset.performClick()
        advanceRobolectricLooperUntil { row.isEnabled && !reset.isVisible }
        assertTrue(row.isChecked)
        assertEquals(EffectiveBooleanSetting(true, false), col.typedRetrySettings().forDeck(ENABLED, id))
    }

    @Test
    fun `reset all clears every override without changing global defaults`() {
        val id = addDeck("Physics")
        col.typedRetrySettings().apply {
            setGlobal(ENABLED, true)
            setDeckOverride(ENABLED, id, false)
            setDeckOverride(REQUIRE_CORRECT, id, true)
        }
        val fragment = openSettings(id)
        val reset = requireNotNull(fragment.findPreference<Preference>("noesis_retry_reset_all"))
        assertTrue(reset.isEnabled)
        reset.performClick()
        advanceRobolectricLooperUntil { fragment.retrySwitch.isEnabled && !reset.isEnabled }
        assertTrue(fragment.retrySwitch.isChecked)
        assertEquals(EffectiveBooleanSetting(false, false), col.typedRetrySettings().forDeck(REQUIRE_CORRECT, id))
        assertTrue(col.typedRetrySettings().global(ENABLED))
    }

    private val TypedRetrySettingsFragment.retrySwitch: SwitchPreferenceCompat
        get() = requireNotNull(findPreference(getString(R.string.noesis_retry_enabled_key)))

    private fun openSettings(deckId: DeckId? = null): TypedRetrySettingsFragment {
        val activity =
            startActivityNormallyOpenCollectionWithIntent(
                SingleFragmentActivity::class.java,
                SingleFragmentActivity.getIntent(
                    targetContext,
                    TypedRetrySettingsFragment::class,
                    deckId?.let { TypedRetrySettingsFragment.argumentsForDeck(it) },
                ),
            )
        advanceRobolectricLooper()
        val fragment = activity.fragment as TypedRetrySettingsFragment
        advanceRobolectricLooperUntil { fragment.retrySwitch.isEnabled }
        return fragment
    }
}
