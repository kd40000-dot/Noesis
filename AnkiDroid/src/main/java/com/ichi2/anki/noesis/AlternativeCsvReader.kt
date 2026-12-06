// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noesis

import java.io.BufferedReader

/**
 * Strict streaming reader for the text CSV dialect used by Anki's native importer.
 * Blank physical lines and unquoted comment lines are ignored, as is the legacy
 * first-line tags directive. Quoted cells retain delimiters, newlines and literal quotes.
 * Malformed quoting is rejected instead of silently shifting alternative columns.
 */
internal class AlternativeCsvReader(
    private val reader: BufferedReader,
    private val delimiter: Char,
) {
    var recordNumber: Int = 0
        private set

    init {
        reader.mark(1)
        if (reader.read() != 0xfeff) reader.reset()
        reader.mark(5)
        val prefix = CharArray(5)
        var count = 0
        while (count < prefix.size) {
            val read = reader.read(prefix, count, prefix.size - count)
            if (read < 0) break
            count += read
        }
        if (count == prefix.size && String(prefix) == "tags:") {
            reader.readLine()
        } else {
            reader.reset()
        }
    }

    private fun consumeLineFeed(character: Char) {
        if (character != '\r') return
        reader.mark(1)
        if (reader.read() != '\n'.code) reader.reset()
    }

    fun next(): List<String>? {
        while (true) {
            reader.mark(1)
            when (val first = reader.read()) {
                -1 -> return null
                '#'.code -> reader.readLine()
                '\r'.code, '\n'.code -> consumeLineFeed(first.toChar())
                else -> {
                    reader.reset()
                    break
                }
            }
        }
        recordNumber++
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var closed = false

        fun finishCell() {
            cells.add(cell.toString())
            cell.setLength(0)
            closed = false
        }

        fun invalid(): Nothing = throw IllegalArgumentException("Invalid CSV quoting at record $recordNumber")

        while (true) {
            val code = reader.read()
            if (code < 0) {
                if (quoted) invalid()
                finishCell()
                return cells
            }
            val ch = code.toChar()
            if (quoted) {
                if (ch == '"') {
                    quoted = false
                    closed = true
                } else {
                    cell.append(ch)
                }
                continue
            }
            when {
                closed && ch == '"' -> {
                    cell.append('"')
                    quoted = true
                    closed = false
                }
                ch == delimiter -> finishCell()
                ch == '\r' || ch == '\n' -> {
                    consumeLineFeed(ch)
                    finishCell()
                    return cells
                }
                closed -> invalid()
                ch == '"' -> {
                    if (cell.isNotEmpty()) invalid()
                    quoted = true
                }
                else -> cell.append(ch)
            }
        }
    }
}
