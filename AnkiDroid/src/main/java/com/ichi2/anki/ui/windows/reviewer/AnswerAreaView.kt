// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.ui.windows.reviewer

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.core.view.updateLayoutParams
import anki.scheduler.CardAnswer.Rating
import com.ichi2.anki.R
import com.ichi2.anki.databinding.ViewAnswerAreaBinding
import com.ichi2.anki.noesis.TypedRetryDecision

class AnswerAreaView : FrameLayout {
    constructor(context: Context) : this(context, null)
    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, 0)
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

    private val binding = ViewAnswerAreaBinding.inflate(LayoutInflater.from(context), this)
    private var currentTimes: AnswerButtonsNextTime? = null
    private var retryDecisions: Map<Rating, TypedRetryDecision> = emptyMap()

    fun setButtonListeners(
        onRatingClicked: (Rating) -> Unit,
        onShowAnswerClicked: () -> Unit,
    ) {
        binding.showAnswerButton.setOnClickListener { onShowAnswerClicked() }
        binding.againButton.setOnClickListener { onRatingClicked(Rating.AGAIN) }
        binding.hardButton.setOnClickListener { onRatingClicked(Rating.HARD) }
        binding.goodButton.setOnClickListener { onRatingClicked(Rating.GOOD) }
        binding.easyButton.setOnClickListener { onRatingClicked(Rating.EASY) }
    }

    fun setNextTimes(times: AnswerButtonsNextTime?) {
        currentTimes = times
        renderNextTimes()
    }

    internal fun setRetryDecisions(decisions: Map<Rating, TypedRetryDecision>) {
        retryDecisions = decisions
        binding.againButton.isEnabled = decisions[Rating.AGAIN] != TypedRetryDecision.Blocked
        binding.hardButton.isEnabled = decisions[Rating.HARD] != TypedRetryDecision.Blocked
        binding.goodButton.isEnabled = decisions[Rating.GOOD] != TypedRetryDecision.Blocked
        binding.easyButton.isEnabled = decisions[Rating.EASY] != TypedRetryDecision.Blocked
        renderNextTimes()
    }

    private fun renderNextTimes() {
        fun label(rating: Rating): String? =
            when (val decision = retryDecisions[rating]) {
                TypedRetryDecision.Retry -> context.getString(R.string.noesis_retry_button)
                TypedRetryDecision.Blocked -> null
                is TypedRetryDecision.Commit -> currentTimes?.forRating(decision.rating)
                null -> currentTimes?.forRating(rating)
            }
        binding.againButton.setNextTime(label(Rating.AGAIN))
        binding.hardButton.setNextTime(label(Rating.HARD))
        binding.goodButton.setNextTime(label(Rating.GOOD))
        binding.easyButton.setNextTime(label(Rating.EASY))
    }

    fun setRelativeHeight(buttonsHeightPercentage: Int) {
        if (buttonsHeightPercentage <= 100) return
        binding.answerButtonsLayout.post {
            binding.answerButtonsLayout.updateLayoutParams {
                height = binding.answerButtonsLayout.measuredHeight * buttonsHeightPercentage / 100
            }
        }
    }

    fun setAnswerState(isAnswerShown: Boolean) {
        if (isAnswerShown) {
            binding.showAnswerButton.visibility = INVISIBLE
            binding.answerButtonsLayout.visibility = VISIBLE
        } else {
            binding.showAnswerButton.visibility = VISIBLE
            binding.answerButtonsLayout.visibility = INVISIBLE
        }
    }

    fun hideHardAndEasyButtons() {
        binding.hardButton.visibility = GONE
        binding.easyButton.visibility = GONE
    }
}
