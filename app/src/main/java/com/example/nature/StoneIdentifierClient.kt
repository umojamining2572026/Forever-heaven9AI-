package com.example.nature

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.example.ai.RenderBackendClient
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class StoneCandidateAlternative(
    val name: String,
    val whySimilar: String,
    val howToDistinguish: String,
)

data class StoneIdentificationResult(
    val id: String = UUID.randomUUID().toString(),
    val primaryName: String,
    val scientificGroup: String,
    val chemicalFormula: String,
    val kirundiName: String,
    val confidencePercent: Int,
    val category: String,
    val summaryKirundi: String,
    val visibleTraits: List<String>,
    val alternatives: List<StoneCandidateAlternative>,
    val verificationTests: List<String>,
    val estimatedUseOrValue: String,
    val uncertaintyNote: String,
    val imageRetakeNeeded: Boolean,
    val modelUsed: String,
    val imagePath: String = "",
    val scannedAtMs: Long = System.currentTimeMillis(),
)

/**
 * High-accuracy multimodal AI rock / mineral / gemstone identifier.
 * Calls the dedicated Render `/api/mineral/identify` endpoint (Gemini reasoning model at low
 * temperature with strict structured JSON) and automatically falls back to `/api/chat` with
 * inline image vision if the live Render deployment does not yet expose `/api/mineral/identify`.
 */
class StoneIdentifierClient(
    private val backend: RenderBackendClient,
) {
    suspend fun identifyStone(
        context: Context,
        bitmap: Bitmap,
        userNotes: String = "",
        language: String = "rn",
        savedImagePath: String = "",
    ): Result<StoneIdentificationResult> = withContext(Dispatchers.IO) {
        runCatching {
            val prepared = scaleBitmapForVision(bitmap, maxEdge = 1024)
            val base64Jpeg = RenderBackendClient.bitmapToBase64Jpeg(prepared, quality = 86)

            // 1. Try dedicated high-precision backend endpoint first
            val payload = JSONObject().apply {
                put("imageBase64", base64Jpeg)
                put("imageMimeType", "image/jpeg")
                put("notes", userNotes.trim())
                put("language", language)
            }

            var rawResponse = ""
            var modelUsed = "gemini-reasoning"
            val dedicatedResult = runCatching {
                backend.postJson(
                    endpointPath = MINERAL_IDENTIFY_ENDPOINT,
                    payload = payload,
                    readTimeoutMs = 60_000,
                )
            }

            if (dedicatedResult.isSuccess) {
                rawResponse = dedicatedResult.getOrThrow()
                val obj = runCatching { JSONObject(rawResponse) }.getOrNull()
                modelUsed = obj?.optString("model").orEmpty().ifBlank { modelUsed }
                if (obj != null && obj.has("identification")) {
                    val idObj = obj.optJSONObject("identification")
                    if (idObj != null) {
                        return@runCatching parseIdentificationJson(
                            obj = idObj,
                            modelUsed = modelUsed,
                            imagePath = savedImagePath,
                        )
                    }
                }
            } else {
                // 2. Seamless fallback to existing /api/chat vision endpoint
                val chatPayload = JSONObject().apply {
                    put("prompt", buildExpertMineralPrompt(userNotes, language))
                    put("systemPrompt", MINERAL_SYSTEM_PROMPT)
                    put("imageBase64", base64Jpeg)
                    put("imageMimeType", "image/jpeg")
                    put("reasoningMode", true)
                    put("language", "Kirundi")
                }
                rawResponse = backend.postJson(
                    endpointPath = RenderBackendClient.CHAT_ENDPOINT,
                    payload = chatPayload,
                    readTimeoutMs = 65_000,
                )
                val wrapper = runCatching { JSONObject(rawResponse) }.getOrNull()
                modelUsed = wrapper?.optString("model").orEmpty().ifBlank { "gemini-vision" }
            }

            val text = RenderBackendClient.extractTextFromResponse(rawResponse)
            val jsonObj = extractJsonObjectFromText(text)
                ?: throw IllegalStateException(
                    "AI ntiyashoboye gusubiza neza kuri iri buye. Gerageza indi foto iri mu mucyo mwiza."
                )
            parseIdentificationJson(
                obj = jsonObj,
                modelUsed = modelUsed,
                imagePath = savedImagePath,
            )
        }
    }

    companion object {
        const val MINERAL_IDENTIFY_ENDPOINT = "/api/mineral/identify"
        private const val PREFS_HISTORY = "dolphin_stone_history_prefs"
        private const val KEY_HISTORY_JSON = "stone_history_json"
        private const val MAX_HISTORY = 25

        const val MINERAL_SYSTEM_PROMPT =
            "You are a rigorous field geologist, mineralogist, and gemologist specializing in East and Central African rocks, ores, and gemstones (including Burundi: cassiterite, coltan, quartz, gold, tourmaline, emerald/beryl, garnet, hematite, magnetite, basalt, granite, laterite, pyrite, calcite, malachite, talc, feldspar, mica, obsidian, amethyst, jasper, limestone). Never guess recklessly. Always distinguish look-alikes carefully, report honest confidence, and request a better photo or physical tests whenever visual evidence alone is insufficient."

        fun buildExpertMineralPrompt(userNotes: String, language: String = "rn"): String {
            val langName = when (language.lowercase()) {
                "en" -> "English"
                "fr" -> "French"
                "sw" -> "Swahili"
                else -> "Kirundi"
            }
            val notesBlock = if (userNotes.isNotBlank()) {
                "\nOwner field notes (color/weight/location/magnet/scratch): ${userNotes.trim()}"
            } else {
                ""
            }
            return """
Analyze the stone, rock, mineral, or gemstone in this photo with extreme scientific accuracy. Do NOT rush or guess blindly.$notesBlock

Inspect carefully:
1. Color & zoning (natural vs wet vs weathered surface)
2. Luster (metallic, vitreous/glassy, pearly, resinous, earthy/dull, silky)
3. Crystal habit, fracture, cleavage, layering, vesicles/bubbles
4. Transparency / translucency
5. Matrix rock & visual clues of density/grain size
6. Common look-alikes (e.g., Pyrite vs Gold, Quartz vs Diamond, Basalt vs Cassiterite/Coltan, Black glass vs Obsidian, Calcite vs Quartz, Malachite vs Chrysocolla)

Return ONLY ONE valid JSON object (no markdown fences, no commentary outside JSON):
{
  "primaryName": "Exact mineral/rock name in English",
  "scientificGroup": "e.g. Silicate / Oxide / Sulfide / Igneous / Metamorphic / Sedimentary",
  "chemicalFormula": "e.g. SiO2 or FeS2 or Unknown mix",
  "kirundiName": "Clear name in $langName",
  "confidencePercent": 0,
  "category": "Mineral | Gemstone | Metal Ore | Rock | Glass/Synthetic | Unclear",
  "summaryKirundi": "Clear 2-4 sentence explanation in $langName explaining why it matches this type and what is visible.",
  "visibleTraits": ["trait 1 in $langName", "trait 2", "trait 3"],
  "alternatives": [
    {
      "name": "Look-alike mineral/rock name",
      "whySimilar": "Short reason in $langName",
      "howToDistinguish": "Exact test/visual difference in $langName"
    }
  ],
  "verificationTests": [
    "Safe home test 1 in $langName (e.g., streak on unglazed porcelain, fingernail/steel scratch hardness, magnet check, weight feel — NO dangerous acids)"
  ],
  "estimatedUseOrValue": "Honest note on industrial/gem/building use and value range note in $langName (never promise gold/diamond value from a photo alone).",
  "uncertaintyNote": "Honest warning in $langName about what cannot be confirmed from a photo alone (and when lab XRF/gemologist testing is needed).",
  "imageRetakeNeeded": false
}
""".trimIndent()
        }

        fun extractJsonObjectFromText(raw: String): JSONObject? {
            val trimmed = raw.trim()
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            runCatching { return JSONObject(trimmed) }
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            if (start >= 0 && end > start) {
                return runCatching { JSONObject(trimmed.substring(start, end + 1)) }.getOrNull()
            }
            return null
        }

        fun parseIdentificationJson(
            obj: JSONObject,
            modelUsed: String,
            imagePath: String = "",
        ): StoneIdentificationResult {
            val traits = mutableListOf<String>()
            obj.optJSONArray("visibleTraits")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val t = arr.optString(i).trim()
                    if (t.isNotBlank()) traits.add(t)
                }
            }
            val alternatives = mutableListOf<StoneCandidateAlternative>()
            obj.optJSONArray("alternatives")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val name = item.optString("name").trim()
                    if (name.isBlank()) continue
                    alternatives.add(
                        StoneCandidateAlternative(
                            name = name,
                            whySimilar = item.optString("whySimilar").trim(),
                            howToDistinguish = item.optString("howToDistinguish").trim(),
                        )
                    )
                }
            }
            val tests = mutableListOf<String>()
            obj.optJSONArray("verificationTests")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val t = arr.optString(i).trim()
                    if (t.isNotBlank()) tests.add(t)
                }
            }
            val primary = obj.optString("primaryName").trim().ifBlank { "Ibuye ritaramenyekana neza" }
            return StoneIdentificationResult(
                primaryName = primary,
                scientificGroup = obj.optString("scientificGroup").trim().ifBlank { "Geology sample" },
                chemicalFormula = obj.optString("chemicalFormula").trim(),
                kirundiName = obj.optString("kirundiName").trim().ifBlank { primary },
                confidencePercent = obj.optInt("confidencePercent", 40).coerceIn(0, 100),
                category = obj.optString("category").trim().ifBlank { "Rock" },
                summaryKirundi = obj.optString("summaryKirundi").trim().ifBlank {
                    "AI yasuzumye ifoto ariko yagusaba indi foto iri mu mucyo mwiza kugira yemeze neza."
                },
                visibleTraits = traits,
                alternatives = alternatives,
                verificationTests = tests,
                estimatedUseOrValue = obj.optString("estimatedUseOrValue").trim(),
                uncertaintyNote = obj.optString("uncertaintyNote").trim().ifBlank {
                    "Ifoto yonyene ntishobora kwemeza 100% ibuye rifise agaciro kanini; kora ikizamini ca laboratwari (XRF / gemologist) nimba uriko urarigira ubucuruzi."
                },
                imageRetakeNeeded = obj.optBoolean("imageRetakeNeeded", false),
                modelUsed = modelUsed,
                imagePath = imagePath,
            )
        }

        fun scaleBitmapForVision(source: Bitmap, maxEdge: Int = 1024): Bitmap {
            val w = source.width
            val h = source.height
            if (w <= maxEdge && h <= maxEdge) return source
            val ratio = minOf(maxEdge.toFloat() / w, maxEdge.toFloat() / h)
            val nw = (w * ratio).toInt().coerceAtLeast(1)
            val nh = (h * ratio).toInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(source, nw, nh, true)
        }

        fun loadOrientedBitmap(context: Context, uri: Uri): Bitmap? = runCatching {
            val tempFile = File.createTempFile("stone_in_", ".jpg", context.cacheDir)
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                } ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) {
                    sample *= 2
                }
                val decoded = BitmapFactory.decodeFile(
                    tempFile.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                ) ?: return null
                val exif = runCatching { ExifInterface(tempFile.absolutePath) }.getOrNull()
                val orientation = exif?.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                ) ?: ExifInterface.ORIENTATION_NORMAL
                val deg = when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
                val rotated = if (deg != 0f) {
                    val m = Matrix().apply { postRotate(deg) }
                    Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
                } else {
                    decoded
                }
                scaleBitmapForVision(rotated, maxEdge = 1024)
            } finally {
                tempFile.delete()
            }
        }.getOrNull()

        fun saveScanThumbnail(context: Context, bitmap: Bitmap, scanId: String): String = runCatching {
            val dir = File(context.filesDir, "stone_scans").apply { mkdirs() }
            val out = File(dir, "$scanId.jpg")
            val scaled = scaleBitmapForVision(bitmap, maxEdge = 640)
            FileOutputStream(out).use { fos ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
            }
            out.absolutePath
        }.getOrDefault("")

        fun loadHistory(context: Context): List<StoneIdentificationResult> {
            val raw = context.applicationContext
                .getSharedPreferences(PREFS_HISTORY, Context.MODE_PRIVATE)
                .getString(KEY_HISTORY_JSON, "[]")
                .orEmpty()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val base = parseIdentificationJson(
                            obj = o,
                            modelUsed = o.optString("modelUsed"),
                            imagePath = o.optString("imagePath"),
                        )
                        add(
                            base.copy(
                                id = o.optString("id").ifBlank { base.id },
                                scannedAtMs = o.optLong("scannedAtMs", System.currentTimeMillis()),
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun saveToHistory(context: Context, result: StoneIdentificationResult) {
            val updated = (listOf(result) + loadHistory(context).filterNot { it.id == result.id })
                .take(MAX_HISTORY)
            persistHistory(context, updated)
        }

        fun deleteFromHistory(context: Context, id: String) {
            val current = loadHistory(context)
            current.firstOrNull { it.id == id }?.imagePath?.let { path ->
                if (path.isNotBlank()) runCatching { File(path).delete() }
            }
            persistHistory(context, current.filterNot { it.id == id })
        }

        private fun persistHistory(context: Context, list: List<StoneIdentificationResult>) {
            val arr = JSONArray()
            list.forEach { item ->
                val o = JSONObject().apply {
                    put("id", item.id)
                    put("primaryName", item.primaryName)
                    put("scientificGroup", item.scientificGroup)
                    put("chemicalFormula", item.chemicalFormula)
                    put("kirundiName", item.kirundiName)
                    put("confidencePercent", item.confidencePercent)
                    put("category", item.category)
                    put("summaryKirundi", item.summaryKirundi)
                    put("visibleTraits", JSONArray(item.visibleTraits))
                    put(
                        "alternatives",
                        JSONArray().apply {
                            item.alternatives.forEach { alt ->
                                put(
                                    JSONObject().apply {
                                        put("name", alt.name)
                                        put("whySimilar", alt.whySimilar)
                                        put("howToDistinguish", alt.howToDistinguish)
                                    }
                                )
                            }
                        }
                    )
                    put("verificationTests", JSONArray(item.verificationTests))
                    put("estimatedUseOrValue", item.estimatedUseOrValue)
                    put("uncertaintyNote", item.uncertaintyNote)
                    put("imageRetakeNeeded", item.imageRetakeNeeded)
                    put("modelUsed", item.modelUsed)
                    put("imagePath", item.imagePath)
                    put("scannedAtMs", item.scannedAtMs)
                }
                arr.put(o)
            }
            context.applicationContext
                .getSharedPreferences(PREFS_HISTORY, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_HISTORY_JSON, arr.toString())
                .apply()
        }
    }
}
