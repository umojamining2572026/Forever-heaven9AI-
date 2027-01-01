package com.example.ai

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.example.R
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PickedDocumentPayload(
    val fileName: String,
    val mimeType: String,
    val textContent: String,
    val fileBase64: String,
    val sizeBytes: Long,
) {
    val isBinaryAttachment: Boolean get() = fileBase64.isNotBlank()
}

/**
 * Handles real PDF / image / text document reading, real PDF report export
 * using Android PdfDocument, and completion notifications for background server jobs.
 */
object DocumentReportHelper {
    private const val MAX_BINARY_BYTES = 6 * 1024 * 1024 // ~6 MB limit
    private const val MAX_TEXT_CHARS = 16_000
    private const val JOB_CHANNEL_ID = "dolphin_ai_10_jobs"
    private const val JOB_CHANNEL_NAME = "DOLPHIN AI 10 Background Tasks"

    fun readDocument(context: Context, uri: Uri): Result<PickedDocumentPayload> = runCatching {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(uri)?.trim()?.lowercase(Locale.ROOT)
            ?.ifBlank { "application/octet-stream" }
            ?: "application/octet-stream"
        val fileName = resolveDisplayName(context, uri)

        val isText = mimeType.startsWith("text/") ||
            mimeType == "application/json" ||
            fileName.endsWith(".txt", ignoreCase = true) ||
            fileName.endsWith(".csv", ignoreCase = true) ||
            fileName.endsWith(".json", ignoreCase = true) ||
            fileName.endsWith(".md", ignoreCase = true)

        val isDocx = mimeType == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ||
            fileName.endsWith(".docx", ignoreCase = true)

        if (isDocx) {
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Ntivyashoboye gusoma iyi file ya Word (.docx).")
            val extracted = extractDocxText(bytes).take(MAX_TEXT_CHARS)
            require(extracted.isNotBlank()) { "Iyi file ya Word (.docx) nta nyandiko yasomwe." }
            PickedDocumentPayload(
                fileName = fileName,
                mimeType = "text/plain",
                textContent = extracted,
                fileBase64 = "",
                sizeBytes = bytes.size.toLong(),
            )
        } else if (isText) {
            val text = resolver.openInputStream(uri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText().take(MAX_TEXT_CHARS)
            }.orEmpty()
            require(text.isNotBlank()) { "File nta nyandiko irimo." }
            PickedDocumentPayload(
                fileName = fileName,
                mimeType = if (mimeType.startsWith("text/")) mimeType else "text/plain",
                textContent = text,
                fileBase64 = "",
                sizeBytes = text.toByteArray(Charsets.UTF_8).size.toLong(),
            )
        } else {
            val allowedBinary = mimeType == "application/pdf" ||
                mimeType.startsWith("image/") ||
                fileName.endsWith(".pdf", ignoreCase = true)
            require(allowedBinary) {
                "Hitamwo PDF, Word (.docx), Ifoto (PNG/JPG), canke TXT/CSV/JSON."
            }
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Ntivyashoboye gusoma iyi file.")
            require(bytes.isNotEmpty()) { "File iri ubusa." }
            require(bytes.size <= MAX_BINARY_BYTES) {
                "File ni nini cane (${bytes.size / (1024 * 1024)} MB). Uruguru ni 6 MB."
            }
            val effectiveMime = if (fileName.endsWith(".pdf", ignoreCase = true)) "application/pdf" else mimeType
            PickedDocumentPayload(
                fileName = fileName,
                mimeType = effectiveMime,
                textContent = "",
                fileBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
                sizeBytes = bytes.size.toLong(),
            )
        }
    }

    internal fun extractDocxText(docxBytes: ByteArray): String {
        val xmlBytes = java.util.zip.ZipInputStream(docxBytes.inputStream()).use { zis ->
            var entry = zis.nextEntry
            var found: ByteArray? = null
            while (entry != null) {
                if (entry.name.equals("word/document.xml", ignoreCase = true)) {
                    found = zis.readBytes()
                    break
                }
                entry = zis.nextEntry
            }
            found
        } ?: return ""
        val xml = xmlBytes.toString(Charsets.UTF_8)
        return xml
            .replace(Regex("</w:p>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<w:tab[^>]*/>", RegexOption.IGNORE_CASE), "\t")
            .replace(Regex("<w:br[^>]*/>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    fun exportPdfReport(
        context: Context,
        title: String,
        body: String,
    ): Result<File> = runCatching {
        require(body.isNotBlank()) { "Nta makuru yo gushira muri PDF report." }
        val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeTitle = title.replace(Regex("[^a-zA-Z0-9_-]+"), "_").trim('_').take(28).ifBlank { "report" }
        val outFile = File(reportsDir, "DOLPHIN_AI_10_${safeTitle}_$stamp.pdf")
        val dateStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        val pdfBytes = buildPdfBytes(title = title.take(64), subtitle = "Generated Report · $dateStr", body = body)
        FileOutputStream(outFile).use { fos ->
            fos.write(pdfBytes)
        }
        outFile
    }

    internal fun buildPdfBytes(
        title: String,
        subtitle: String,
        body: String,
    ): ByteArray {
        val pageWidth = 595
        val pageHeight = 842
        val margin = 42
        val lineHeight = 16
        val maxCharsPerLine = 82

        val wrappedLines = wrapLinesByChars(body, maxCharsPerLine)
        val firstPageCapacity = 42
        val nextPageCapacity = 46

        val pageLineChunks = mutableListOf<List<String>>()
        var cursor = 0
        var pageIdx = 0
        while (cursor < wrappedLines.size || pageIdx == 0) {
            val cap = if (pageIdx == 0) firstPageCapacity else nextPageCapacity
            val end = minOf(wrappedLines.size, cursor + cap)
            pageLineChunks.add(wrappedLines.subList(cursor, end))
            cursor = end
            pageIdx++
            if (pageIdx >= 30) break
        }

        // Object layout:
        // 1: Catalog, 2: Pages, 3: Helvetica, 4: Helvetica-Bold
        // For each page i: contentStream = 5 + i*2, pageObj = 6 + i*2
        val totalPages = pageLineChunks.size
        val pageObjIds = (0 until totalPages).map { 6 + it * 2 }
        val out = java.io.ByteArrayOutputStream()
        val offsets = mutableMapOf<Int, Int>()

        fun writeAscii(s: String) {
            out.write(s.toByteArray(Charsets.ISO_8859_1))
        }

        fun writeObj(id: Int, content: String) {
            offsets[id] = out.size()
            writeAscii("$id 0 obj\n$content\nendobj\n")
        }

        writeAscii("%PDF-1.4\n")
        writeObj(1, "<< /Type /Catalog /Pages 2 0 R >>")
        writeObj(2, "<< /Type /Pages /Kids [${pageObjIds.joinToString(" ") { "$it 0 R" }}] /Count $totalPages >>")
        writeObj(3, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
        writeObj(4, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>")

        for (i in 0 until totalPages) {
            val lines = pageLineChunks[i]
            val sb = StringBuilder()
            var y: Int
            if (i == 0) {
                // Dark-blue / electric-blue ROG header banner
                sb.append("0.008 0.086 0.212 rg 0 758 595 84 re f\n")
                sb.append("0 0.898 1 rg 0 755 595 3 re f\n")
                sb.append("BT /F2 18 Tf 1 1 1 rg $margin 802 Td (${escapePdfText("DOLPHIN AI 10 - ROG")}) Tj ET\n")
                sb.append("BT /F1 10 Tf 0.84 0.91 1 rg $margin 780 Td (${escapePdfText(subtitle)}) Tj ET\n")
                sb.append("BT /F2 14 Tf 0.03 0.13 0.32 rg $margin 730 Td (${escapePdfText(title)}) Tj ET\n")
                y = 704
            } else {
                sb.append("0 0.898 1 rg 0 834 595 8 re f\n")
                y = 800
            }

            for (line in lines) {
                if (line.isNotEmpty()) {
                    sb.append("BT /F1 10.5 Tf 0.08 0.12 0.19 rg $margin $y Td (${escapePdfText(line)}) Tj ET\n")
                }
                y -= lineHeight
            }

            sb.append("BT /F1 9 Tf 0.39 0.45 0.55 rg $margin 24 Td (${escapePdfText("DOLPHIN AI 10 (ROG) - Page ${i + 1} of $totalPages")}) Tj ET\n")
            val streamBytes = sb.toString().toByteArray(Charsets.ISO_8859_1)
            val streamId = 5 + i * 2
            val pageId = 6 + i * 2
            offsets[streamId] = out.size()
            writeAscii("$streamId 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n")
            out.write(streamBytes)
            writeAscii("\nendstream\nendobj\n")
            writeObj(
                pageId,
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageWidth $pageHeight] " +
                    "/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents $streamId 0 R >>",
            )
        }

        val maxObj = 5 + totalPages * 2
        val xrefOffset = out.size()
        writeAscii("xref\n0 $maxObj\n")
        writeAscii("0000000000 65535 f \n")
        for (id in 1 until maxObj) {
            val off = offsets[id] ?: 0
            writeAscii(String.format(Locale.US, "%010d 00000 n \n", off))
        }
        writeAscii("trailer\n<< /Size $maxObj /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        return out.toByteArray()
    }

    private fun escapePdfText(raw: String): String {
        val asciiSafe = raw
            .replace('·', '-')
            .replace('—', '-')
            .replace('–', '-')
            .replace('•', '*')
            .replace('✓', 'v')
            .replace('\u2018', '\'')
            .replace('\u2019', '\'')
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .map { ch -> if (ch.code in 32..126) ch else ' ' }
            .joinToString("")
        return asciiSafe
            .replace("\\", "\\\\")
            .replace("(", "\\(")
            .replace(")", "\\)")
    }

    private fun wrapLinesByChars(text: String, maxChars: Int): List<String> {
        val out = mutableListOf<String>()
        for (rawLine in text.replace("\r\n", "\n").split('\n')) {
            if (rawLine.isBlank()) {
                out.add("")
                continue
            }
            val words = rawLine.trim().split(Regex("\\s+"))
            var current = ""
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (candidate.length <= maxChars) {
                    current = candidate
                } else {
                    if (current.isNotEmpty()) out.add(current)
                    current = if (word.length > maxChars) word.take(maxChars) else word
                }
            }
            if (current.isNotEmpty()) out.add(current)
        }
        return out
    }

    fun shareReportPdf(context: Context, pdfFile: File): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "DOLPHIN AI 10 · ROG Report")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Sangira PDF Report").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun notifyJobCompleted(
        context: Context,
        title: String,
        summary: String,
        notificationId: Int = (System.currentTimeMillis() and 0x7FFF).toInt(),
    ) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                JOB_CHANNEL_ID,
                JOB_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            manager.createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(context, JOB_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_fh)
            .setContentTitle(title.take(60))
            .setContentText(summary.take(140))
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary.take(600)))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(notificationId, notification) }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return queried?.trim().orEmpty().ifBlank {
            uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "document" } ?: "document"
        }
    }

    internal fun wrapParagraphs(text: String, paint: Paint, maxWidth: Float): List<String> {
        val out = mutableListOf<String>()
        for (rawLine in text.replace("\r\n", "\n").split('\n')) {
            if (rawLine.isBlank()) {
                out.add("")
                continue
            }
            val words = rawLine.trim().split(Regex("\\s+"))
            var current = ""
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) <= maxWidth) {
                    current = candidate
                } else {
                    if (current.isNotEmpty()) out.add(current)
                    current = word
                }
            }
            if (current.isNotEmpty()) out.add(current)
        }
        return out
    }
}
