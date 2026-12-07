// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noesis

import anki.import_export.CsvMetadata
import anki.import_export.ImportCsvRequest
import com.ichi2.anki.libanki.Collection
import java.io.File
import java.io.InputStreamReader
import java.io.Writer

/**
 * Explicit opt-in mapping. Native metadata still owns ordinary field, deck and tag
 * mappings; the selected answer field's ordinary mapping is the primary answer.
 * Source columns use the native backend's one-based convention.
 */
internal data class AlternativeCsvMapping(
    val answerField: String,
    val alternativeColumns: List<Int>,
    val skipHeader: Boolean = false,
)

internal data class AlternativeCsvPreviewRow(
    val record: Int,
    val firstField: String,
    val primary: String,
    val alternatives: List<String>,
)

/** Caller owns this private temporary file and must close it after native import. */
internal class PreparedAlternativeCsv(
    val request: ImportCsvRequest,
    val rowCount: Int,
    val multipleAnswerCount: Int,
    val preview: List<AlternativeCsvPreviewRow>,
    private val file: File,
) : AutoCloseable {
    override fun close() {
        file.delete()
    }
}

/**
 * Prepares a native import request without writing to the collection. Uses the existing
 * managed payload encoder and hands all actual note creation and duplicate handling to
 * the native importer. No ordinary CSV request uses this path implicitly.
 */
internal object AlternativeCsvImport {
    fun prepare(
        collection: Collection,
        request: ImportCsvRequest,
        mapping: AlternativeCsvMapping,
        cacheDirectory: File,
    ): PreparedAlternativeCsv {
        val metadata = request.metadata
        require(metadata.hasGlobalNotetype()) { "Select one destination note type" }
        require(
            metadata.dupeResolution == CsvMetadata.DupeResolution.PRESERVE ||
                metadata.dupeResolution == CsvMetadata.DupeResolution.DUPLICATE,
        ) { "Use Keep existing or Keep both; updating existing alternatives is not supported yet" }
        val model = requireNotNull(collection.notetypes.get(metadata.globalNotetype.id))
        val managedIndex =
            requireNotNull(AlternativeAnswerStorage.managedFieldIndex(model)) { "Provision alternative answer storage first" }
        val fieldIndex = model.fieldsNames.indexOf(mapping.answerField)
        require(fieldIndex >= 0 && fieldIndex != managedIndex) { "Select an ordinary answer field" }
        val fieldColumns = metadata.globalNotetype.fieldColumnsList.toMutableList()
        require(fieldColumns.size == model.fieldsNames.size) { "Refresh the native field mapping" }
        require(fieldColumns[managedIndex] == 0) { "Leave the internal Noesis field unmapped" }
        val firstColumn = fieldColumns.first()
        val primaryColumn = fieldColumns[fieldIndex]
        require(firstColumn > 0 && primaryColumn > 0) { "Map the first field and primary answer" }
        val alternativeColumns = mapping.alternativeColumns
        require(alternativeColumns.isNotEmpty() && alternativeColumns.all { it > 0 })
        require(alternativeColumns.distinct().size == alternativeColumns.size)
        val occupiedColumns = fieldColumns.filter { it > 0 } + listOf(metadata.tagsColumn, metadata.deckColumn, metadata.guidColumn)
        require(alternativeColumns.none { it in occupiedColumns }) {
            "Alternative columns must not map to ordinary fields, deck, tags or GUID"
        }
        val width = metadata.columnLabelsCount
        require(width in 1 until Int.MAX_VALUE)
        require((occupiedColumns + alternativeColumns).all { it in 0..width }) { "Select columns present in the source preview" }
        val delimiter =
            when (metadata.delimiter) {
                CsvMetadata.Delimiter.COMMA -> ','
                CsvMetadata.Delimiter.SEMICOLON -> ';'
                CsvMetadata.Delimiter.TAB -> '\t'
                CsvMetadata.Delimiter.PIPE -> '|'
                CsvMetadata.Delimiter.COLON -> ':'
                CsvMetadata.Delimiter.SPACE -> ' '
                else -> throw IllegalArgumentException("Unsupported CSV delimiter")
            }
        val source = File(request.path)
        require(source.isFile) { "CSV source does not exist" }
        val output = File.createTempFile("noesis-alternatives-", ".csv", cacheDirectory)
        try {
            val preview = mutableListOf<AlternativeCsvPreviewRow>()
            var count = 0
            var multipleCount = 0
            val note = collection.newNote(model)
            InputStreamReader(source.inputStream(), Charsets.UTF_8.newDecoder()).buffered().use { input ->
                output.bufferedWriter(Charsets.UTF_8).use { writer ->
                    val reader = AlternativeCsvReader(input, delimiter)
                    if (mapping.skipHeader) reader.next()
                    while (true) {
                        val row = reader.next() ?: break
                        val first = row.getOrElse(firstColumn - 1) { "" }
                        val primary = row.getOrElse(primaryColumn - 1) { "" }
                        require(first.isNotBlank() && primary.isNotBlank()) {
                            "Record ${reader.recordNumber}: missing first field or primary answer"
                        }
                        val alternatives =
                            alternativeColumns
                                .map { row.getOrElse(it - 1) { "" } }
                                .filterNot { it.isBlank() }
                        note.setItem(AlternativeAnswerStorage.FIELD_NAME, "")
                        if (alternatives.isNotEmpty()) {
                            AlternativeAnswerStorage.write(note, mapping.answerField, AlternativeAnswerSet(true, alternatives))
                            multipleCount++
                        }
                        val payload = note.getItem(AlternativeAnswerStorage.FIELD_NAME)
                        // Always quote cells so a literal leading # or tags: remains data.
                        // Missing trailing optional columns are padded only in non-update mode.
                        writer.writeRecord(List(width) { row.getOrElse(it) { "" } } + payload, delimiter)
                        count++
                        if (preview.size < 5) {
                            preview.add(AlternativeCsvPreviewRow(reader.recordNumber, first, primary, alternatives))
                        }
                    }
                }
            }
            require(count > 0) { "No CSV data records" }
            fieldColumns[managedIndex] = width + 1
            val mappedNotetype =
                metadata.globalNotetype
                    .toBuilder()
                    .clearFieldColumns()
                    .addAllFieldColumns(fieldColumns)
                    .build()
            val preparedMetadata =
                metadata
                    .toBuilder()
                    .setGlobalNotetype(mappedNotetype)
                    .addColumnLabels(AlternativeAnswerStorage.FIELD_NAME)
                    .clearPreview()
                    .build()
            val preparedRequest =
                request
                    .toBuilder()
                    .setPath(output.absolutePath)
                    .setMetadata(preparedMetadata)
                    .build()
            return PreparedAlternativeCsv(preparedRequest, count, multipleCount, preview, output)
        } catch (failure: Exception) {
            output.delete()
            throw failure
        }
    }

    private fun Writer.writeRecord(
        cells: List<String>,
        delimiter: Char,
    ) {
        cells.forEachIndexed { index, value ->
            if (index > 0) write(delimiter.code)
            write('"'.code)
            write(value.replace("\"", "\"\""))
            write('"'.code)
        }
        write('\n'.code)
    }
}
