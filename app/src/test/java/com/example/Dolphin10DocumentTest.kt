package com.example

import android.content.Context
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.example.ai.DocumentReportHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Dolphin10DocumentTest {

    @Test
    fun appNameMatchesDolphinAi10() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("DOLPHIN AI 10", ctx.getString(R.string.app_name))
    }

    @Test
    fun exportPdfReportCreatesNonEmptyPdfFile() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val result = DocumentReportHelper.exportPdfReport(
            context = ctx,
            title = "ROG Inspection Report",
            body = "Summary:\n- DOLPHIN AI 10 upgraded cleanly.\n- Render HTTPS + Local Room active.\n\nNext Steps:\nConfigure RENDER_BACKEND_URL in Settings.",
        )
        assertTrue("Expected PDF export to succeed: ${result.exceptionOrNull()}", result.isSuccess)
        val file = result.getOrThrow()
        assertTrue("PDF file should exist", file.exists())
        assertTrue("PDF file should be non-empty", file.length() > 100L)
        assertTrue("PDF filename should end with .pdf", file.name.endsWith(".pdf"))
        val header = file.inputStream().use { ins ->
            val buf = ByteArray(4)
            ins.read(buf)
            String(buf, Charsets.US_ASCII)
        }
        assertEquals("%PDF", header)
        file.delete()
    }

    @Test
    fun exportPdfReportRejectsBlankBody() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val result = DocumentReportHelper.exportPdfReport(ctx, "Empty", "   ")
        assertTrue(result.isFailure)
    }

    @Test
    fun wrapParagraphsPreservesBlankLineSeparators() {
        val paint = Paint().apply { textSize = 11f }
        val lines = DocumentReportHelper.wrapParagraphs("Line one\n\nLine two", paint, 300f)
        assertTrue(lines.size >= 3)
        assertEquals("", lines[1])
    }

    @Test
    fun extractDocxTextReadsWordParagraphsAndUnescapesEntities() {
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            val xml = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p><w:r><w:t>DOLPHIN AI 10 &amp; ROG</w:t></w:r></w:p>
                    <w:p><w:r><w:t>Report &quot;Ready&quot;</w:t></w:r></w:p>
                  </w:body>
                </w:document>
            """.trimIndent().toByteArray(Charsets.UTF_8)
            zos.putNextEntry(java.util.zip.ZipEntry("word/document.xml"))
            zos.write(xml)
            zos.closeEntry()
        }
        val extracted = DocumentReportHelper.extractDocxText(baos.toByteArray())
        assertTrue("Expected title in extracted text: $extracted", extracted.contains("DOLPHIN AI 10 & ROG"))
        assertTrue("Expected second paragraph in extracted text: $extracted", extracted.contains("Report \"Ready\""))
    }
}
