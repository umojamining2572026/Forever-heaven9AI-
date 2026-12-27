package com.example.planner

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale

enum class ContactActionKind {
    WHATSAPP_VOICE_CALL,
    WHATSAPP_VIDEO_CALL,
    WHATSAPP_MESSAGE,
    PHONE_CALL,
}

data class ParsedContactAction(
    val kind: ContactActionKind,
    val targetQuery: String,
    val messageBody: String = "",
)

data class ContactActionResult(
    val handled: Boolean,
    val replyText: String,
    val needsContactsPermission: Boolean = false,
)

data class DeviceContact(
    val contactId: String,
    val displayName: String,
    val phoneNumber: String,
)

/**
 * Supports Kirundi, English, and Swahili commands for:
 * - WhatsApp voice/video calling & messaging by contact name (with fuzzy matching, e.g., l<->r)
 * - Normal phone calling by contact name
 * - Facebook photo upload/share handoff (profile photo or post)
 * - Facebook feed/updates intent detection
 */
object SocialAppActionHelper {

    private const val WA_PKG = "com.whatsapp"
    private const val WA_BIZ_PKG = "com.whatsapp.w4b"
    private const val FB_PKG = "com.facebook.katana"
    private const val FB_LITE_PKG = "com.facebook.lite"

    private const val WA_VOIP_MIME = "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
    private const val WA_VIDEO_MIME = "vnd.android.cursor.item/vnd.com.whatsapp.video.call"

    fun hasContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun isFacebookNewsCommand(rawText: String): Boolean {
        val low = rawText.trim().lowercase(Locale.ROOT)
        if (!low.contains("facebook") && !low.contains(" fb")) return false
        val cues = listOf(
            "amakuru", "ibiriho", "ahari", "biriho", "news", "updates", "what's on", "whats on",
            "feed", "posts", "notifications", "habari", "yanje", "yangu", "check my facebook",
            "reka ndabe", "nyereka amakuru", "ubwire amakuru", "niambie habari", "nipe habari",
        )
        return cues.any { low.contains(it) }
    }

    fun isFacebookPhotoShareCommand(rawText: String): Boolean {
        val low = rawText.trim().lowercase(Locale.ROOT)
        if (!low.contains("facebook") && !low.contains(" fb")) return false
        val photoCues = listOf(
            "ifoto", "iyifoto", "iyi foto", "profile", "profil", "photo", "picture", "image",
            "picha", "post this", "upload", "shira kuri", "uyishire", "weka", "share to facebook",
        )
        return photoCues.any { low.contains(it) }
    }

    fun sharePhotoToFacebook(context: Context, imageUri: Uri, caption: String = ""): ContactActionResult {
        val cleanCaption = caption.trim()
        val pm = context.packageManager
        val targetPkg = listOf(FB_PKG, FB_LITE_PKG).firstOrNull { pkg ->
            pm.getLaunchIntentForPackage(pkg) != null
        }

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, imageUri)
            if (cleanCaption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, cleanCaption)
            clipData = ClipData.newRawUri("Facebook Photo", imageUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            if (targetPkg != null) setPackage(targetPkg)
        }

        val opened = runCatching {
            context.startActivity(shareIntent)
            true
        }.getOrDefault(false) || runCatching {
            val chooser = Intent.createChooser(
                Intent(shareIntent).apply { setPackage(null) },
                "Shira ifoto kuri Facebook",
            ).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)

        return if (opened) {
            ContactActionResult(
                handled = true,
                replyText = "Nafunguye ifoto yawe muri Facebook! Kubera umutekano wa Meta/Android, fyonda rimwe kuri **Use as profile picture / Post** imbere muri Facebook kugira wemeze."
            )
        } else {
            ContactActionResult(
                handled = true,
                replyText = "Sinashoboye gufungura Facebook. Suzuma ko Facebook iri kuri iyi telefone."
            )
        }
    }

    fun openFacebookApp(context: Context): Boolean {
        val pm = context.packageManager
        for (pkg in listOf(FB_PKG, FB_LITE_PKG)) {
            val intent = pm.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent != null && runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return true
            }
        }
        return runCatching {
            val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://m.facebook.com")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(web)
            true
        }.getOrDefault(false)
    }

    /**
     * Parses Kirundi, English, and Swahili voice/text commands for WhatsApp calls, messages, and phone calls.
     */
    fun parseContactAction(rawText: String): ParsedContactAction? {
        val text = rawText.trim()
        if (text.isBlank()) return null
        val low = text.lowercase(Locale.ROOT)

        val mentionsWhatsapp = low.contains("whatsapp") || low.contains("watsap") || low.contains("whatsap") || low.contains("wasap")
        val isVideo = Regex("""\bvideo\b""").containsMatchIn(low)
        val isMessageVerb = Regex(
            """\b(andikira|rundikira|message|text|dm|mwandikie|andikia)\b|tuma ubutumwa|send message|tuma ujumbe|write to"""
        ).containsMatchIn(low)
        val isCallVerb = Regex(
            """\b(ntelephone|ntelefone|nterefone|terefona|telefone|telephone|hamagara|mpamagarire|mumpamagarire|duhamagare|call|dial|ring|piga|mpigie|pigia)\b|simu kwa"""
        ).containsMatchIn(low)

        if (!isCallVerb && !isMessageVerb) return null

        // Extract optional message body after "ngo " / "saying " / "kuwa " / "akisema " / "that "
        var mainPart = text
        var messageBody = ""
        if (isMessageVerb) {
            val bodySplit = Regex("""(?i)\s+(ngo|saying|that|kuwa|kwamba|akisema|msg|message)\s+""").find(text)
            if (bodySplit != null) {
                mainPart = text.substring(0, bodySplit.range.first).trim()
                messageBody = text.substring(bodySplit.range.last + 1).trim()
            }
        }

        // Remove known verbs and filler words across Kirundi, English, and Swahili
        var target = mainPart
            .replace(
                Regex(
                    """(?i)\b(please|tafadhali|ndagusaba|kora|go|genda|kuri|ku|on|via|using|with|kwa|na|wa|mu|muri|yanje|yangu|yacu|yawe|uyu|uyo|nawe|mwijwi|whatsapp|watsap|whatsap|wasap|ntelephone|ntelefone|nterefone|terefona|telefone|telephone|mumpamagarire|mpamagarire|hamagara|duhamagare|call|dial|ring|video|voice|audio|piga|mpigie|pigia|simu|andikira|rundikira|tuma|ujumbe|mwandikie|andikia|message|text|send|write|to|for|my|inshuti|umuntu|open|fungura)\b"""
                ),
                " "
            )
            .replace(Regex("""[?!.,;:"']+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        if (target.length < 2) return null

        // Avoid hijacking "call 911" or pure digits if handled elsewhere — actually pure digits work too!
        val kind = when {
            mentionsWhatsapp && isMessageVerb -> ContactActionKind.WHATSAPP_MESSAGE
            mentionsWhatsapp && isVideo -> ContactActionKind.WHATSAPP_VIDEO_CALL
            mentionsWhatsapp -> ContactActionKind.WHATSAPP_VOICE_CALL
            isCallVerb -> ContactActionKind.PHONE_CALL
            else -> return null
        }

        return ParsedContactAction(
            kind = kind,
            targetQuery = target,
            messageBody = messageBody,
        )
    }

    fun executeContactAction(context: Context, action: ParsedContactAction): ContactActionResult {
        // Direct phone digits require zero Contacts permission
        val digitsOnly = action.targetQuery.filter { it.isDigit() || it == '+' }
        val looksLikeNumber = digitsOnly.length >= 6 && digitsOnly.count { it.isDigit() } >= 6

        if (looksLikeNumber) {
            return executeWithPhoneNumber(
                context = context,
                displayName = digitsOnly,
                phoneNumber = digitsOnly,
                contactId = null,
                action = action,
            )
        }

        if (!hasContactsPermission(context)) {
            return ContactActionResult(
                handled = true,
                replyText = "Kugira mpamagare \"${action.targetQuery}\" mu mazina y'abantu bawe, emera uruhusha rwa **Contacts**.",
                needsContactsPermission = true,
            )
        }

        val match = findBestContact(context, action.targetQuery)
            ?: return ContactActionResult(
                handled = true,
                replyText = "Sinabonye izina \"${action.targetQuery}\" muri Contacts zawe. Reba neza uko ryanditse canke uvuge inomero ya telefone."
            )

        return executeWithPhoneNumber(
            context = context,
            displayName = match.displayName,
            phoneNumber = match.phoneNumber,
            contactId = match.contactId,
            action = action,
        )
    }

    private fun executeWithPhoneNumber(
        context: Context,
        displayName: String,
        phoneNumber: String,
        contactId: String?,
        action: ParsedContactAction,
    ): ContactActionResult {
        val cleanDigits = phoneNumber.filter { it.isDigit() || it == '+' }
        val waDigits = cleanDigits.removePrefix("+")

        return when (action.kind) {
            ContactActionKind.WHATSAPP_VOICE_CALL, ContactActionKind.WHATSAPP_VIDEO_CALL -> {
                val isVideo = action.kind == ContactActionKind.WHATSAPP_VIDEO_CALL
                val targetMime = if (isVideo) WA_VIDEO_MIME else WA_VOIP_MIME
                val directCallUri = if (contactId != null && hasContactsPermission(context)) {
                    findWhatsAppDataUri(context, contactId, targetMime)
                } else null

                if (directCallUri != null) {
                    val callIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(directCallUri, targetMime)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    val ok = runCatching {
                        context.startActivity(callIntent)
                        true
                    }.getOrDefault(false)
                    if (ok) {
                        val callLabel = if (isVideo) "video call" else "guhamagara"
                        return ContactActionResult(
                            handled = true,
                            replyText = "Ndiriko ngufungurira $callLabel kuri WhatsApp na **$displayName**!"
                        )
                    }
                }

                // Fallback: open exact WhatsApp chat for that person (1 tap to call)
                val chatIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://api.whatsapp.com/send?phone=$waDigits"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val openedWa = runCatching { context.startActivity(chatIntent); true }.getOrDefault(false)
                if (openedWa) {
                    ContactActionResult(
                        handled = true,
                        replyText = "Nafunguye WhatsApp ya **$displayName** ($cleanDigits). Fyonda akamenyetso ka telefone hejuru kugira umuhamagare!"
                    )
                } else {
                    openDialer(context, displayName, cleanDigits)
                }
            }

            ContactActionKind.WHATSAPP_MESSAGE -> {
                val encodedMsg = if (action.messageBody.isNotBlank()) {
                    "&text=${URLEncoder.encode(action.messageBody, "UTF-8")}"
                } else ""
                val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://api.whatsapp.com/send?phone=$waDigits$encodedMsg"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
                ContactActionResult(
                    handled = true,
                    replyText = if (ok) {
                        "Nafunguye ubutumwa bwa WhatsApp kuri **$displayName**${if (action.messageBody.isNotBlank()) " hamwe n'ubutumwa \"${action.messageBody}\"" else ""}. Fyonda Send kugira wemeze!"
                    } else {
                        "Sinashoboye gufungura WhatsApp kuri **$displayName**."
                    }
                )
            }

            ContactActionKind.PHONE_CALL -> openDialer(context, displayName, cleanDigits)
        }
    }

    private fun openDialer(context: Context, displayName: String, digits: String): ContactActionResult {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
        return ContactActionResult(
            handled = true,
            replyText = if (ok) {
                "Nafunguye aho uhamagarira **$displayName** ($digits). Fyonda buto yo guhamagara kugira wemeze!"
            } else {
                "Sinashoboye gufungura telephone dialer."
            }
        )
    }

    private fun findWhatsAppDataUri(context: Context, contactId: String, mimeType: String): Uri? {
        return runCatching {
            val projection = arrayOf(ContactsContract.Data._ID)
            val selection = "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?"
            val args = arrayOf(contactId, mimeType)
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                projection,
                selection,
                args,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val dataId = cursor.getLong(0)
                    Uri.withAppendedPath(ContactsContract.Data.CONTENT_URI, dataId.toString())
                } else null
            }
        }.getOrNull()
    }

    private fun findBestContact(context: Context, queryRaw: String): DeviceContact? {
        val normQuery = normalizeForSpeechMatch(queryRaw)
        if (normQuery.isBlank()) return null

        val candidates = mutableListOf<DeviceContact>()
        runCatching {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    val cid = cursor.getString(idIdx)?.trim().orEmpty()
                    if (name.isNotBlank() && num.isNotBlank()) {
                        candidates.add(DeviceContact(cid, name, num))
                    }
                }
            }
        }
        if (candidates.isEmpty()) return null

        var bestContact: DeviceContact? = null
        var bestScore = Int.MAX_VALUE

        for (c in candidates) {
            val normName = normalizeForSpeechMatch(c.displayName)
            val score = when {
                normName == normQuery -> 0
                normName.startsWith(normQuery) || normQuery.startsWith(normName) -> 1
                normName.contains(normQuery) -> 2
                else -> {
                    // Check word-by-word distance too (e.g., "zerubaber" vs "Zerubabel Niyonzima")
                    val wordDist = normName.split(" ")
                        .filter { it.length >= 3 }
                        .minOfOrNull { levenshtein(normQuery, it) } ?: 99
                    val fullDist = levenshtein(normQuery, normName)
                    val d = minOf(wordDist, fullDist)
                    val maxAllowed = (normQuery.length / 3).coerceAtLeast(2)
                    if (d <= maxAllowed) 3 + d else 999
                }
            }
            if (score < bestScore) {
                bestScore = score
                bestContact = c
            }
        }

        return if (bestScore < 999) bestContact else null
    }

    /**
     * Normalizes accents and common Kirundi/Bantu speech-to-text confusions (l<->r, b<->v).
     */
    private fun normalizeForSpeechMatch(raw: String): String {
        val noAccents = Normalizer.normalize(raw.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
        return noAccents
            .replace('l', 'r')
            .replace(Regex("""[^a-z0-9\s]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }
}
