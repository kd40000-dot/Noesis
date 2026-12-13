// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noesis

import anki.scheduler.CardAnswer.Rating

/** The reviewer must supply an evaluation from the same attempt that is being rated. */
internal enum class TypedAttemptResult {
    NOT_TYPED,
    UNKNOWN,
    BLANK,
    INCORRECT,
    CORRECT,
}

internal sealed interface TypedRetryDecision {
    /** No scheduler call. Show the question for the same card again. */
    data object Retry : TypedRetryDecision

    /** Exactly one native scheduling operation using this effective rating. */
    data class Commit(
        val rating: Rating,
    ) : TypedRetryDecision

    /** No scheduler call or new attempt; the rating is unavailable. */
    data object Blocked : TypedRetryDecision
}

/**
 * Pure policy: never answers, advances, undoes or mutates a card. Reviewer adapters
 * own the episode lifecycle, guard stale events and commit via the native scheduler.
 *
 * A retry episode is identified by the reviewer, not by whether the scheduler
 * happens to return the same card ID again after an actual Again rating.
 */
internal object TypedRetryPolicy {
    fun decide(
        options: TypedRetryOptions,
        inRetry: Boolean,
        result: TypedAttemptResult,
        firstExposure: Boolean,
        selected: Rating,
    ): TypedRetryDecision {
        if (selected == Rating.UNRECOGNIZED) return TypedRetryDecision.Blocked

        // Once the first failure is locked in, an unavailable or blank evaluation
        // cannot turn it into a successful rating. Never silently commit a stale result.
        if (inRetry) {
            if (result == TypedAttemptResult.CORRECT) return TypedRetryDecision.Commit(Rating.AGAIN)
            if (result == TypedAttemptResult.UNKNOWN || result == TypedAttemptResult.NOT_TYPED) {
                return TypedRetryDecision.Blocked
            }
            if (selected == Rating.AGAIN) return TypedRetryDecision.Retry
            return if (options.requireCorrect) {
                TypedRetryDecision.Blocked
            } else {
                TypedRetryDecision.Commit(Rating.AGAIN)
            }
        }

        if (!options.enabled || result == TypedAttemptResult.NOT_TYPED || result == TypedAttemptResult.UNKNOWN) {
            return TypedRetryDecision.Commit(selected)
        }
        if (result == TypedAttemptResult.CORRECT ||
            (result == TypedAttemptResult.BLANK && firstExposure && options.exemptBlankFirstExposure)
        ) {
            return TypedRetryDecision.Commit(selected)
        }
        return when {
            selected == Rating.AGAIN -> TypedRetryDecision.Retry
            options.allowManualRating -> TypedRetryDecision.Commit(selected)
            else -> TypedRetryDecision.Blocked
        }
    }

    /** Available native button actions, derived from the exact policy used for rating. */
    fun allowedRatings(
        options: TypedRetryOptions,
        inRetry: Boolean,
        result: TypedAttemptResult,
        firstExposure: Boolean,
    ): Set<Rating> =
        Rating.entries
            .filter { decide(options, inRetry, result, firstExposure, it) != TypedRetryDecision.Blocked }
            .toSet()
}

/** Classify the exact comparison that is rendered, never a separate fuzzy match. */
internal fun typedAttemptResult(
    input: String,
    comparison: String,
): TypedAttemptResult =
    when {
        input.isBlank() -> TypedAttemptResult.BLANK
        isCorrectComparison(comparison) -> TypedAttemptResult.CORRECT
        "<span class=typeBad>" in comparison || "<span class=typeMissed>" in comparison -> TypedAttemptResult.INCORRECT
        else -> TypedAttemptResult.UNKNOWN
    }
