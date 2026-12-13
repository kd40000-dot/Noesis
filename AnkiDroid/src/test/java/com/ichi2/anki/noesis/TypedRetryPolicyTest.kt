// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noesis

import anki.scheduler.CardAnswer.Rating
import org.junit.Test
import kotlin.test.assertEquals

class TypedRetryPolicyTest {
    private val enabled = TypedRetryOptions(enabled = true)
    private val ratings = listOf(Rating.AGAIN, Rating.HARD, Rating.GOOD, Rating.EASY)

    @Test
    fun `disabled mode and ordinary cards retain native ratings`() {
        for (rating in ratings) {
            for (result in TypedAttemptResult.entries) {
                assertEquals(TypedRetryDecision.Commit(rating), decide(TypedRetryOptions(), result, rating))
            }
            assertEquals(TypedRetryDecision.Commit(rating), decide(enabled, TypedAttemptResult.NOT_TYPED, rating))
            assertEquals(TypedRetryDecision.Commit(rating), decide(enabled, TypedAttemptResult.UNKNOWN, rating))
        }
    }

    @Test
    fun `first wrong Again retries and other ratings manually override`() {
        assertEquals(TypedRetryDecision.Retry, decide(enabled, TypedAttemptResult.INCORRECT, Rating.AGAIN))
        for (rating in ratings.drop(1)) {
            assertEquals(TypedRetryDecision.Commit(rating), decide(enabled, TypedAttemptResult.INCORRECT, rating))
        }
        val strict = enabled.copy(allowManualRating = false)
        assertEquals(setOf(Rating.AGAIN), TypedRetryPolicy.allowedRatings(strict, false, TypedAttemptResult.INCORRECT, false))
    }

    @Test
    fun `correct first attempt retains chosen rating`() {
        for (rating in ratings) {
            assertEquals(TypedRetryDecision.Commit(rating), decide(enabled, TypedAttemptResult.CORRECT, rating))
        }
    }

    @Test
    fun `only exempt blank first exposure bypasses retry`() {
        for (rating in ratings) {
            assertEquals(TypedRetryDecision.Commit(rating), decide(enabled, TypedAttemptResult.BLANK, rating, firstExposure = true))
        }
        assertEquals(TypedRetryDecision.Retry, decide(enabled, TypedAttemptResult.BLANK, Rating.AGAIN))
        assertEquals(
            TypedRetryDecision.Retry,
            decide(enabled.copy(exemptBlankFirstExposure = false), TypedAttemptResult.BLANK, Rating.AGAIN, firstExposure = true),
        )
        assertEquals(
            TypedRetryDecision.Retry,
            decide(enabled, TypedAttemptResult.BLANK, Rating.AGAIN, inRetry = true, firstExposure = true),
        )
    }

    @Test
    fun `incorrect retries keep failure rating locked`() {
        assertEquals(TypedRetryDecision.Retry, decide(enabled, TypedAttemptResult.INCORRECT, Rating.AGAIN, inRetry = true))
        for (rating in ratings.drop(1)) {
            assertEquals(
                TypedRetryDecision.Commit(Rating.AGAIN),
                decide(enabled, TypedAttemptResult.INCORRECT, rating, inRetry = true),
            )
        }
        val strict = enabled.copy(requireCorrect = true)
        assertEquals(setOf(Rating.AGAIN), TypedRetryPolicy.allowedRatings(strict, true, TypedAttemptResult.INCORRECT, false))
        for (rating in ratings.drop(1)) {
            assertEquals(TypedRetryDecision.Blocked, decide(strict, TypedAttemptResult.INCORRECT, rating, inRetry = true))
        }
    }

    @Test
    fun `correct retry commits Again for every valid rating`() {
        for (rating in ratings) {
            assertEquals(
                TypedRetryDecision.Commit(Rating.AGAIN),
                decide(enabled.copy(requireCorrect = true), TypedAttemptResult.CORRECT, rating, inRetry = true),
            )
            assertEquals(
                TypedRetryDecision.Commit(Rating.AGAIN),
                decide(TypedRetryOptions(), TypedAttemptResult.CORRECT, rating, inRetry = true),
            )
        }
    }

    @Test
    fun `missing evaluation during retry and invalid ratings never commit`() {
        for (rating in ratings) {
            assertEquals(TypedRetryDecision.Blocked, decide(enabled, TypedAttemptResult.UNKNOWN, rating, inRetry = true))
            assertEquals(TypedRetryDecision.Blocked, decide(enabled, TypedAttemptResult.NOT_TYPED, rating, inRetry = true))
        }
        assertEquals(TypedRetryDecision.Blocked, decide(enabled, TypedAttemptResult.CORRECT, Rating.UNRECOGNIZED))
    }

    @Test
    fun `classify native feedback without guessing unknown or blank inputs`() {
        assertEquals(TypedAttemptResult.BLANK, typedAttemptResult("", "<code id=typeans>answer</code>"))
        assertEquals(TypedAttemptResult.CORRECT, typedAttemptResult("a", "<code id=typeans><span class=typeGood>a</span></code>"))
        assertEquals(TypedAttemptResult.INCORRECT, typedAttemptResult("a", "<code id=typeans><span class=typeMissed>b</span></code>"))
        assertEquals(TypedAttemptResult.UNKNOWN, typedAttemptResult("a", "unrecognized"))
    }

    private fun decide(
        options: TypedRetryOptions,
        result: TypedAttemptResult,
        rating: Rating,
        inRetry: Boolean = false,
        firstExposure: Boolean = false,
    ): TypedRetryDecision = TypedRetryPolicy.decide(options, inRetry, result, firstExposure, rating)
}
