package com.example.studio

import android.net.Uri

enum class RogFilmLanguage(val wireValue: String, val label: String) {
    KIRUNDI("Kirundi", "Kirundi (Nyambere)"),
    FRENCH("French", "Igifaransa"),
    ENGLISH("English", "Icongereza"),
    SWAHILI("Swahili", "Igiswahili"),
    SPANISH("Spanish", "Icespanyole"),
    ARABIC("Arabic", "Icarabu"),
}

enum class VoiceGender(val wireValue: String, val label: String, val basePitch: Float) {
    FEMALE("female", "Umugore", 1.12f),
    MALE("male", "Umugabo", 0.84f),
    YOUNG_FEMALE("young_female", "Umwigeme", 1.24f),
    YOUNG_MALE("young_male", "Umusore", 0.94f),
}

enum class VoiceEmotion(
    val wireValue: String,
    val label: String,
    val pitchDelta: Float,
    val rateFactor: Float,
) {
    CALM("calm", "Bisanzwe", 0.0f, 0.96f),
    JOY("joy", "Akanyamuneza", 0.10f, 1.08f),
    SADNESS("sadness", "Agahinda", -0.10f, 0.82f),
    ANGER("anger", "Uburake", 0.06f, 1.14f),
    FEAR("fear", "Ubwoba", 0.14f, 1.10f),
    LOVE("love", "Urukundo", -0.04f, 0.88f);

    companion object {
        fun fromWire(raw: String?): VoiceEmotion =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: CALM
    }
}

data class CastCharacter(
    val id: String,
    val name: String,
    val isLead: Boolean = false,
    val photoUri: Uri? = null,
    val voiceGender: VoiceGender = VoiceGender.FEMALE,
    val emotion: VoiceEmotion = VoiceEmotion.CALM,
    val pitchOffset: Float = 0.0f,
    val traitNotes: String = "",
) {
    fun effectivePitch(): Float =
        (voiceGender.basePitch + emotion.pitchDelta + pitchOffset).coerceIn(0.65f, 1.45f)

    fun effectiveRate(baseRate: Float = 1.0f): Float =
        (baseRate * emotion.rateFactor).coerceIn(0.70f, 1.35f)
}

enum class RogPublishPlatform(
    val label: String,
    val recommendedAspect: VideoAspectPreset,
    val packageHint: String,
) {
    YOUTUBE("YouTube", VideoAspectPreset.CINEMA_16_9, "com.google.android.youtube"),
    TIKTOK("TikTok", VideoAspectPreset.REELS_9_16, "com.zhiliaoapp.musically"),
    FACEBOOK("Facebook", VideoAspectPreset.REELS_9_16, "com.facebook.katana"),
    INSTAGRAM("Instagram", VideoAspectPreset.SQUARE_1_1, "com.instagram.android"),
}

data class RogFilmConfig(
    val title: String = "",
    val directorName: String = "Delphine",
    val language: RogFilmLanguage = RogFilmLanguage.KIRUNDI,
    val characters: List<CastCharacter> = emptyList(),
    val showRogWatermark: Boolean = true,
    val showSubtitles: Boolean = true,
    val prefer1080p: Boolean = false,
    val consentConfirmed: Boolean = true,
)
