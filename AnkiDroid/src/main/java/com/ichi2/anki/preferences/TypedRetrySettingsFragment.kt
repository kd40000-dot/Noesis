// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.preferences

import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.R
import com.ichi2.anki.SingleFragmentActivity
import com.ichi2.anki.libanki.Collection
import com.ichi2.anki.libanki.DeckId
import com.ichi2.anki.noesis.EffectiveBooleanSetting
import com.ichi2.anki.noesis.TypedRetrySetting
import com.ichi2.anki.noesis.typedRetrySettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import timber.log.Timber

/** Native settings page, independent of the web-based scheduling preset editor. */
class TypedRetrySettingsFragment : SettingsFragment() {
    override val preferenceResource: Int
        get() = R.xml.preferences_typed_retry
    override val analyticsScreenNameConstant: String
        get() = "prefs.noesis.typedRetry"

    private val deckId: DeckId?
        get() = arguments?.takeIf { it.containsKey(ARG_DECK_ID) }?.getLong(ARG_DECK_ID)

    private lateinit var scope: Preference
    private lateinit var switches: Map<TypedRetrySetting, SwitchPreferenceCompat>
    private val resets = mutableMapOf<TypedRetrySetting, Preference>()
    private var resetAll: Preference? = null
    private var busy = true

    override fun initSubscreen() {
        val context = requireContext()
        resets.clear()
        resetAll = null
        scope =
            Preference(context).apply {
                order = -3
                isSelectable = false
                isPersistent = false
                title = getString(R.string.noesis_normalization_loading)
                summary = getString(R.string.noesis_retry_summary)
            }
        preferenceScreen.addPreference(scope)

        switches =
            TypedRetrySetting.entries.associateWith { rule ->
                val row = requireNotNull(findPreference<SwitchPreferenceCompat>(getString(rule.preferenceKey)))
                row.order = rule.ordinal * 2
                row.isPersistent = false
                row.isEnabled = false
                row.setOnPreferenceChangeListener { _, newValue ->
                    update {
                        val settings = typedRetrySettings()
                        val id = deckId
                        if (id == null) {
                            settings.setGlobal(rule, newValue as Boolean)
                        } else {
                            settings.setDeckOverride(rule, id, newValue as Boolean)
                        }
                    }
                    // Render only the committed value, not an optimistic SharedPreferences write.
                    false
                }
                if (deckId != null) {
                    val reset =
                        Preference(context).apply {
                            key = row.key + ".reset"
                            order = rule.ordinal * 2 + 1
                            isPersistent = false
                            title = getString(R.string.noesis_normalization_reset_rule, row.title)
                            isVisible = false
                            setOnPreferenceClickListener {
                                update { typedRetrySettings().resetDeckOverride(rule, requireNotNull(deckId)) }
                                true
                            }
                        }
                    resets[rule] = reset
                    preferenceScreen.addPreference(reset)
                }
                row
            }

        if (deckId != null) {
            val reset =
                Preference(context).apply {
                    key = "noesis_retry_reset_all"
                    order = -2
                    isPersistent = false
                    setTitle(R.string.noesis_normalization_reset_all)
                    setSummary(R.string.noesis_normalization_reset_summary)
                    isEnabled = false
                    setOnPreferenceClickListener {
                        update { typedRetrySettings().resetAllDeckOverrides(requireNotNull(deckId)) }
                        true
                    }
                }
            resetAll = reset
            preferenceScreen.addPreference(reset)
        }
    }

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?,
    ) {
        super.onViewCreated(view, savedInstanceState)
        if (activity?.javaClass == SingleFragmentActivity::class.java) {
            // The standalone host already applies system-bar insets to its container.
            ViewCompat.setOnApplyWindowInsetsListener(view, null)
        }
        busy = false
        update { }
    }

    private fun update(change: Collection.() -> Unit) {
        if (busy) return
        busy = true
        switches.values.forEach { it.isEnabled = false }
        resets.values.forEach { it.isEnabled = false }
        resetAll?.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val id = deckId
                val snapshot =
                    withCol {
                        val name = id?.let { requireNotNull(decks.getLegacy(it)).also { deck -> require(deck.isNormal) }.name }
                        change(this)
                        val settings = typedRetrySettings()
                        val values =
                            TypedRetrySetting.entries.associateWith { rule ->
                                if (id == null) {
                                    EffectiveBooleanSetting(settings.global(rule), false)
                                } else {
                                    settings.forDeck(rule, id)
                                }
                            }
                        name to values
                    }
                scope.title =
                    snapshot.first?.let { getString(R.string.noesis_normalization_deck_scope, it) }
                        ?: getString(R.string.noesis_normalization_global_scope)
                scope.setSummary(R.string.noesis_retry_summary)
                snapshot.second.forEach { (rule, value) ->
                    switches.getValue(rule).apply {
                        isChecked = value.value
                        if (id != null) {
                            setSummary(
                                if (value.isOverridden) {
                                    R.string.noesis_normalization_overridden
                                } else {
                                    R.string.noesis_normalization_inherited
                                },
                            )
                        }
                        isEnabled = true
                    }
                    resets[rule]?.apply {
                        isVisible = value.isOverridden
                        isEnabled = value.isOverridden
                    }
                }
                resetAll?.isEnabled = snapshot.second.values.any { it.isOverridden }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.e(error, "Unable to update Noesis retry preferences")
                scope.setTitle(R.string.noesis_normalization_error)
                // Keep stale controls disabled rather than allowing edits to an uncertain state.
            } finally {
                busy = false
            }
        }
    }

    companion object {
        const val ARG_DECK_ID = "noesis_retry_deck_id"

        fun argumentsForDeck(deckId: DeckId): Bundle = Bundle().apply { putLong(ARG_DECK_ID, deckId) }
    }
}

private val TypedRetrySetting.preferenceKey: Int
    get() =
        when (this) {
            TypedRetrySetting.ENABLED -> R.string.noesis_retry_enabled_key
            TypedRetrySetting.EXEMPT_BLANK_FIRST_EXPOSURE -> R.string.noesis_retry_exempt_blank_key
            TypedRetrySetting.ALLOW_MANUAL_RATING -> R.string.noesis_retry_manual_key
            TypedRetrySetting.REQUIRE_CORRECT -> R.string.noesis_retry_require_correct_key
            TypedRetrySetting.CLEAR_INPUT -> R.string.noesis_retry_clear_input_key
            TypedRetrySetting.SHOW_ATTEMPT_COUNTER -> R.string.noesis_retry_counter_key
        }
