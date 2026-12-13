// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.previewer

import android.os.LocaleList
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.cardviewer.TypeAnswerModifiers
import com.ichi2.anki.common.annotations.NeedsTest
import com.ichi2.anki.libanki.Card
import com.ichi2.anki.libanki.DeckId
import com.ichi2.anki.libanki.Field
import com.ichi2.anki.noesis.TypedAttemptResult
import com.ichi2.anki.noesis.answerNormalizer
import com.ichi2.anki.noesis.compareAcceptedAnswers
import com.ichi2.anki.noesis.enabledAlternatives
import com.ichi2.anki.noesis.typedAttemptResult
import com.ichi2.anki.servicelayer.LanguageHintService
import com.ichi2.anki.servicelayer.LanguageHintService.languageHint
import org.intellij.lang.annotations.Language
import org.jetbrains.annotations.VisibleForTesting

/**
 * Handles `type in the answer card` properties
 *
 * @see [combining]
 * @see [imeHintLocales]
 * @see [noSuggest]
 * */
@NeedsTest("combining and non combining answers are properly parsed")
@NeedsTest("nosuggest modifier is parsed and composes with nc/cloze")
class TypeAnswer private constructor(
    private val text: String,
    /** whether combining characters should be compared. Defined by the presence of the
     *   `nc:` specifier in the type answer tag */
    private val combining: Boolean,
    /**
     * Whether keyboard suggestions, swiping and autocorrect should be disabled (#10352).
     *
     * @see com.ichi2.anki.model.FieldFilters.NoSuggestFilter
     */
    val noSuggest: Boolean,
    private val field: Field,
    private val deckId: DeckId,
    var expectedAnswer: String,
    private val originalExpected: String,
    private val alternatives: List<String>,
) {
    internal var attemptResult = TypedAttemptResult.UNKNOWN
        private set

    val font = field.font
    val fontSize = field.fontSize

    /** a field property specific to AnkiDroid that allows to automatically select
     *   a language for the keyboard. @see [LanguageHintService] */
    val imeHintLocales: LocaleList? by lazy {
        field.languageHint?.let { LocaleList(it) }
    }

    suspend fun answerFilter(typedAnswer: String = ""): String {
        val answerComparison =
            withCol {
                compareAcceptedAnswers(
                    expectedAnswer,
                    alternatives.takeIf { expectedAnswer == originalExpected }.orEmpty(),
                    typedAnswer,
                    combining,
                    answerNormalizer(deckId),
                    this::compareAnswer,
                )
            }

        attemptResult =
            if (expectedAnswer.isBlank()) TypedAttemptResult.NOT_TYPED else typedAttemptResult(typedAnswer, answerComparison)

        @Language("HTML")
        val repl = """<div style="font-family: '$font'; font-size: ${fontSize}px">$answerComparison</div>"""
        return typeAnsRe.replace(text, Regex.escapeReplacement(repl))
    }

    companion object {
        /** removes `[[type:]]` tags from the given [text] */
        fun removeTags(text: String): String = typeAnsRe.replace(text, "")

        /**
         * @return a [TypeAnswer] instance if [text] contains a `[[type:Field]]` tag
         * with a valid field name, or null if not.
         *
         * ([Source](https://github.com/ankitects/anki/blob/8af63f81eb235b8d21df4e8eeaa6e02f46b3fbf6/qt/aqt/reviewer.py#L702))
         */
        suspend fun getInstance(
            card: Card,
            text: String,
        ): TypeAnswer? {
            val match = typeAnsRe.find(text) ?: return null
            val rawField = match.groups[1]?.value ?: return null

            val modifiers = TypeAnswerModifiers.parse(rawField)
            val fields = withCol { card.noteType(this).fields }
            val typeAnswerField = fields.firstOrNull { it.name == modifiers.fieldName } ?: return null
            val (expectedAnswer, alternatives) =
                withCol {
                    val note = card.note(this)
                    val value = note.getItem(modifiers.fieldName)
                    if (modifiers.cloze) {
                        extractClozeForTyping(value, card.ord + 1) to emptyList()
                    } else {
                        value to note.enabledAlternatives(modifiers.fieldName)
                    }
                }

            return TypeAnswer(
                text = text,
                combining = modifiers.combining,
                noSuggest = modifiers.noSuggest,
                field = typeAnswerField,
                deckId = card.currentDeckId(),
                expectedAnswer = expectedAnswer,
                originalExpected = expectedAnswer,
                alternatives = alternatives,
            )
        }
    }
}

@VisibleForTesting
val typeAnsRe = Regex("\\[\\[type:(.+?)]]")
