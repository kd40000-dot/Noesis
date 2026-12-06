// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.noesis

import androidx.test.ext.junit.runners.AndroidJUnit4
import anki.import_export.CsvMetadata
import anki.import_export.ImportCsvRequest
import anki.import_export.ImportResponse
import com.ichi2.anki.RobolectricTest
import com.ichi2.anki.libanki.importCsvRaw
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.StringReader
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class AlternativeCsvImportTest : RobolectricTest() {
    private fun request(
        text: String,
        resolution: CsvMetadata.DupeResolution = CsvMetadata.DupeResolution.PRESERVE,
    ): ImportCsvRequest {
        val original = requireNotNull(col.notetypes.byName("Basic"))
        val model =
            if (AlternativeAnswerStorage.isProvisioned(original)) {
                original
            } else {
                AlternativeAnswerStorage.prepareNotetype(col, original).also {
                    col.modSchema(check = false)
                    col.notetypes.updateDict(it)
                }
            }
        val file = tempFolder.newFile()
        file.writeText(text)
        val metadata =
            CsvMetadata
                .newBuilder()
                .setDelimiter(CsvMetadata.Delimiter.COMMA)
                .setDeckId(1L)
                .setDupeResolution(resolution)
                .addAllColumnLabels(listOf("Question", "Answer 1", "Answer 2", "Answer 3"))
                .setGlobalNotetype(
                    CsvMetadata.MappedNotetype
                        .newBuilder()
                        .setId(model.id)
                        .addAllFieldColumns(listOf(1, 2, 0))
                        .build(),
                ).build()
        return ImportCsvRequest
            .newBuilder()
            .setPath(file.absolutePath)
            .setMetadata(metadata)
            .build()
    }

    @Test
    fun `native import preserves literal alternatives and uneven counts`() {
        val csv =
            "Question,Answer 1,Answer 2,Answer 3\r\n" +
                "Hello,Xin chào,\"a,b; c\",\"one\r\ntwo\"\r\n" +
                "Goodbye,Tạm biệt,\"<literal> & \"\"text\"\" 😀\",\r\n" +
                "Single,Only\n"
        val request = request(csv)
        val mapping = AlternativeCsvMapping("Back", listOf(3, 4), skipHeader = true)
        val source = File(request.path)
        val path =
            AlternativeCsvImport.prepare(col, request, mapping, tempFolder.root).use { prepared ->
                assertEquals(3, prepared.rowCount)
                assertEquals(2, prepared.multipleAnswerCount)
                assertEquals(listOf("a,b; c", "one\r\ntwo"), prepared.preview.first().alternatives)
                assertTrue(col.findNotes("").isEmpty())
                val result = ImportResponse.parseFrom(col.importCsvRaw(prepared.request.toByteArray()))
                assertEquals(3, result.log.newCount)
                prepared.request.path
            }
        assertTrue(!File(path).exists())
        assertEquals(csv, source.readText())
        val notes = col.findNotes("").map { col.getNote(it) }.associateBy { it.getItem("Front") }
        val hello = notes.getValue("Hello")
        assertEquals("Xin chào", hello.getItem("Back"))
        assertEquals(
            listOf("a,b; c", "one\r\ntwo"),
            AlternativeAnswerStorage.read(hello, "Back")?.alternatives,
        )
        assertEquals(
            listOf("<literal> & \"text\" 😀"),
            AlternativeAnswerStorage.read(notes.getValue("Goodbye"), "Back")?.alternatives,
        )
        assertNull(AlternativeAnswerStorage.read(notes.getValue("Single"), "Back"))
    }

    @Test
    fun `explicit column order and duplicate preservation use native import`() {
        val mapping = AlternativeCsvMapping("Back", listOf(4, 3))
        val first = request("Q,P,third,fourth\n")
        AlternativeCsvImport.prepare(col, first, mapping, tempFolder.root).use {
            col.importCsvRaw(it.request.toByteArray())
        }
        val existing = col.getNote(col.findNotes("").single())
        assertEquals(listOf("fourth", "third"), AlternativeAnswerStorage.read(existing, "Back")?.alternatives)
        val second = request("Q,new,changed,\n")
        AlternativeCsvImport.prepare(col, second, mapping, tempFolder.root).use {
            col.importCsvRaw(it.request.toByteArray())
        }
        val reloaded = col.getNote(col.findNotes("").single())
        assertEquals("P", reloaded.getItem("Back"))
        assertEquals(listOf("fourth", "third"), AlternativeAnswerStorage.read(reloaded, "Back")?.alternatives)
    }

    @Test
    fun `invalid mapping and malformed records never mutate the collection`() {
        val input = request("Q,P,alt\nBad,,another\n")
        assertFailsWith<IllegalArgumentException> {
            AlternativeCsvImport.prepare(col, input, AlternativeCsvMapping("Back", listOf(2)), tempFolder.root)
        }
        val failure =
            assertFailsWith<IllegalArgumentException> {
                AlternativeCsvImport.prepare(col, input, AlternativeCsvMapping("Back", listOf(3)), tempFolder.root)
            }
        assertTrue(failure.message.orEmpty().contains("Record 2"))
        val update = request("Q,P,alt\n", CsvMetadata.DupeResolution.UPDATE)
        assertFailsWith<IllegalArgumentException> {
            AlternativeCsvImport.prepare(col, update, AlternativeCsvMapping("Back", listOf(3)), tempFolder.root)
        }
        assertTrue(col.findNotes("").isEmpty())
        assertTrue(
            tempFolder.root
                .listFiles()
                .orEmpty()
                .none { it.name.startsWith("noesis-alternatives-") },
        )
    }

    @Test
    fun `reader preserves quoted delimiters and ignores native directives`() {
        val text = "\uFEFFtags:example\r\n#separator:semicolon\r\n\r\n\"#question\";primary;\"a;b\n#literal\"\r\n"
        val reader = AlternativeCsvReader(StringReader(text).buffered(), ';')
        assertEquals(listOf("#question", "primary", "a;b\n#literal"), reader.next())
        assertNull(reader.next())
        val malformed = AlternativeCsvReader(StringReader("Q,P,\"unfinished").buffered(), ',')
        assertFailsWith<IllegalArgumentException> { malformed.next() }
    }
}
