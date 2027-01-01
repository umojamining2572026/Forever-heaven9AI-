package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.BuildConfig
import com.example.ai.GeneratedImageAspect
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class AppSettings(
    val customPhotoPath: String = "",
    val defaultAiModelId: String = AgentModelOption.HYDROGEN.modelId,
    val ttsSpeechRate: Float = 0.86f,
    val ttsPitch: Float = 1.04f,
    val voiceLanguageCode: String = "auto",
    val voiceGenderPref: String = "female",
    val voiceName: String = "",
    val videoSceneSeconds: Float = 4.2f,
    val videoFps: Int = 24,
    val audioBitrateKbps: Int = 96,
    val animationSpeedFactor: Float = 1.0f,
    val defaultImageAspect: String = GeneratedImageAspect.SQUARE.wireValue,
    val renderBackendUrl: String = BuildConfig.RENDER_BACKEND_URL.trim().trimEnd('/'),
    val renderApiToken: String = "",
    val proactiveOverlayEnabled: Boolean = true,
    val appLanguage: String = "rn",
    val autoReplyWhileAwayEnabled: Boolean = true,
    val allowedSocialApps: Set<String> = DEFAULT_SOCIAL_APPS,
    val awayReplyNote: String = "",
    val speakCommandReplies: Boolean = false,
    val autoModelRouting: Boolean = true,
    val streamingEnabled: Boolean = true,
    val offlineLocalFallbackEnabled: Boolean = true,
    val autoWifiNewsBriefingEnabled: Boolean = true,
) {
    companion object {
        val DEFAULT_SOCIAL_APPS: Set<String> = setOf(
            "whatsapp",
            "messenger",
            "facebook",
            "instagram",
            "sms",
            "telegram",
            "imo",
            "tiktok",
            "viber",
            "snapchat",
            "twitter",
            "signal",
            "linkedin",
            "email",
        )
    }
}

class AppSettingsStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("fh8_app_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun current(): AppSettings = _settings.value

    private fun load(): AppSettings {
        val rawPath = prefs.getString(KEY_CUSTOM_PHOTO_PATH, "").orEmpty()
        val validPath = if (rawPath.isNotBlank() && File(rawPath).exists()) rawPath else ""
        return AppSettings(
            customPhotoPath = validPath,
            defaultAiModelId = prefs.getString(KEY_DEFAULT_AI_MODEL, AgentModelOption.HYDROGEN.modelId)
                ?: AgentModelOption.HYDROGEN.modelId,
            ttsSpeechRate = if (prefs.getBoolean(KEY_TTS_CALM_DEFAULT_APPLIED, false)) {
                prefs.getFloat(KEY_TTS_RATE, 0.86f).coerceIn(0.4f, 2.0f)
            } else {
                prefs.edit()
                    .putFloat(KEY_TTS_RATE, 0.86f)
                    .putBoolean(KEY_TTS_CALM_DEFAULT_APPLIED, true)
                    .apply()
                0.86f
            },
            ttsPitch = prefs.getFloat(KEY_TTS_PITCH, 1.04f).coerceIn(0.6f, 1.5f),
            voiceLanguageCode = prefs.getString(KEY_VOICE_LANG_CODE, "auto")?.ifBlank { "auto" } ?: "auto",
            voiceGenderPref = prefs.getString(KEY_VOICE_GENDER_PREF, "female")?.ifBlank { "female" } ?: "female",
            voiceName = prefs.getString(KEY_VOICE_NAME, "").orEmpty(),
            videoSceneSeconds = prefs.getFloat(KEY_VIDEO_SCENE_SEC, 4.2f).coerceIn(2.0f, 8.0f),
            videoFps = prefs.getInt(KEY_VIDEO_FPS, 24).let { if (it in listOf(12, 15, 24)) it else 24 },
            audioBitrateKbps = prefs.getInt(KEY_AUDIO_BITRATE, 96).let { if (it in listOf(64, 96, 192)) it else 96 },
            animationSpeedFactor = prefs.getFloat(KEY_ANIM_SPEED, 1.0f).coerceIn(0.5f, 1.5f),
            defaultImageAspect = prefs.getString(KEY_IMAGE_ASPECT, GeneratedImageAspect.SQUARE.wireValue)
                ?: GeneratedImageAspect.SQUARE.wireValue,
            renderBackendUrl = prefs.getString(KEY_RENDER_BACKEND_URL, null)
                ?.trim()?.trimEnd('/')
                ?.takeIf { it.isNotBlank() }
                ?: BuildConfig.RENDER_BACKEND_URL.trim().trimEnd('/'),
            renderApiToken = prefs.getString(KEY_RENDER_API_TOKEN, "").orEmpty().trim(),
            proactiveOverlayEnabled = prefs.getBoolean(KEY_PROACTIVE_OVERLAY, true),
            appLanguage = prefs.getString(KEY_APP_LANGUAGE, "rn") ?: "rn",
            autoReplyWhileAwayEnabled = if (prefs.getBoolean(KEY_AUTO_REPLY_EXPLICIT, false)) {
                prefs.getBoolean(KEY_AUTO_REPLY_AWAY, true)
            } else {
                true
            },
            allowedSocialApps = prefs.getStringSet(KEY_ALLOWED_SOCIAL_APPS, null)
                ?.toSet()
                ?: AppSettings.DEFAULT_SOCIAL_APPS,
            awayReplyNote = prefs.getString(KEY_AWAY_REPLY_NOTE, "").orEmpty(),
            speakCommandReplies = prefs.getBoolean(KEY_SPEAK_COMMAND_REPLIES, false),
            autoModelRouting = prefs.getBoolean(KEY_AUTO_MODEL_ROUTING, true),
            streamingEnabled = prefs.getBoolean(KEY_STREAMING_ENABLED, true),
            offlineLocalFallbackEnabled = prefs.getBoolean(KEY_OFFLINE_FALLBACK_ENABLED, true),
            autoWifiNewsBriefingEnabled = prefs.getBoolean(KEY_AUTO_WIFI_NEWS, true),
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val raw = transform(_settings.value)
        val updated = raw.copy(
            ttsSpeechRate = raw.ttsSpeechRate.coerceIn(0.4f, 2.0f),
            ttsPitch = raw.ttsPitch.coerceIn(0.6f, 1.5f),
            voiceLanguageCode = raw.voiceLanguageCode.ifBlank { "auto" },
            voiceGenderPref = raw.voiceGenderPref.ifBlank { "female" },
            videoSceneSeconds = raw.videoSceneSeconds.coerceIn(2.0f, 8.0f),
            videoFps = raw.videoFps.let { if (it in listOf(12, 15, 24)) it else 24 },
            audioBitrateKbps = raw.audioBitrateKbps.let { if (it in listOf(64, 96, 192)) it else 96 },
            animationSpeedFactor = raw.animationSpeedFactor.coerceIn(0.5f, 1.5f),
        )
        prefs.edit()
            .putString(KEY_CUSTOM_PHOTO_PATH, updated.customPhotoPath)
            .putString(KEY_DEFAULT_AI_MODEL, updated.defaultAiModelId)
            .putFloat(KEY_TTS_RATE, updated.ttsSpeechRate)
            .putFloat(KEY_TTS_PITCH, updated.ttsPitch)
            .putString(KEY_VOICE_LANG_CODE, updated.voiceLanguageCode)
            .putString(KEY_VOICE_GENDER_PREF, updated.voiceGenderPref)
            .putString(KEY_VOICE_NAME, updated.voiceName)
            .putBoolean(KEY_TTS_CALM_DEFAULT_APPLIED, true)
            .putFloat(KEY_VIDEO_SCENE_SEC, updated.videoSceneSeconds)
            .putInt(KEY_VIDEO_FPS, updated.videoFps)
            .putInt(KEY_AUDIO_BITRATE, updated.audioBitrateKbps)
            .putFloat(KEY_ANIM_SPEED, updated.animationSpeedFactor)
            .putString(KEY_IMAGE_ASPECT, updated.defaultImageAspect)
            .putString(KEY_RENDER_BACKEND_URL, updated.renderBackendUrl.trim().trimEnd('/'))
            .putString(KEY_RENDER_API_TOKEN, updated.renderApiToken.trim())
            .putBoolean(KEY_PROACTIVE_OVERLAY, updated.proactiveOverlayEnabled)
            .putString(KEY_APP_LANGUAGE, updated.appLanguage)
            .putBoolean(KEY_AUTO_REPLY_AWAY, updated.autoReplyWhileAwayEnabled)
            .putBoolean(KEY_AUTO_REPLY_EXPLICIT, true)
            .putStringSet(KEY_ALLOWED_SOCIAL_APPS, updated.allowedSocialApps)
            .putString(KEY_AWAY_REPLY_NOTE, updated.awayReplyNote.take(180))
            .putBoolean(KEY_SPEAK_COMMAND_REPLIES, updated.speakCommandReplies)
            .putBoolean(KEY_AUTO_MODEL_ROUTING, updated.autoModelRouting)
            .putBoolean(KEY_STREAMING_ENABLED, updated.streamingEnabled)
            .putBoolean(KEY_OFFLINE_FALLBACK_ENABLED, updated.offlineLocalFallbackEnabled)
            .putBoolean(KEY_AUTO_WIFI_NEWS, updated.autoWifiNewsBriefingEnabled)
            .apply()
        _settings.value = updated
    }

    suspend fun setCustomPhotoFromUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            require(bounds.outWidth > 0 && bounds.outHeight > 0) {
                "Ntivyakunze gusoma iyi foto."
            }
            var sampleSize = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / sampleSize > 1024) sampleSize *= 2
            val bmp = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = sampleSize })
            } ?: throw IllegalStateException("Ntivyakunze gufungura iyi foto.")
            try {
                val dir = File(context.filesDir, "branding").apply { mkdirs() }
                // Use unique timestamped filename so Coil refreshes immediately without stale cache
                dir.listFiles()?.forEach { runCatching { it.delete() } }
                val outFile = File(dir, "app_cover_${System.currentTimeMillis()}.jpg")
                FileOutputStream(outFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                }
                update { it.copy(customPhotoPath = outFile.absolutePath) }
                outFile.absolutePath
            } finally {
                bmp.recycle()
            }
        }
    }

    fun resetCustomPhoto() {
        val existing = _settings.value.customPhotoPath
        if (existing.isNotBlank()) runCatching { File(existing).delete() }
        update { it.copy(customPhotoPath = "") }
    }

    fun resetAllDefaults() {
        resetCustomPhoto()
        val defaults = AppSettings()
        prefs.edit().clear().apply()
        _settings.value = defaults
    }

    companion object {
        private const val KEY_CUSTOM_PHOTO_PATH = "custom_photo_path"
        private const val KEY_DEFAULT_AI_MODEL = "default_ai_model"
        private const val KEY_TTS_RATE = "tts_rate"
        private const val KEY_TTS_PITCH = "tts_pitch"
        private const val KEY_VOICE_LANG_CODE = "voice_lang_code"
        private const val KEY_VOICE_GENDER_PREF = "voice_gender_pref"
        private const val KEY_VOICE_NAME = "voice_name"
        private const val KEY_TTS_CALM_DEFAULT_APPLIED = "tts_calm_default_applied_v1"
        private const val KEY_VIDEO_SCENE_SEC = "video_scene_sec"
        private const val KEY_VIDEO_FPS = "video_fps"
        private const val KEY_AUDIO_BITRATE = "audio_bitrate"
        private const val KEY_ANIM_SPEED = "anim_speed"
        private const val KEY_IMAGE_ASPECT = "image_aspect"
        private const val KEY_RENDER_BACKEND_URL = "render_backend_url"
        private const val KEY_RENDER_API_TOKEN = "render_api_token"
        private const val KEY_PROACTIVE_OVERLAY = "proactive_overlay_enabled"
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val KEY_AUTO_REPLY_AWAY = "auto_reply_while_away"
        private const val KEY_AUTO_REPLY_EXPLICIT = "auto_reply_explicitly_set"
        private const val KEY_ALLOWED_SOCIAL_APPS = "allowed_social_apps"
        private const val KEY_AWAY_REPLY_NOTE = "away_reply_note"
        private const val KEY_SPEAK_COMMAND_REPLIES = "speak_command_replies"
        private const val KEY_AUTO_MODEL_ROUTING = "auto_model_routing"
        private const val KEY_STREAMING_ENABLED = "streaming_enabled"
        private const val KEY_OFFLINE_FALLBACK_ENABLED = "offline_fallback_enabled"
        private const val KEY_AUTO_WIFI_NEWS = "auto_wifi_news_briefing_enabled"
    }
}
