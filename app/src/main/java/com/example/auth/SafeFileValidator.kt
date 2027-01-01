package com.example.auth

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

data class ValidatedUploadFile(
    val safeFile: File,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
)

/**
 * Validates and sandboxes uploaded or user-selected files before processing.
 * Enforces scheme allowlists, MIME/extension hygiene, max file size ceilings,
 * and canonical path traversal checks inside app-private storage.
 */
object SafeFileValidator {
    const val DEFAULT_MAX_BYTES = 10L * 1024L * 1024L // 10 MB

    private val ALLOWED_SCHEMES = setOf("content", "file")
    private val DANGEROUS_EXTENSIONS = setOf(
        "apk", "dex", "jar", "so", "exe", "bat", "cmd", "sh", "msi", "vbs", "js", "elf",
    )
    private val ALLOWED_MIME_PREFIXES = listOf(
        "image/", "text/", "audio/", "application/pdf",
        "application/json",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/octet-stream",
    )

    fun validateFileName(rawName: String): Result<String> = runCatching {
        val cleaned = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trim('.', '_')
            .ifBlank { "upload_${UUID.randomUUID().toString().take(8)}" }
            .take(80)
        val ext = cleaned.substringAfterLast('.', "").lowercase(Locale.ROOT)
        require(ext !in DANGEROUS_EXTENSIONS) {
            "File ya .$ext ntiyemerewe kubera umutekano wa terefone."
        }
        cleaned
    }

    fun validateAndCopyToSandbox(
        context: Context,
        uri: Uri,
        maxBytes: Long = DEFAULT_MAX_BYTES,
    ): Result<ValidatedUploadFile> = runCatching {
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        require(scheme in ALLOWED_SCHEMES) {
            "Uri scheme '$scheme' ntiyemerewe kuri upload."
        }

        val resolver = context.contentResolver
        val rawMime = resolver.getType(uri)?.trim()?.lowercase(Locale.ROOT)
            ?.ifBlank { "application/octet-stream" }
            ?: "application/octet-stream"
        require(ALLOWED_MIME_PREFIXES.any { rawMime.startsWith(it) || rawMime == it }) {
            "Ubwoko bwa file '$rawMime' ntibushobora kwakirwa hano."
        }

        val queriedName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()

        val safeName = validateFileName(queriedName).getOrThrow()
        val sandboxRoot = File(context.filesDir, "safe_uploads").apply { mkdirs() }
        val targetFile = File(sandboxRoot, "${System.currentTimeMillis()}_$safeName")

        val canonicalRoot = sandboxRoot.canonicalPath
        val canonicalTarget = targetFile.canonicalPath
        require(canonicalTarget.startsWith(canonicalRoot + File.separator)) {
            "Path traversal blocking triggered."
        }

        var totalBytes = 0L
        val buffer = ByteArray(16 * 1024)
        val input = resolver.openInputStream(uri)
            ?: error("Ntivyashoboye kugura canke gusoma iyi file.")
        input.use { stream ->
            FileOutputStream(targetFile).use { out ->
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    totalBytes += read
                    if (totalBytes > maxBytes) {
                        targetFile.delete()
                        error("File ni nini cane (>${maxBytes / (1024 * 1024)} MB).")
                    }
                    out.write(buffer, 0, read)
                }
            }
        }
        require(totalBytes > 0L) {
            targetFile.delete()
            "File iri ubusa (0 bytes)."
        }

        ValidatedUploadFile(
            safeFile = targetFile,
            displayName = safeName,
            mimeType = rawMime,
            sizeBytes = totalBytes,
        )
    }

    fun pruneOldUploads(context: Context, maxAgeMs: Long = 24L * 60L * 60L * 1000L): Int {
        val sandboxRoot = File(context.filesDir, "safe_uploads")
        if (!sandboxRoot.exists()) return 0
        val cutoff = System.currentTimeMillis() - maxAgeMs
        var deleted = 0
        sandboxRoot.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff && file.delete()) {
                deleted++
            }
        }
        return deleted
    }
}
