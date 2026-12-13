// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noesis

import com.ichi2.anki.libanki.Collection
import com.ichi2.anki.libanki.DeckId

/** Retry settings are independent of answer normalization and scheduling presets. */
internal enum class TypedRetrySetting(
    override val key: String,
    override val defaultValue: Boolean,
) : BooleanSetting {
    ENABLED("enabled", false),
    EXEMPT_BLANK_FIRST_EXPOSURE("exemptBlankFirstExposure", true),
    ALLOW_MANUAL_RATING("allowManualRating", true),
    REQUIRE_CORRECT("requireCorrect", false),
    CLEAR_INPUT("clearInput", true),
    SHOW_ATTEMPT_COUNTER("showAttemptCounter", false),
}

internal fun Collection.typedRetrySettings(): InheritedBooleanSettings<TypedRetrySetting> =
    InheritedBooleanSettings(this, "noesis.typedRetry.v1")

/** One immutable settings snapshot for a review episode, not mutable global state. */
internal data class TypedRetryOptions(
    val enabled: Boolean = false,
    val exemptBlankFirstExposure: Boolean = true,
    val allowManualRating: Boolean = true,
    val requireCorrect: Boolean = false,
    val clearInput: Boolean = true,
    val showAttemptCounter: Boolean = false,
)

internal fun Collection.typedRetryOptions(deckId: DeckId): TypedRetryOptions {
    val values = typedRetrySettings().snapshot(TypedRetrySetting.entries, deckId)
    return TypedRetryOptions(
        enabled = values.getValue(TypedRetrySetting.ENABLED).value,
        exemptBlankFirstExposure = values.getValue(TypedRetrySetting.EXEMPT_BLANK_FIRST_EXPOSURE).value,
        allowManualRating = values.getValue(TypedRetrySetting.ALLOW_MANUAL_RATING).value,
        requireCorrect = values.getValue(TypedRetrySetting.REQUIRE_CORRECT).value,
        clearInput = values.getValue(TypedRetrySetting.CLEAR_INPUT).value,
        showAttemptCounter = values.getValue(TypedRetrySetting.SHOW_ATTEMPT_COUNTER).value,
    )
}
