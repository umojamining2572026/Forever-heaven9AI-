package com.example.data

import android.content.Context
import com.example.auth.SecurityCryptoHelper
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

data class BackupRecord(
    val fileName: String,
    val sizeBytes: Long,
    val createdAtMs: Long,
) {
    fun formattedDate(): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(createdAtMs))
}

/**
 * Real encrypted local backup & recovery manager using Android Keystore AES-256-GCM.
 * Backs up Memory, Notes, Knowledge Library, and Business records without exposing secrets.
 */
object DolphinBackupManager {
    private const val BACKUP_DIR_NAME = "encrypted_backups"

    private fun backupDir(context: Context): File =
        File(context.filesDir, BACKUP_DIR_NAME).apply { mkdirs() }

    private fun sha256(text: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun buildPlainBackupJson(context: Context): JSONObject {
        val memArr = JSONArray()
        DolphinMemoryStore.getAll(context).forEach { m ->
            memArr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("category", m.category)
                    put("content", m.content)
                    put("updatedAtMs", m.updatedAtMs)
                }
            )
        }

        val knowledgeArr = JSONArray()
        KnowledgeLibraryStore.getAll(context).forEach { k ->
            knowledgeArr.put(
                JSONObject().apply {
                    put("id", k.id)
                    put("title", k.title)
                    put("content", k.content)
                    put("sourceLabel", k.sourceLabel)
                    put("sourceUrl", k.sourceUrl)
                    put("savedAtMs", k.savedAtMs)
                }
            )
        }

        val notesArr = JSONArray()
        AutomationStore.getNotes(context).forEach { n ->
            notesArr.put(
                JSONObject().apply {
                    put("title", n.title)
                    put("body", n.body)
                }
            )
        }

        val bizCustomers = JSONArray()
        BusinessStore.getCustomers(context).forEach { c ->
            bizCustomers.put(
                JSONObject().apply {
                    put("name", c.name)
                    put("phone", c.phone)
                    put("notes", c.notes)
                }
            )
        }

        val bizProducts = JSONArray()
        BusinessStore.getProducts(context).forEach { p ->
            bizProducts.put(
                JSONObject().apply {
                    put("name", p.name)
                    put("price", p.price)
                    put("stock", p.stock)
                    put("isService", p.isService)
                }
            )
        }

        val dataObj = JSONObject().apply {
            put("memory", memArr)
            put("knowledge", knowledgeArr)
            put("notes", notesArr)
            put("customers", bizCustomers)
            put("products", bizProducts)
        }
        val payloadStr = dataObj.toString()
        return JSONObject().apply {
            put("version", 1)
            put("createdAtMs", System.currentTimeMillis())
            put("sha256", sha256(payloadStr))
            put("data", dataObj)
        }
    }

    fun createEncryptedBackup(context: Context): Result<BackupRecord> = runCatching {
        val raw = buildPlainBackupJson(context).toString()
        val encrypted = SecurityCryptoHelper.encrypt(raw)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(backupDir(context), "dolphin_backup_$stamp.enc")
        outFile.writeText(encrypted, Charsets.UTF_8)
        BackupRecord(
            fileName = outFile.name,
            sizeBytes = outFile.length(),
            createdAtMs = outFile.lastModified(),
        )
    }

    fun listBackups(context: Context): List<BackupRecord> =
        backupDir(context).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".enc") }
            ?.sortedByDescending { it.lastModified() }
            ?.map {
                BackupRecord(
                    fileName = it.name,
                    sizeBytes = it.length(),
                    createdAtMs = it.lastModified(),
                )
            }
            .orEmpty()

    fun restoreEncryptedBackup(context: Context, fileName: String): Result<String> = runCatching {
        val file = File(backupDir(context), fileName)
        require(file.exists() && file.parentFile?.canonicalPath == backupDir(context).canonicalPath) {
            "Backup ntiyabonetse."
        }
        val decrypted = SecurityCryptoHelper.decrypt(file.readText(Charsets.UTF_8))
        val envelope = JSONObject(decrypted)
        val dataObj = envelope.getJSONObject("data")
        val expectedHash = envelope.optString("sha256")
        if (expectedHash.isNotBlank()) {
            require(sha256(dataObj.toString()) == expectedHash) {
                "Backup yarahinduwe canke yononekaye (checksum failed)."
            }
        }

        var restoredCount = 0
        val existingMemories = DolphinMemoryStore.getAll(context).map { it.content }.toMutableSet()
        dataObj.optJSONArray("memory")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val content = o.optString("content")
                if (content.isNotBlank() && content !in existingMemories) {
                    if (DolphinMemoryStore.add(context, o.optString("category", "Preference"), content).isSuccess) {
                        existingMemories.add(content)
                        restoredCount += 1
                    }
                }
            }
        }

        val existingKnowledge = KnowledgeLibraryStore.getAll(context).map { it.title + "|" + it.content }.toMutableSet()
        dataObj.optJSONArray("knowledge")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title")
                val content = o.optString("content")
                val sig = "$title|$content"
                if (content.isNotBlank() && sig !in existingKnowledge) {
                    KnowledgeLibraryStore.add(
                        context = context,
                        title = title,
                        content = content,
                        sourceLabel = o.optString("sourceLabel", "Backup"),
                        sourceUrl = o.optString("sourceUrl"),
                    )
                    existingKnowledge.add(sig)
                    restoredCount += 1
                }
            }
        }

        val existingNotes = AutomationStore.getNotes(context).map { it.title + "|" + it.body }.toMutableSet()
        dataObj.optJSONArray("notes")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title")
                val body = o.optString("body")
                val sig = "$title|$body"
                if ((title.isNotBlank() || body.isNotBlank()) && sig !in existingNotes) {
                    AutomationStore.addNote(context, title, body)
                    existingNotes.add(sig)
                    restoredCount += 1
                }
            }
        }

        "Vyagaruwe neza ($restoredCount ibintu bishasha vyagaruwe)."
    }

    fun deleteBackup(context: Context, fileName: String): Boolean {
        val file = File(backupDir(context), fileName)
        return if (file.exists() && file.parentFile?.canonicalPath == backupDir(context).canonicalPath) {
            file.delete()
        } else false
    }
}
