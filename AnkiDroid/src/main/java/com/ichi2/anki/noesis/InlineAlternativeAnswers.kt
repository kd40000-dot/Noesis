// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noesis

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatImageButton
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.ichi2.anki.R
import com.ichi2.anki.libanki.Note

/**
 * A note-local inline draft. Blank rows are allowed while editing, but never serialized.
 * The native editor owns Save, undo and collection mutation.
 */
internal class InlineAlternativeAnswers(
    private val note: Note,
    private val parent: LinearLayout,
    private val anchors: List<View>,
    restored: Bundle?,
    private val requestProvision: () -> Unit,
    private val onChanged: () -> Unit,
) {
    private data class Rows(
        var active: Boolean = false,
        val values: MutableList<String> = mutableListOf(),
    )

    private val context = parent.context
    private val fields = note.notetype.fieldsNames.filterNot { it == AlternativeAnswerStorage.FIELD_NAME }
    private val provisioned = AlternativeAnswerStorage.isProvisioned(note.notetype)
    private val original = if (provisioned) note.getItem(AlternativeAnswerStorage.FIELD_NAME) else ""
    private val drafts = fields.associateWith { Rows() }
    private val header = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val section = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var selected: String? = null
    private var enabled = false
    private var readable = true
    var dirty = false
        private set

    init {
        try {
            if (provisioned) {
                for ((field, rows) in drafts) {
                    val initial = AlternativeAnswerEditorDraft.open(note, field, original).initial ?: continue
                    rows.active = initial.enabled
                    rows.values.addAll(initial.alternatives)
                }
                enabled = drafts.values.any { it.active }
                selected =
                    fields.firstOrNull { drafts.getValue(it).active }
                        ?: fields.firstOrNull { drafts.getValue(it).values.isNotEmpty() }
                restore(restored)
            }
        } catch (_: Exception) {
            readable = false
        }
        parent.addView(header, 0)
        renderHeader()
    }

    private fun changed() {
        dirty = true
        onChanged()
    }

    fun enableAfterProvision() {
        if (!provisioned || !readable) return
        enabled = true
        changed()
        renderHeader()
    }

    fun detach() {
        parent.removeView(section)
        parent.removeView(header)
    }

    private fun renderHeader() {
        header.removeAllViews()
        val toggle =
            MaterialSwitch(context).apply {
                id = R.id.noesis_inline_answers_toggle
                isSaveEnabled = false
                setText(R.string.noesis_answers_enabled)
                isChecked = enabled
                isEnabled = readable
            }
        header.addView(toggle)
        toggle.setOnCheckedChangeListener { _, checked ->
            if (checked && !provisioned) {
                // Leave the control off until the native schema operation has succeeded.
                toggle.isChecked = false
                requestProvision()
            } else if (checked != enabled) {
                enabled = checked
                if (checked) selected?.let { field -> drafts.getValue(field).active = drafts.getValue(field).values.isNotEmpty() }
                changed()
                renderHeader()
            }
        }
        if (!readable) {
            header.addView(TextView(context).apply { setText(R.string.noesis_answers_edit_error) })
        }
        if (enabled && readable) {
            val choices = listOf(context.getString(R.string.noesis_answers_select_field)) + fields
            val selector =
                Spinner(context).apply {
                    id = R.id.noesis_inline_answers_field
                    isSaveEnabled = false
                    contentDescription = context.getString(R.string.noesis_answers_select_field)
                    adapter =
                        ArrayAdapter(context, android.R.layout.simple_spinner_item, choices).apply {
                            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                        }
                    setSelection(selected?.let { fields.indexOf(it) + 1 } ?: 0)
                }
            header.addView(selector)
            selector.onItemSelectedListener =
                object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>?,
                        view: View?,
                        position: Int,
                        id: Long,
                    ) {
                        if (selector.parent != header || !enabled) return
                        val field = fields.getOrNull(position - 1)
                        if (field == selected) return
                        selected = field
                        field?.let { if (drafts.getValue(it).values.isNotEmpty()) drafts.getValue(it).active = true }
                        changed()
                        renderRows()
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                }
        }
        renderRows()
    }

    private fun renderRows(focusIndex: Int? = null) {
        parent.removeView(section)
        section.removeAllViews()
        val field = selected ?: return
        if (!enabled || !readable) return
        val index = note.notetype.fieldsNames.indexOf(field)
        val anchor = anchors.getOrNull(index) ?: return
        val anchorIndex = parent.indexOfChild(anchor)
        if (anchorIndex < 0) return
        val rows = drafts.getValue(field)
        val inset = (16 * context.resources.displayMetrics.density).toInt()
        section.setPadding(inset, 0, 0, 0)
        parent.addView(section, anchorIndex + 1)
        var focus: AppCompatEditText? = null
        rows.values.forEachIndexed { rowIndex, value ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val input =
                AppCompatEditText(context).apply {
                    isSaveEnabled = false
                    setHint(R.string.noesis_answers_alternative)
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    setText(value)
                    doAfterTextChanged {
                        rows.values[rowIndex] = it?.toString().orEmpty()
                        rows.active = true
                        changed()
                    }
                }
            row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val remove =
                AppCompatImageButton(context).apply {
                    setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
                    contentDescription = context.getString(R.string.noesis_answers_remove)
                    setOnClickListener {
                        rows.values.removeAt(rowIndex)
                        if (rows.values.isEmpty()) rows.active = false
                        changed()
                        renderRows()
                    }
                }
            row.addView(remove)
            section.addView(row)
            if (rowIndex == focusIndex) focus = input
        }
        section.addView(
            MaterialButton(context).apply {
                id = R.id.noesis_inline_answers_add
                setText(R.string.noesis_answers_add)
                setOnClickListener {
                    rows.values.add("")
                    rows.active = true
                    changed()
                    renderRows(rows.values.lastIndex)
                }
            },
        )
        focus?.let { input ->
            input.requestFocus()
            input.post {
                if (input.isAttachedToWindow && input.hasFocus()) {
                    val keyboard = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    keyboard.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }
    }

    /**
     * Return a detached replacement, never mutating the note. Existing disabled values and
     * unrelated/unknown entries survive. A global off switch deactivates every known entry.
     */
    fun payload(): String {
        if (!dirty) return original
        require(provisioned && readable)
        require(drafts.values.none { rows -> rows.values.any { it.isBlank() } })
        require(!enabled || (selected != null && drafts.values.any { it.active && it.values.isNotEmpty() }))
        var result = original
        for ((field, rows) in drafts) {
            val draft = AlternativeAnswerEditorDraft.open(note, field, result)
            val active = enabled && rows.active && rows.values.isNotEmpty()
            val initial = draft.initial
            if (initial == null && rows.values.isEmpty()) continue
            if (initial != null && initial.enabled == active && initial.alternatives == rows.values) continue
            result = draft.apply(note, result, active, rows.values)
        }
        return result
    }

    fun saveState(): Bundle? {
        if (!dirty) return null
        return Bundle().apply {
            putLong("note", note.id)
            putLong("type", note.noteTypeId)
            putString("original", original)
            putStringArrayList("fields", ArrayList(fields))
            putBoolean("enabled", enabled)
            putString("selected", selected)
            putBoolean("dirty", dirty)
            for ((index, field) in fields.withIndex()) {
                val rows = drafts.getValue(field)
                putBoolean("active$index", rows.active)
                putStringArrayList("rows$index", ArrayList(rows.values))
            }
        }
    }

    private fun restore(state: Bundle?) {
        if (state == null || !state.getBoolean("dirty")) return
        require(state.getLong("note") == note.id && state.getLong("type") == note.noteTypeId)
        require(state.getString("original") == original && state.getStringArrayList("fields") == fields)
        selected = state.getString("selected")?.takeIf { it in fields }
        enabled = state.getBoolean("enabled")
        for ((index, field) in fields.withIndex()) {
            val rows = drafts.getValue(field)
            rows.active = state.getBoolean("active$index")
            rows.values.clear()
            rows.values.addAll(requireNotNull(state.getStringArrayList("rows$index")))
        }
        dirty = true
    }
}
