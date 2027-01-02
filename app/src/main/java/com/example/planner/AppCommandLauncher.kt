package com.example.planner

import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import com.example.data.PhoneFavoritesStore
import java.net.URLEncoder
import java.util.Locale

data class InstalledAppInfo(
    val label: String,
    val packageName: String
)

data class PhoneCommandResult(
    val handled: Boolean,
    val replyText: String
)

object AppCommandLauncher {

    private const val VIDMATE_PACKAGE = "com.nemo.vidmate"

    @Volatile
    var lastOpenedAppLabel: String = ""
        private set

    @Volatile
    var lastOpenedAppPackage: String = ""
        private set

    private val APP_ALIASES: Map<String, List<String>> = mapOf(
        "vidmate" to listOf("vidmate", "vidimet", "vid mate", "com.nemo.vidmate"),
        "whatsapp" to listOf("whatsapp", "watsap", "whatsap", "com.whatsapp", "com.whatsapp.w4b"),
        "facebook" to listOf("facebook", "fb", "com.facebook.katana", "com.facebook.lite"),
        "instagram" to listOf("instagram", "insta", "ig", "com.instagram.android"),
        "tiktok" to listOf("tiktok", "tik tok", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "youtube" to listOf("youtube", "utube", "com.google.android.youtube"),
        "telegram" to listOf("telegram", "com.telegram.messenger", "org.telegram.messenger"),
        "messenger" to listOf("messenger", "com.facebook.orca"),
        "chrome" to listOf("chrome", "browser", "com.android.chrome"),
        "spotify" to listOf("spotify", "com.spotify.music"),
        "gmail" to listOf("gmail", "email", "mail", "com.google.android.gm"),
        "maps" to listOf("maps", "google maps", "ikarita", "com.google.android.apps.maps"),
        "calculator" to listOf("calculator", "calculatrice", "kalkulateri"),
        "clock" to listOf("clock", "alarm", "isaha", "horloge"),
        "gallery" to listOf("gallery", "photos", "amafoto", "galerie"),
        "camera" to listOf("camera", "kamera", "ifoto")
    )

    fun listInstalledApps(context: Context): List<InstalledAppInfo> {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }
        val ownPkg = context.packageName
        val byPackage = LinkedHashMap<String, InstalledAppInfo>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == ownPkg || byPackage.containsKey(pkg)) continue
            val label = ri.loadLabel(pm).toString().trim().ifBlank { pkg }
            byPackage[pkg] = InstalledAppInfo(label = label, packageName = pkg)
        }
        return byPackage.values.sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    /**
     * Checks whether the prompt is a VidMate / download command that should take priority
     * over the built-in music player search.
     */
    fun isDownloadOrVidmateCommand(rawText: String): Boolean {
        val low = rawText.trim().lowercase(Locale.ROOT)
        return low.contains("vidmate") ||
            low.contains("vidimet") ||
            low.contains("vid mate") ||
            (low.contains("download") && (low.contains("ururirimbo") || low.contains("indirimbo") || low.contains("video") || low.contains("song") || low.contains("music") || low.contains("rwitwa"))) ||
            (low.contains("kuramo") && (low.contains("ururirimbo") || low.contains("indirimbo") || low.contains("video")))
    }

    fun isVlcPlaybackCommand(rawText: String): Boolean {
        val low = rawText.trim().lowercase(Locale.ROOT)
        return low.contains("vlc") || low.contains("org.videolan.vlc")
    }

    fun tryExecuteVlcCommand(context: Context, rawText: String): PhoneCommandResult? {
        if (!isVlcPlaybackCommand(rawText)) return null
        val query = extractVlcSongQuery(rawText)
        val vlcPkg = "org.videolan.vlc"
        val pm = context.packageManager

        val intentsToTry = listOf(
            Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                setPackage(vlcPkg)
                putExtra("android.intent.extra.media.SEARCH_QUERY", query)
                putExtra(SearchManager.QUERY, query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_VIEW).apply {
                setPackage(vlcPkg)
                setDataAndType(Uri.parse("content://media/external/audio/media"), "audio/*")
                putExtra("android.intent.extra.media.SEARCH_QUERY", query)
                putExtra(SearchManager.QUERY, query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            pm.getLaunchIntentForPackage(vlcPkg)?.apply {
                putExtra(SearchManager.QUERY, query)
                putExtra("query", query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        ).filterNotNull()

        var opened = false
        for (intent in intentsToTry) {
            if (safeStart(context, intent)) {
                opened = true
                break
            }
        }

        if (!opened) {
            copyToClipboard(context, "Dolphin VLC Song", query)
            val launchFallback = pm.getLaunchIntentForPackage(vlcPkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launchFallback != null) {
                opened = safeStart(context, launchFallback)
            }
        }

        return PhoneCommandResult(
            handled = true,
            replyText = if (opened) {
                "Nafunguye VLC ngo ndagurangire \"$query\"!"
            } else {
                "VLC ntiraba iri kuri iyi telefone, ariko izina ry'indirimbo \"$query\" ryashizwe muri clipboard."
            }
        )
    }

    private fun extractVlcSongQuery(rawText: String): String {
        var cleaned = rawText.trim()
            .replace(Regex("""(?i)\b(shira|ururirimbo|indirimbo|akaririmbo|song|music|play|muri\s+vlc|kuri\s+vlc|vlc|org\.videolan\.vlc)\b"""), " ")
            .replace(Regex("""(?i)\b(ya|rwa|rya|y'|rw'|bya|kwa|from|by)\b"""), " ")
            .replace(Regex("""[",.:;!?]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return cleaned.ifBlank { rawText }
    }

    fun looksLikePhoneCommand(rawText: String): Boolean {
        val text = rawText.trim()
        if (text.isBlank()) return false
        val low = text.lowercase(Locale.ROOT)
        if (isVlcPlaybackCommand(text)) return true
        if (isDownloadOrVidmateCommand(text)) return true
        val asksAppList = (low.contains("apps") || low.contains("applications") || low.contains("ama app") || low.contains("ma app")) &&
            (low.contains("ziri") || low.contains("list") || low.contains("reka") || low.contains("nyereka") || low.contains("show") || low.contains("all") || low.contains("zose") || low == "apps")
        if (asksAppList) return true
        if (low.startsWith("hamagara ") || low.startsWith("call ") || low.startsWith("téléphoner ") || low.startsWith("telephoner ")) return true
        if (low.startsWith("sms ") || low.startsWith("andikira sms ")) return true
        if (low == "camera" || low == "kamera" || low.contains("fungura camera") || low.contains("fungura kamera") || low.contains("open camera") || low.contains("fata ifoto")) return true
        if (low == "settings" || low == "igenamiterere" || low.contains("fungura settings") || low.contains("open settings") || low.contains("fungura igenamiterere")) return true
        return !extractOpenAppTarget(text).isNullOrBlank()
    }

    fun tryExecutePhoneCommand(context: Context, rawText: String): PhoneCommandResult? {
        val text = rawText.trim()
        if (text.isBlank()) return null
        val low = text.lowercase(Locale.ROOT)

        // 0. VLC playback command
        if (isVlcPlaybackCommand(text)) {
            return tryExecuteVlcCommand(context, text)
        }

        // 1. VidMate / Download song or video command
        if (isDownloadOrVidmateCommand(text)) {
            return handleVidmateDownload(context, text)
        }

        // 2. List installed apps
        val asksAppList = (low.contains("apps") || low.contains("applications") || low.contains("ama app") || low.contains("ma app")) &&
            (low.contains("ziri") || low.contains("list") || low.contains("reka") || low.contains("nyereka") || low.contains("show") || low.contains("all") || low.contains("zose") || low == "apps")
        if (asksAppList) {
            val apps = listInstalledApps(context)
            if (apps.isEmpty()) {
                return PhoneCommandResult(
                    handled = true,
                    replyText = "Sinashoboye kuronka urutonde rwa applications ziri kuri telefone yawe ubu."
                )
            }
            val sample = apps.take(18).joinToString(", ") { it.label }
            val extra = if (apps.size > 18) " n'izindi ${apps.size - 18}" else ""
            return PhoneCommandResult(
                handled = true,
                replyText = "Ndashobora gufungura applications ${apps.size} ziri kuri telefone yawe: $sample$extra. Mbwira gusa ngo \"fungura <izina>\" canke \"genda kuri vidmate download <indirimbo>\"."
            )
        }

        // 3. Dialer / Call command
        if (low.startsWith("hamagara ") || low.startsWith("call ") || low.startsWith("téléphoner ") || low.startsWith("telephoner ")) {
            val target = text.substringAfter(' ').trim()
            val digits = target.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
            if (digits.length >= 3) {
                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val opened = safeStart(context, intent)
                return PhoneCommandResult(
                    handled = true,
                    replyText = if (opened) {
                        "Nafunguye aho uhamagarira inomero $digits. Fyonda buto yo guhamagara kugira wemeze."
                    } else {
                        "Sinashoboye gufungura aho uhamagarira kuri iyi telefone."
                    }
                )
            }
        }

        // 4. SMS command
        if (low.startsWith("sms ") || low.startsWith("andikira sms ")) {
            val rest = if (low.startsWith("andikira sms ")) text.substring(13).trim() else text.substring(4).trim()
            val parts = rest.split(" ", limit = 2)
            val phone = parts.firstOrNull()?.filter { it.isDigit() || it == '+' }.orEmpty()
            val body = parts.getOrNull(1).orEmpty()
            if (phone.length >= 3) {
                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")).apply {
                    if (body.isNotBlank()) putExtra("sms_body", body)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val opened = safeStart(context, intent)
                return PhoneCommandResult(
                    handled = true,
                    replyText = if (opened) {
                        "Nafunguye SMS kuri $phone${if (body.isNotBlank()) " hamwe n'ubutumwa bwateguwe" else ""}. Fyonda Send kugira wemeze."
                    } else {
                        "Sinashoboye gufungura application ya SMS."
                    }
                )
            }
        }

        // 5. Camera command
        if (low == "camera" || low == "kamera" || low.contains("fungura camera") || low.contains("fungura kamera") || low.contains("open camera") || low.contains("fata ifoto")) {
            val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val opened = safeStart(context, intent) || launchMatchingApp(context, "camera") != null
            return PhoneCommandResult(
                handled = true,
                replyText = if (opened) {
                    "Nafunguye Camera ya telefone yawe."
                } else {
                    "Sinashoboye gufungura Camera kuri iyi telefone."
                }
            )
        }

        // 6. Settings command
        if (low == "settings" || low == "igenamiterere" || low.contains("fungura settings") || low.contains("open settings") || low.contains("fungura igenamiterere")) {
            val intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val opened = safeStart(context, intent)
            return PhoneCommandResult(
                handled = true,
                replyText = if (opened) {
                    "Nafunguye Settings (Igenamiterere) za telefone yawe."
                } else {
                    "Sinashoboye gufungura Settings."
                }
            )
        }

        // 7. Generic open / launch any installed app
        val appTarget = extractOpenAppTarget(text)
        if (!appTarget.isNullOrBlank()) {
            val launched = launchMatchingApp(context, appTarget)
            return if (launched != null) {
                PhoneCommandResult(
                    handled = true,
                    replyText = "Nafunguye ${launched.label} kuri telefone yawe."
                )
            } else {
                PhoneCommandResult(
                    handled = true,
                    replyText = "Sinabonye application yitwa \"$appTarget\" kuri iyi telefone. Andika \"ama app ziri muri phone\" kugira urebe izo ndashobora gufungura."
                )
            }
        }

        return null
    }

    private fun handleVidmateDownload(context: Context, rawText: String): PhoneCommandResult {
        val query = extractDownloadQuery(rawText)
        if (query.isNotBlank()) {
            copyToClipboard(context, "Dolphin AI Download", query)
        }

        val apps = listInstalledApps(context)
        val vidmateApp = apps.firstOrNull {
            it.packageName == VIDMATE_PACKAGE ||
                it.label.lowercase(Locale.ROOT).contains("vidmate") ||
                it.packageName.lowercase(Locale.ROOT).contains("vidmate")
        }

        val targetPkg = vidmateApp?.packageName ?: VIDMATE_PACKAGE
        var openedVidmate = false

        if (query.isNotBlank()) {
            // Try passing search query directly to VidMate if it accepts ACTION_SEARCH or ACTION_SEND
            val searchIntent = Intent(Intent.ACTION_SEARCH).apply {
                setPackage(targetPkg)
                putExtra("query", query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            openedVidmate = safeStart(context, searchIntent)

            if (!openedVidmate) {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage(targetPkg)
                    putExtra(Intent.EXTRA_TEXT, query)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                openedVidmate = safeStart(context, sendIntent)
            }
        }

        if (!openedVidmate) {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launchIntent != null) {
                openedVidmate = safeStart(context, launchIntent)
            }
        }

        if (openedVidmate) {
            val detail = if (query.isNotBlank()) {
                "Nafunguye VidMate nashize izina \"$query\" muri clipboard (paste). Kubera amategeko y'umutekano ya Android, Dolphin ntishobora gufyonda buto ya Download ubwayo imbere muri VidMate — shyira paste (canke urabe search) hama ufyonde Download!"
            } else {
                "Nafunguye VidMate kuri telefone yawe. Mbwira izina ry'ururirimbo nkurangurire kandi ndarushire muri clipboard."
            }
            return PhoneCommandResult(handled = true, replyText = detail)
        }

        // VidMate is not installed: fall back cleanly to YouTube search / browser
        val encoded = URLEncoder.encode(query.ifBlank { "indirimbo nshya" }, "UTF-8")
        val ytUrl = "https://www.youtube.com/results?search_query=$encoded"
        val fallbackIntent = Intent(Intent.ACTION_VIEW, Uri.parse(ytUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val openedFallback = safeStart(context, fallbackIntent)

        return PhoneCommandResult(
            handled = true,
            replyText = if (openedFallback) {
                "VidMate ntiraba iri kuri iyi telefone, ariko nashize \"$query\" muri clipboard nafungura YouTube search kugira uyironke vuba."
            } else {
                "VidMate ntiraba iri kuri iyi telefone kandi sinashoboye gufungura browser. Izina \"$query\" ryashizwe muri clipboard."
            }
        )
    }

    private fun extractDownloadQuery(rawText: String): String {
        var cleaned = rawText.trim()
        val noisePatterns = listOf(
            Regex("""(?i)\b(genda\s+kuri|fungura|open|ouvre|go\s+to|enda\s+kuri)\b"""),
            Regex("""(?i)\b(vidmate|vidimet|vid\s+mate)\b"""),
            Regex("""(?i)\b(download|downlord|danilodi|kuramo|manura|télécharger|telecharger|udownload|ndownload|udownloade)\b"""),
            Regex("""(?i)\b(ururirimbo|indirimbo|akaririmbo|song|music|video|clip|audio|mp3|mp4)\b"""),
            Regex("""(?i)\b(rwitwa|yitwa|rwa|rya|y'|rw'|called|named|itwa|ku|kuri|mu|muri|please|ndagusaba|mbwira|igaca|ibikoro|ibikora|hama)\b""")
        )
        for (pattern in noisePatterns) {
            cleaned = pattern.replace(cleaned, " ")
        }
        return cleaned.replace(Regex("""[",.:;!?]+"""), " ").replace(Regex("""\s+"""), " ").trim()
    }

    private fun extractOpenAppTarget(rawText: String): String? {
        val prefixes = listOf(
            "kwiyo program ugurura ",
            "kw'iyo program ugurura ",
            "kwiyo porogaramu ugurura ",
            "kw'iyo porogaramu ugurura ",
            "kuri iyo app fungura ",
            "kuri iyo program ugurura ",
            "kuri iyi app fungura ",
            "muri iyo app fungura ",
            "on this app open ",
            "genda kuri ",
            "fungura app ya ",
            "fungura application ya ",
            "fungura ",
            "ugurura ",
            "fungua ",
            "open app ",
            "open ",
            "ouvre ",
            "go to ",
            "launch ",
            "start "
        )
        val low = rawText.trim().lowercase(Locale.ROOT)
        // Never treat messaging/reply instructions ("mubwire...", "tell him...", etc.) as an app name!
        val isReplyOrSentence = listOf(
            "mubwire", "umubwire", "musubize", "umwishure", "mwishure", "mvugire",
            "ngo ", "andikira", "tell him", "tell her", "dis-lui", "dis lui", "mwambie", "mjibu",
        ).any { low.contains(it) }
        if (isReplyOrSentence) return null
        for (prefix in prefixes) {
            if (low.startsWith(prefix)) {
                val remainder = rawText.trim().substring(prefix.length).trim()
                val cleaned = remainder
                    .removeSuffix(".")
                    .removeSuffix("!")
                    .removeSuffix("?")
                    .trim()
                if (cleaned.isNotBlank() && cleaned.split(Regex("""\s+""")).size <= 4) return cleaned
            }
        }
        return null
    }

    fun openAppByName(context: Context, appName: String): InstalledAppInfo? =
        launchMatchingApp(context, appName)

    private fun launchMatchingApp(context: Context, queryRaw: String): InstalledAppInfo? {
        val query = queryRaw.trim().lowercase(Locale.ROOT)
        if (query.isBlank()) return null

        val apps = listInstalledApps(context)
        val aliasKeys = mutableSetOf(query)
        for ((canonical, variants) in APP_ALIASES) {
            if (variants.any { query.contains(it) || it.contains(query) } || query.contains(canonical)) {
                aliasKeys.add(canonical)
                aliasKeys.addAll(variants)
            }
        }

        // Exact or alias match first
        val exact = apps.firstOrNull { app ->
            val lbl = app.label.lowercase(Locale.ROOT)
            val pkg = app.packageName.lowercase(Locale.ROOT)
            lbl == query || pkg == query || aliasKeys.any { key -> lbl == key || pkg == key }
        }
        val partial = exact ?: apps.firstOrNull { app ->
            val lbl = app.label.lowercase(Locale.ROOT)
            val pkg = app.packageName.lowercase(Locale.ROOT)
            lbl.contains(query) || query.contains(lbl) ||
                aliasKeys.any { key -> key.length >= 3 && (lbl.contains(key) || pkg.contains(key)) }
        } ?: return null

        val launchIntent = context.packageManager.getLaunchIntentForPackage(partial.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return null

        return if (safeStart(context, launchIntent)) {
            lastOpenedAppLabel = partial.label
            lastOpenedAppPackage = partial.packageName
            PhoneFavoritesStore.recordAppUsage(context, partial.label, partial.packageName)
            partial
        } else null
    }

    private fun copyToClipboard(context: Context, label: String, text: String) {
        runCatching {
            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cb?.setPrimaryClip(ClipData.newPlainText(label, text))
        }
    }

    private fun safeStart(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
