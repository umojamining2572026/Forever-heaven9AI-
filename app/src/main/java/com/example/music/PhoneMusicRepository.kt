package com.example.music

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PhoneSong(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val contentUri: Uri,
    val dateAddedSec: Long = 0L,
)

object PhoneMusicRepository {

    fun requiredAudioPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun hasAudioPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, requiredAudioPermission()) ==
            PackageManager.PERMISSION_GRANTED

    suspend fun loadAllSongs(context: Context): List<PhoneSong> = withContext(Dispatchers.IO) {
        if (!hasAudioPermission(context)) return@withContext emptyList()
        val results = mutableListOf<PhoneSong>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val selection = "${MediaStore.Audio.Media.DURATION} >= ?"
        val selectionArgs = arrayOf("3000")
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val displayCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = cursor.getString(displayCol).orEmpty()
                        .substringBeforeLast('.')
                        .replace('_', ' ')
                    val rawTitle = cursor.getString(titleCol).orEmpty().trim()
                    val title = rawTitle.ifBlank { displayName.ifBlank { "Indirimbo $id" } }
                    val rawArtist = cursor.getString(artistCol).orEmpty().trim()
                    val artist = if (rawArtist.isBlank() || rawArtist == "<unknown>") "Umuhanzi atazwi" else rawArtist
                    val album = cursor.getString(albumCol).orEmpty().trim()
                    val durationMs = cursor.getLong(durCol).coerceAtLeast(0L)
                    val dateAddedSec = if (dateCol >= 0) cursor.getLong(dateCol).coerceAtLeast(0L) else 0L
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id,
                    )
                    results.add(
                        PhoneSong(
                            id = id,
                            title = title,
                            artist = artist,
                            album = album,
                            durationMs = durationMs,
                            contentUri = uri,
                            dateAddedSec = dateAddedSec,
                        )
                    )
                }
            }
        }
        results
    }

    fun filterSongs(songs: List<PhoneSong>, query: String): List<PhoneSong> {
        val clean = normalize(query)
        if (clean.isBlank()) return songs
        val terms = clean.split(" ").filter { it.isNotBlank() }
        return songs.filter { song ->
            val haystack = normalize("${song.title} ${song.artist} ${song.album}")
            terms.all { it in haystack } || haystack.contains(clean)
        }
    }

    fun findBestMatch(songs: List<PhoneSong>, query: String): PhoneSong? {
        val cleanQuery = normalize(query)
        if (cleanQuery.isBlank() || songs.isEmpty()) return null
        val terms = cleanQuery.split(" ").filter { it.length >= 2 }

        var bestSong: PhoneSong? = null
        var bestScore = 0

        for (song in songs) {
            val titleNorm = normalize(song.title)
            val artistNorm = normalize(song.artist)
            val combined = "$titleNorm $artistNorm ${normalize(song.album)}"

            val score = when {
                titleNorm == cleanQuery -> 100
                titleNorm.startsWith(cleanQuery) -> 85
                titleNorm.contains(cleanQuery) -> 75
                combined.contains(cleanQuery) -> 60
                terms.isNotEmpty() -> {
                    val matched = terms.count { it in combined }
                    val titleMatched = terms.count { it in titleNorm }
                    if (matched == terms.size) 50 + titleMatched * 8
                    else if (matched > 0 && matched.toFloat() / terms.size.toFloat() >= 0.6f) {
                        25 + titleMatched * 6
                    } else 0
                }
                else -> 0
            }

            if (score > bestScore) {
                bestScore = score
                bestSong = song
            }
        }
        return if (bestScore >= 25) bestSong else null
    }

    fun prefersYouTubeMiniWindow(rawPrompt: String): Boolean {
        val low = rawPrompt.trim().lowercase(Locale.ROOT)
        return low.contains("youtube") ||
            low.contains("utube") ||
            low.contains("kadirisha") ||
            low.contains("mini window") ||
            low.contains("mini player") ||
            low.contains("nzaniri") ||
            low.contains("nzanira") ||
            low.contains("nzanire") ||
            low.contains("unzanire") ||
            low.contains("unzaniri") ||
            low.contains("bring me the song") ||
            low.contains("bring me song")
    }

    fun extractMusicQuery(rawPrompt: String): String? {
        val trimmed = rawPrompt.trim()
        if (trimmed.isBlank()) return null

        val patterns = listOf(
            Regex("^(?:ndagusaba\\s+)?(?:nzaniri|nzanira|nzanire|unzanire|unzaniri|zanira|zana|nzana|mpere|impa|mpa|nyereka|fungura|vuza|curanga|nyumviriza|ndabira|shakira|kura)\\s+(?:ururirimbo|indirimbo|akaririmbo|umuziki|song|music|video)?\\s*(?:rwitwa|kwitwa|yitwa|y'umuhanzi|rwa|rya|ya|y'|called|named|intitul[eé]e?|inayoitwa)?\\s*(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:ururirimbo|indirimbo|akaririmbo)\\s+(?:rwitwa|kwitwa|yitwa|ya|y'|rwa|rw')?\\s*(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:ja|genda)\\s+kuri\\s+youtube\\s+(?:unzanire|nzanire|unzaniri|nzanira|shakira|fungura|vuza)?\\s*(?:ururirimbo|indirimbo|song|music)?\\s*(?:rwitwa|kwitwa|yitwa|called|named)?\\s*(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:play|listen to|put on|bring me|fetch|find|search youtube for|open on youtube)\\s+(?:the\\s+song\\s+|song\\s+|music\\s+)?(?:called\\s+|named\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:joue|mets|ecoute|écoute|apporte[- ]moi|cherche)\\s+(?:la\\s+chanson\\s+|la\\s+musique\\s+|le\\s+son\\s+)?(?:appel[eé]e?\\s+|intitul[eé]e?\\s+)?(.+)$", RegexOption.IGNORE_CASE),
            Regex("^(?:cheza|piga|imba|niletee|lete)\\s+(?:wimbo\\s+|nyimbo\\s+|muziki\\s+)?(?:unaoitwa\\s+|inayoitwa\\s+)?(.+)$", RegexOption.IGNORE_CASE),
        )

        val hasMusicWord = Regex("""(?i)\b(ururirimbo|indirimbo|akaririmbo|umuziki|song|music|chanson|musique|wimbo|nyimbo|youtube|utube)\b""")
            .containsMatchIn(trimmed)
        if (!hasMusicWord && !Regex("""(?i)^(vuza|curanga|nyumviriza|play|joue|cheza|piga)\s+""").containsMatchIn(trimmed)) {
            return null
        }

        for (regex in patterns) {
            val match = regex.matchEntire(trimmed) ?: continue
            val candidate = match.groupValues[1]
                .replace(Regex("[.?!]+$"), "")
                .replace(Regex("^(?:rwitwa|kwitwa|yitwa|ru|rw'|rwa|rya|y'|ya|kuri|from|sur|called|named)\\s+", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s+(?:kuri phone|muri phone|on phone|kuri youtube|on youtube|mu\\s*kadirisha(\\s+gato)?|mukadirisha(\\s+gato)?|irunyereke\\s+mu\\s*kadirisha(\\s+gato)?|uyinyereke\\s+mu\\s*kadirisha(\\s+gato)?|in\\s+a\\s+mini\\s+(?:window|player)|in\\s+mini\\s+player)$", RegexOption.IGNORE_CASE), "")
                .trim()
            if (candidate.length >= 2) return candidate
        }
        return null
    }

    fun openOnYouTube(context: Context, query: String): Boolean {
        val clean = query.trim()
        if (clean.isBlank()) return false

        // Try opening directly in the official YouTube app search
        val ytAppIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra("query", clean)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(ytAppIntent); true }.getOrDefault(false)) {
            return true
        }

        // Fallback: open YouTube search in browser / default handler
        val encoded = Uri.encode(clean)
        val webIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/results?search_query=$encoded"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(webIntent); true }.getOrDefault(false)
    }

    fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d", min, sec)
    }

    private fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw.lowercase().trim(), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
    }
}
