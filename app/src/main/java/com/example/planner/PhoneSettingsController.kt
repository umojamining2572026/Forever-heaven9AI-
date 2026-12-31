package com.example.planner

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import com.example.data.AppSettingsStore
import java.util.Locale

data class SettingsCommandResult(
    val handled: Boolean,
    val replyText: String,
    val actionUrl: String = "",
)

/**
 * Handles real, Play-policy-compliant Android device settings changes and exact Settings screen
 * launches, plus Dolphin's own in-app settings via natural-language Kirundi/French/English/Swahili commands.
 */
object PhoneSettingsController {

    private var lastTorchState: Boolean = false

    fun looksLikeSettingsCommand(rawText: String): Boolean {
        val low = rawText.trim().lowercase(Locale.ROOT)
        if (low.isBlank()) return false
        val directHardwareOrDolphin = listOf(
            "itara", "torche", "torch", "flashlight", "lampe", "tochi",
            "volume", "ijwi", "sauti", "mute", "ceceka", "silencieux", "silent", "vibrate", "vibra",
            "brightness", "umuco", "luminosit", "mwanga", "rumuri", "urumuri", "urukirira",
            "auto-reply", "autoreply", "auto reply",
            "vuga buhoro", "vuga vuba", "away note",
            "alarm", "alarme", "isaha", "timer", "minuteur", "iminota", "kange",
            "wifi", "wi-fi", "bluetooth", "hotspot", "airplane mode", "mode avion",
            // Phone problem keywords in Kirundi / Swahili / English
            "ububiko", "yuzuye", "storage full", "space", "igenda buhoro", "iratembera", "iragora",
            "slow", "lag", "freeze", "ishira vuba", "batiri", "umuriro", "ntamuyoboro", "rezo",
            "ntivuga", "ntisohoka", "ikibazo", "problem", "ntikora", "yafatanije", "yanze",
            "app permission", "app permissions", "autorisation des applications", "ruhusa ya programu", "uruhusha rw",
        )
        if (directHardwareOrDolphin.any { low.contains(it) }) return true

        val hasSettingsVerb = listOf(
            "settings", "igenamiterere", "parametre", "paramètre", "mipangilio",
            "hindura", "shira", "fungura", "fungua", "genda", "cana", "zima", "open", "change", "set ",
            "switch", "turn on", "turn off", "ouvrir", "activer", "desactiver", "désactiver", "badilisha",
        ).any { low.contains(it) }
        if (!hasSettingsVerb) return false

        val settingsTopics = listOf(
            "settings", "igenamiterere", "parametre", "paramètre", "mipangilio",
            "tethering", "partage", "airplane", "avion", "ndege", "location", "gps", "localisation",
            "mobile data", "donnees mobiles", "données mobiles", "internet",
            "battery", "batterie", "bateri", "betri", "display", "ecran", "écran", "skrini",
            "dark mode", "mode sombre", "sound", "audio", "storage", "stockage", "ububiko",
            "security", "securite", "sécurité", "fingerprint", "lock screen",
            "language", "ururimi", "langue", "lugha", "date", "time", "isaha",
            "notification", "accessibility", "permission", "permissions", "uruhusha", "autorisation", "ruhusa",
            "nfc", "developer", "sim ", "network", "réseau", "reseau",
        )
        return settingsTopics.any { low.contains(it) }
    }

    fun tryExecute(
        context: Context,
        rawText: String,
        settingsStore: AppSettingsStore? = null,
    ): SettingsCommandResult? {
        val text = rawText.trim()
        if (text.isBlank()) return null
        val low = text.lowercase(Locale.ROOT)

        // 1. Dolphin's own in-app settings (language, auto-reply, speech rate, away note)
        if (settingsStore != null) {
            handleDolphinInAppSettings(low, text, settingsStore)?.let { return it }
        }

        // 2. Flashlight / Torch (direct hardware toggle!)
        if (low.contains("itara") || low.contains("torch") || low.contains("flashlight") || low.contains("lampe") || low.contains("tochi")) {
            val turnOff = hasOffWord(low)
            val turnOn = hasOnWord(low)
            val targetState = when {
                turnOff -> false
                turnOn -> true
                else -> !lastTorchState
            }
            return toggleFlashlight(context, targetState)
        }

        // 3. Volume & Ringer Mode (direct AudioManager control!)
        if (low.contains("ceceka") || low.contains("mute") || low.contains("silencieux") || low.contains("silent") || low.contains("kimya")) {
            return setRingerMode(context, AudioManager.RINGER_MODE_SILENT)
        }
        if (low.contains("vibrate") || low.contains("vibra") || low.contains("kudigadiga")) {
            return setRingerMode(context, AudioManager.RINGER_MODE_VIBRATE)
        }
        if (low.contains("normal mode") || low.contains("unmute") || low.contains("subiza ijwi") || low.contains("fungura ijwi")) {
            return setRingerMode(context, AudioManager.RINGER_MODE_NORMAL)
        }
        if (low.contains("volume") || low.contains("ijwi") || low.contains("sauti") || Regex("""\bson\b""").containsMatchIn(low)) {
            if (!low.contains("vuga buhoro") && !low.contains("vuga vuba") && !low.contains("ubuvuduko")) {
                return adjustVolume(context, low)
            }
        }

        // 4. Screen Brightness (direct when WRITE_SETTINGS granted, else opens permission screen!)
        if (
            low.contains("brightness") || low.contains("umuco") || low.contains("muco") ||
            low.contains("luminosit") || low.contains("mwanga") || low.contains("urumuri") ||
            low.contains("rumuri") || low.contains("urukirira") || low.contains("ekran irerura")
        ) {
            return adjustBrightness(context, low)
        }

        // 4b. Alarms & Timers (direct AlarmClock intent — executes immediately!)
        handleAlarmOrTimer(context, low, text)?.let { return it }

        // 5. Kirundi / English / Swahili phone problem troubleshooter (instant local help + settings jump!)
        handlePhoneProblemKirundi(context, low)?.let { return it }

        // 6. Instant Android Settings Panels (API 29+) & exact Settings sub-screens
        return openSpecificSettingsScreen(context, low)
    }

    private fun handleAlarmOrTimer(context: Context, low: String, rawText: String): SettingsCommandResult? {
        val isTimer = low.contains("timer") || low.contains("minuteur") || low.contains("iminota") ||
            (low.contains("minute") && !low.contains("alarm") && !low.contains("alarme"))
        val isAlarm = low.contains("alarm") || low.contains("alarme") || low.contains("isaha yo") ||
            low.contains("nyvyure") || low.contains("vyure") || low.contains("nkangure") || low.contains("wake me")
        if (!isTimer && !isAlarm) return null

        if (isTimer) {
            val numMatch = Regex("""\b(\d{1,4})\b""").find(low)
            val minutes = numMatch?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 720) ?: 5
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60)
                putExtra(AlarmClock.EXTRA_MESSAGE, "Dolphin AI Timer")
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = safeStart(context, intent)
            return SettingsCommandResult(
                handled = true,
                replyText = if (ok) {
                    "Nashizeho **Timer y'iminota $minutes** — iratangura ubwo nyene!"
                } else {
                    "Sinashoboye gufungura app y'isaha kuri iyi telefone."
                },
            )
        }

        val timeMatch = Regex("""\b([01]?\d|2[0-3])\s*[:hH]\s*([0-5]\d)\b""").find(low)
        val hourOnlyMatch = if (timeMatch == null) Regex("""\b([01]?\d|2[0-3])\s*(?:h|am|pm)?\b""").find(low) else null
        val hour = timeMatch?.groupValues?.get(1)?.toIntOrNull()
            ?: hourOnlyMatch?.groupValues?.get(1)?.toIntOrNull()
            ?: return SettingsCommandResult(
                handled = true,
                replyText = "Mbwira isaha neza kugira nshireho alarme (urugero: \"Shiraho alarme 06:30\").",
            )
        val adjustedHour = when {
            low.contains("pm") && hour in 1..11 -> hour + 12
            low.contains("am") && hour == 12 -> 0
            else -> hour
        }
        val minute = timeMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0
        val label = rawText.replace(Regex("""(?i)\b(shiraho|shira|set|mets|alarm|alarme|isaha|yo|wake|me|up|at|a|à|kuri)\b"""), "")
            .replace(Regex("""\b\d{1,2}\s*[:hH]\s*\d{2}\b"""), "")
            .trim()
            .ifBlank { "Dolphin AI" }
            .take(40)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, adjustedHour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = safeStart(context, intent)
        val formatted = String.format(Locale.ROOT, "%02d:%02d", adjustedHour, minute)
        return SettingsCommandResult(
            handled = true,
            replyText = if (ok) {
                "Nashizeho **Alarme saa $formatted** ($label)!"
            } else {
                "Sinashoboye gushiraho alarme kuri iyi telefone."
            },
        )
    }

    private fun handlePhoneProblemKirundi(context: Context, low: String): SettingsCommandResult? {
        return when {
            low.contains("ububiko") || low.contains("yuzuye") || low.contains("storage") || low.contains("space") || low.contains("memory") -> {
                safeStart(context, Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
                SettingsCommandResult(
                    handled = true,
                    replyText = "Nafunguye Storage Settings. Futa cache y'ama apps manini, video zidakenewe muri Downloads, canke udufoto tubiri tubiri kugira ububiko bwikure!"
                )
            }
            low.contains("igenda buhoro") || low.contains("iratembera") || low.contains("iragora") ||
                low.contains("slow") || low.contains("lag") || low.contains("freeze") || low.contains("yafatanije") -> {
                safeStart(context, Intent(Settings.ACTION_APPLICATION_SETTINGS))
                SettingsCommandResult(
                    handled = true,
                    replyText = "Nafunguye Applications Settings. Funga ama apps atari gukoreshwa, usibe cache, kandi urasubize telefone hasi (Restart) rimwe mu munsi kugira yihute!"
                )
            }
            low.contains("ishira vuba") || low.contains("batiri") || low.contains("umuriro") || low.contains("battery") -> {
                safeStart(context, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                SettingsCommandResult(
                    handled = true,
                    replyText = "Nafunguye Battery Settings. Gabanya umuco wa skrini, uzime Bluetooth/GPS iyo utabikoresha, kandi ucane Battery Saver kugira umuriro urambe!"
                )
            }
            low.contains("ntamuyoboro") || low.contains("rezo") || low.contains("network ntikora") ||
                low.contains("internet ntikora") || low.contains("wifi ntikora") || low.contains("data ntikora") -> {
                val panel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                } else {
                    Intent(Settings.ACTION_WIRELESS_SETTINGS)
                }
                safeStart(context, panel)
                SettingsCommandResult(
                    handled = true,
                    replyText = "Nafunguye panele ya Internet / Wi-Fi. Cana Airplane mode iminota 10s uyizime hama usubire ufungure Mobile Data canke Wi-Fi kugira rezo irye!"
                )
            }
            low.contains("ntivuga") || low.contains("ntisohoka") || low.contains("ijwi ntisohoka") || low.contains("speaker") -> {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (am != null) {
                    val maxMedia = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, (maxMedia * 0.8f).toInt(), AudioManager.FLAG_SHOW_UI) }
                }
                safeStart(context, Intent(Settings.ACTION_SOUND_SETTINGS))
                SettingsCommandResult(
                    handled = true,
                    replyText = "Nongereye volume ya Media kuri 80% kandi nafunguye Sound Settings. Suzuma ko Bluetooth itari ifashwe n'akandi kuma."
                )
            }
            low.contains("app yanze") || low.contains("ntifunguka") || low.contains("crash") || low.contains("yafunzwe") -> {
                safeStart(context, Intent(Settings.ACTION_APPLICATION_SETTINGS))
                SettingsCommandResult(
                    handled = true,
                    replyText = "Nafunguye Applications Settings. Hitamwo iyo app → Force Stop → Clear Cache hama uyifungure bundi bushasha!"
                )
            }
            low.contains("virus") || low.contains("umutekano") -> {
                safeStart(context, Intent(Settings.ACTION_SECURITY_SETTINGS))
                SettingsCommandResult(
                    handled = true,
                    replyText = "Nafunguye Security Settings kugira usuzume Play Protect n'umutekano wa telefone yawe."
                )
            }
            else -> null
        }
    }

    private fun handleDolphinInAppSettings(
        low: String,
        rawText: String,
        store: AppSettingsStore,
    ): SettingsCommandResult? {
        // Language switching for Dolphin
        val isLanguageChange = (low.contains("ururimi") || low.contains("language") || low.contains("langue") || low.contains("lugha")) &&
            (low.contains("hindura") || low.contains("shira") || low.contains("change") || low.contains("set") || low.contains("switch") || low.contains("badilisha") || low.contains("koresha"))
        if (isLanguageChange) {
            val codeAndName = when {
                low.contains("kirundi") || low.contains("ikurundi") || low.contains("ikirundi") -> "rn" to "Ikirundi"
                low.contains("gifaransa") || low.contains("igifaransa") || low.contains("french") || low.contains("français") || low.contains("francais") -> "fr" to "Igifaransa"
                low.contains("conger") || low.contains("icongereza") || low.contains("english") || low.contains("anglais") -> "en" to "Icongereza"
                low.contains("giswahili") || low.contains("igiswahili") || low.contains("swahili") -> "sw" to "Igiswahili"
                else -> null
            }
            if (codeAndName != null) {
                store.update { it.copy(appLanguage = codeAndName.first) }
                return SettingsCommandResult(
                    handled = true,
                    replyText = "Nahinduye ururimi rwa Dolphin rushirwa mu ${codeAndName.second}."
                )
            }
        }

        // Auto-reply toggle
        if (low.contains("auto-reply") || low.contains("autoreply") || low.contains("auto reply")) {
            val off = hasOffWord(low)
            val on = hasOnWord(low)
            if (on || off) {
                val target = on && !off
                store.update { it.copy(autoReplyWhileAwayEnabled = target) }
                return SettingsCommandResult(
                    handled = true,
                    replyText = if (target) {
                        "Auto-Reply yacanywe! Dolphin irasubiza ubutumwa bwinjiye."
                    } else {
                        "Auto-Reply yazimijwe."
                    }
                )
            }
        }

        // Speech rate
        if (low.contains("vuga buhoro") || low.contains("speak slower")) {
            store.update { it.copy(ttsSpeechRate = (it.ttsSpeechRate - 0.15f).coerceAtLeast(0.6f)) }
            return SettingsCommandResult(true, "Nagabanyije umuvuduko w'ijwi rya Dolphin.")
        }
        if (low.contains("vuga vuba") || low.contains("speak faster")) {
            store.update { it.copy(ttsSpeechRate = (it.ttsSpeechRate + 0.15f).coerceAtMost(1.8f)) }
            return SettingsCommandResult(true, "Nongereye umuvuduko w'ijwi rya Dolphin.")
        }

        // Away note update
        if (low.startsWith("away note ") || low.startsWith("away note:")) {
            val note = rawText.substringAfter('e').trim().trimStart(':', ' ').trim()
            if (note.isNotBlank()) {
                store.update { it.copy(awayReplyNote = note.take(180)) }
                return SettingsCommandResult(true, "Ubutumwa bwo kumenyesha (Away Note) bwahinduwe: \"$note\"")
            }
        }

        return null
    }

    private fun toggleFlashlight(context: Context, turnOn: Boolean): SettingsCommandResult {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                runCatching {
                    val chars = cm.getCameraCharacteristics(id)
                    chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                        chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                }.getOrDefault(false)
            } ?: cm.cameraIdList.firstOrNull()
                ?: return SettingsCommandResult(true, "Nta tara (flash) ribonetse kuri iyi telefone.")

            cm.setTorchMode(cameraId, turnOn)
            lastTorchState = turnOn
            SettingsCommandResult(
                handled = true,
                replyText = if (turnOn) "Nacanye itara (flashlight) rya telefone." else "Nazimije itara (flashlight) rya telefone."
            )
        } catch (e: Exception) {
            SettingsCommandResult(
                handled = true,
                replyText = "Sinashoboye guhindura itara ubu (${e.localizedMessage ?: "Flash iri mu gikoresho kindi"})."
            )
        }
    }

    private fun setRingerMode(context: Context, mode: Int): SettingsCommandResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return SettingsCommandResult(true, "Sinashoboye kugera kuri AudioManager.")
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (mode == AudioManager.RINGER_MODE_SILENT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            nm?.isNotificationPolicyAccessGranted == false
        ) {
            safeStart(context, Intent(Settings.ACTION_SOUND_SETTINGS))
            return SettingsCommandResult(
                handled = true,
                replyText = "Kugira nshobore gushira Silent burundu, Android isaba uruhusha rwa Do Not Disturb. Nafunguye Sound Settings."
            )
        }
        return try {
            am.ringerMode = mode
            val msg = when (mode) {
                AudioManager.RINGER_MODE_SILENT -> "Nashize telefone muri Silent (ceceka)."
                AudioManager.RINGER_MODE_VIBRATE -> "Nashize telefone muri Vibrate."
                else -> "Nasubije telefone muri mode isanzwe (Normal)."
            }
            SettingsCommandResult(true, msg)
        } catch (_: Exception) {
            safeStart(context, Intent(Settings.ACTION_SOUND_SETTINGS))
            SettingsCommandResult(true, "Nafunguye Sound Settings kugira uhindure ijwi.")
        }
    }

    private fun adjustVolume(context: Context, low: String): SettingsCommandResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return SettingsCommandResult(true, "Sinashoboye kugera kuri AudioManager.")

        val stream = when {
            low.contains("alarm") || low.contains("isaha") -> AudioManager.STREAM_ALARM
            low.contains("ring") || low.contains("call") || low.contains("guhamagara") -> AudioManager.STREAM_RING
            else -> AudioManager.STREAM_MUSIC
        }
        val streamLabel = when (stream) {
            AudioManager.STREAM_ALARM -> "Alarm"
            AudioManager.STREAM_RING -> "Ring"
            else -> "Media"
        }

        val maxVol = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        val pctMatch = Regex("""\b(\d{1,3})\s*%?""").find(low)
        val newVol = when {
            low.contains("max") || low.contains("ryose") || low.contains("100") -> maxVol
            low.contains("zero") || low.contains("0%") -> 0
            pctMatch != null -> {
                val pct = pctMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 100) ?: 50
                ((pct / 100f) * maxVol).toInt().coerceIn(0, maxVol)
            }
            low.contains("ongereza") || low.contains("heza") || low.contains("up") || low.contains("increase") || low.contains("monte") || low.contains("ongeza") || low.contains("plus") ->
                (am.getStreamVolume(stream) + (maxVol / 5).coerceAtLeast(1)).coerceAtMost(maxVol)
            low.contains("gabanya") || low.contains("manura") || low.contains("down") || low.contains("lower") || low.contains("baisse") || low.contains("punguza") || low.contains("moins") ->
                (am.getStreamVolume(stream) - (maxVol / 5).coerceAtLeast(1)).coerceAtLeast(0)
            else -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    safeStart(context, Intent(Settings.Panel.ACTION_VOLUME))
                    return SettingsCommandResult(true, "Nafunguye panele yo guhindura ijwi (Volume).")
                }
                am.getStreamVolume(stream)
            }
        }

        return try {
            am.setStreamVolume(stream, newVol, AudioManager.FLAG_SHOW_UI)
            val pctShown = ((newVol * 100f) / maxVol).toInt()
            SettingsCommandResult(true, "Nahinduye volume ya $streamLabel ishika kuri $pctShown%.")
        } catch (_: Exception) {
            safeStart(context, Intent(Settings.ACTION_SOUND_SETTINGS))
            SettingsCommandResult(true, "Nafunguye Sound Settings kugira uhindure volume.")
        }
    }

    private fun adjustBrightness(context: Context, low: String): SettingsCommandResult {
        if (!Settings.System.canWrite(context)) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            )
            safeStart(context, permIntent)
            return SettingsCommandResult(
                handled = true,
                replyText = "Kugira mpindure umuco wa skrini ubwanje, emera uruhusha \"Modify system settings\" kuri uru rupapuro nafunguye hama usubire ugerageze."
            )
        }

        val current = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        }.getOrDefault(128)

        val pctMatch = Regex("""\b(\d{1,3})\s*%?""").find(low)
        val wantsUp = listOf(
            "ongereza", "wongeze", "ongera", "onjeza", "onongeze", "heza", "up", "increase", "ongeza",
            "plus", "brighter", "mwinshi", "high", "gira urumuri", "ekran irerura",
        ).any { low.contains(it) }
        val wantsDown = listOf(
            "gabanya", "manura", "down", "lower", "punguza", "moins", "dim", "darker", "muke", "low",
        ).any { low.contains(it) }
        val nextValue = when {
            low.contains("max") || low.contains("100") || low.contains("ryose") -> 255
            low.contains("min") || low.contains("gito") -> 25
            pctMatch != null -> {
                val pct = pctMatch.groupValues[1].toIntOrNull()?.coerceIn(5, 100) ?: 60
                ((pct / 100f) * 255f).toInt().coerceIn(12, 255)
            }
            wantsUp -> (current + 65).coerceAtMost(255)
            wantsDown -> (current - 65).coerceAtLeast(15)
            else -> (current + 55).coerceAtMost(255)
        }

        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            )
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                nextValue,
            )
            val pctShown = ((nextValue * 100f) / 255f).toInt()
            SettingsCommandResult(true, "Nahinduye umuco wa skrini ushika kuri $pctShown%.")
        } catch (_: Exception) {
            safeStart(context, Intent(Settings.ACTION_DISPLAY_SETTINGS))
            SettingsCommandResult(true, "Nafunguye Display Settings kugira uhindure umuco.")
        }
    }

    private fun openSpecificSettingsScreen(context: Context, low: String): SettingsCommandResult? {
        val (intent, reply) = when {
            low.contains("wifi") || low.contains("wi-fi") -> {
                val i = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_WIFI)
                } else {
                    Intent(Settings.ACTION_WIFI_SETTINGS)
                }
                i to "Nafunguye panele ya Wi-Fi kugira uyicane canke uyizime."
            }
            low.contains("mobile data") || low.contains("donnees mobiles") || low.contains("données mobiles") || low.contains("internet") -> {
                val i = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                } else {
                    Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
                }
                i to "Nafunguye panele ya Internet / Mobile Data."
            }
            low.contains("bluetooth") ->
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS) to "Nafunguye Settings za Bluetooth."
            low.contains("hotspot") || low.contains("tethering") || low.contains("partage") ->
                Intent(Settings.ACTION_WIRELESS_SETTINGS) to "Nafunguye Settings za Network / Hotspot."
            low.contains("airplane") || low.contains("avion") || low.contains("ndege") ->
                Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS) to "Nafunguye Settings za Airplane Mode."
            low.contains("location") || low.contains("gps") || low.contains("localisation") ->
                Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS) to "Nafunguye Settings za Location (GPS)."
            low.contains("battery") || low.contains("batterie") || low.contains("bateri") || low.contains("betri") ->
                Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS) to "Nafunguye Settings za Battery."
            low.contains("display") || low.contains("ecran") || low.contains("écran") || low.contains("skrini") || low.contains("dark mode") || low.contains("mode sombre") ->
                Intent(Settings.ACTION_DISPLAY_SETTINGS) to "Nafunguye Display Settings (umuco, dark mode, skrini)."
            low.contains("sound") || low.contains("audio") ->
                Intent(Settings.ACTION_SOUND_SETTINGS) to "Nafunguye Sound Settings."
            low.contains("storage") || low.contains("stockage") || low.contains("ububiko") ->
                Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS) to "Nafunguye Settings z'Ububiko (Storage)."
            low.contains("security") || low.contains("securite") || low.contains("sécurité") || low.contains("fingerprint") || low.contains("lock screen") ->
                Intent(Settings.ACTION_SECURITY_SETTINGS) to "Nafunguye Security Settings."
            low.contains("language") || low.contains("ururimi") || low.contains("langue") || low.contains("lugha") ->
                Intent(Settings.ACTION_LOCALE_SETTINGS) to "Nafunguye Settings z'Indimi za telefone."
            low.contains("date") || low.contains("time") || low.contains("isaha") ->
                Intent(Settings.ACTION_DATE_SETTINGS) to "Nafunguye Settings z'Itariki n'Isaha."
            low.contains("notification") ->
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) to "Nafunguye Settings za Notifications."
            low.contains("accessibility") ->
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS) to "Nafunguye Accessibility Settings."
            low.contains("permission") || low.contains("uruhusha") || low.contains("autorisation") || low.contains("ruhusa") ->
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")) to
                    "Nafunguye Application Permissions za Dolphin AI."
            low.contains("nfc") -> {
                val i = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_NFC)
                } else {
                    Intent(Settings.ACTION_NFC_SETTINGS)
                }
                i to "Nafunguye NFC Settings."
            }
            low.contains("developer") ->
                Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) to "Nafunguye Developer Options."
            low.contains("sim") || low.contains("network") || low.contains("réseau") || low.contains("reseau") ->
                Intent(Settings.ACTION_WIRELESS_SETTINGS) to "Nafunguye Settings za Network / SIM."
            low.contains("apps settings") || low.contains("application settings") ->
                Intent(Settings.ACTION_APPLICATION_SETTINGS) to "Nafunguye Settings za Applications."
            low.contains("settings") || low.contains("igenamiterere") || low.contains("parametre") || low.contains("paramètre") || low.contains("mipangilio") ->
                Intent(Settings.ACTION_SETTINGS) to "Nafunguye Settings za telefone yawe."
            else -> return null
        }

        val opened = safeStart(context, intent) || safeStart(context, Intent(Settings.ACTION_SETTINGS))
        return if (opened) SettingsCommandResult(true, reply) else null
    }

    fun openSettingByKey(context: Context, key: String): SettingsCommandResult {
        val norm = key.trim().lowercase(Locale.ROOT)
        return openSpecificSettingsScreen(context, norm)
            ?: run {
                val ok = safeStart(context, Intent(Settings.ACTION_SETTINGS))
                SettingsCommandResult(ok, if (ok) "Nafunguye Settings za telefone." else "Sinashoboye gufungura Settings.")
            }
    }

    fun setTorchDirect(context: Context, arg: String): SettingsCommandResult {
        val low = arg.trim().lowercase(Locale.ROOT)
        val target = when {
            low == "off" || low == "false" || hasOffWord(low) -> false
            low == "on" || low == "true" || hasOnWord(low) -> true
            else -> !lastTorchState
        }
        return toggleFlashlight(context, target)
    }

    fun setVolumeDirect(context: Context, arg: String): SettingsCommandResult {
        val low = arg.trim().lowercase(Locale.ROOT)
        return when {
            low == "mute" || low == "silent" -> setRingerMode(context, AudioManager.RINGER_MODE_SILENT)
            low == "vibrate" -> setRingerMode(context, AudioManager.RINGER_MODE_VIBRATE)
            low == "normal" || low == "unmute" -> setRingerMode(context, AudioManager.RINGER_MODE_NORMAL)
            else -> adjustVolume(context, low)
        }
    }

    fun setBrightnessDirect(context: Context, arg: String): SettingsCommandResult =
        adjustBrightness(context, arg.trim().lowercase(Locale.ROOT))

    fun setAlarmDirect(context: Context, arg: String): SettingsCommandResult {
        val parts = arg.split("|", limit = 2)
        val time = parts.firstOrNull().orEmpty().trim()
        val label = parts.getOrNull(1).orEmpty().trim()
        val synthetic = "set alarm $time $label".trim()
        return handleAlarmOrTimer(context, synthetic.lowercase(Locale.ROOT), synthetic)
            ?: SettingsCommandResult(false, "Sinashoboye gushiraho alarme: \"$arg\".")
    }

    fun setTimerDirect(context: Context, minutesRaw: String): SettingsCommandResult {
        val synthetic = "timer ${minutesRaw.trim()} minutes"
        return handleAlarmOrTimer(context, synthetic.lowercase(Locale.ROOT), synthetic)
            ?: SettingsCommandResult(false, "Sinashoboye gushiraho timer: \"$minutesRaw\".")
    }

    /**
     * True when the owner asked to change/toggle something inside a Settings panel
     * (like Wi-Fi, Bluetooth, Airplane mode, Hotspot, Mobile Data, Dark Mode) where
     * Android only lets Dolphin open the panel — so the AI screen brain should follow through
     * by reading the toggle on screen and tapping it!
     */
    fun wantsScreenToggleFollowThrough(rawPrompt: String): Boolean {
        val low = rawPrompt.trim().lowercase(Locale.ROOT)
        if (low.isBlank()) return false
        val hasToggleVerb = listOf(
            "zimya", "zima", "cana", "hagarika", "turn off", "turn on", "switch off", "switch on",
            "disable", "enable", "désactive", "desactive", "active", "éteins", "eteins", "allume",
            "zima", "washa", "uzimye", "ucane", "uhindure",
        ).any { low.contains(it) }
        val isRestrictedToggleTarget = listOf(
            "bluetooth", "wifi", "wi-fi", "airplane", "avion", "ndege", "hotspot",
            "mobile data", "internet", "data", "dark mode", "mode sombre", "location", "gps", "nfc",
            "battery saver", "mode avion", "rotation",
        ).any { low.contains(it) }
        return hasToggleVerb && isRestrictedToggleTarget
    }

    private fun hasOnWord(low: String): Boolean =
        listOf("cana", "fungura", "wakisha", "allume", "turn on", "enable", " on", "active", "activer").any { low.contains(it) } ||
            low.endsWith(" on")

    private fun hasOffWord(low: String): Boolean =
        listOf("zima", "hagarika", "zimya", "zima", "eteins", "éteins", "turn off", "disable", " off", "desactive", "désactive", "zima").any { low.contains(it) } ||
            low.endsWith(" off")

    private fun safeStart(context: Context, intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}
