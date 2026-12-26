package com.kruaai.app.ai

import android.content.Context
import android.util.Base64
import com.kruaai.app.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

data class PantryIdea(
    val title: String,
    val subtitle: String,
    val cookMinutes: Int,
    val missingItems: String
)

data class PantrySuggestionResult(
    val detectedSummary: String,
    val ideas: List<PantryIdea>,
    val isOfflineFallback: Boolean = false
)

sealed class AiRecipeResult {
    data class Success(val recipe: Recipe, val note: String = "") : AiRecipeResult()
    data class Error(val message: String, val missingApiKey: Boolean = false) : AiRecipeResult()
}

/**
 * Gemini 2.5 Flash AI Chef Engine (Free tier via Google AI Studio API key).
 * Generates structured JSON recipes ready to scale, save to SQLite, and send to Shopping List,
 * plus multimodal Fridge/Pantry photo analysis ("มีของแค่นี้ทำอะไรกินดี?").
 */
object GeminiChefEngine {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    // Ordered fallback chain so KruaAI stays working across new Google AI Studio keys & future updates
    private val MODEL_CANDIDATES = listOf(
        "gemini-3.5-flash-lite",
        "gemini-flash-lite-latest",
        "gemini-flash-latest",
        "gemini-3.1-flash-lite"
    )

    private const val RECIPE_JSON_SCHEMA_HINT = """
ตอบเป็น JSON Object เท่านั้น (ห้ามใส่ markdown ``` หรือข้อความอื่นนอก JSON) ตามโครงสร้างนี้:
{
  "title": "ชื่อเมนูภาษาไทยที่น่ากิน",
  "englishDishName": "Standard English or Romanized dish name for photo lookup (e.g. Khao Soi, Pad Kra Pao, Ramen)",
  "subtitle": "คำบรรยายสั้นๆ 1 บรรทัด",
  "cuisine": "THAI | JAPANESE | KOREAN | WESTERN | CHINESE_FUSION",
  "category": "STIR_FRY | SOUP_BOIL | CURRY | SALAD_ISAN | NOODLE_RICE | GRILL_FRY | BREAKFAST_LIGHT",
  "baseServings": 2,
  "prepMinutes": 10,
  "cookMinutes": 15,
  "spiceLevel": 1,
  "caloriesPerServing": 480,
  "photoKey": "dish_thai_stirfry | dish_thai_soup | dish_thai_curry | dish_thai_salad | dish_thai_noodle | dish_japanese | dish_korean | dish_western",
  "chefTips": "เคล็ดลับความอร่อยจากเชฟ 1-2 ประโยค",
  "ingredients": [
    {
      "name": "ชื่อวัตถุดิบภาษาไทยมาตรฐานตลาดไทย",
      "amount": 250,
      "unit": "กรัม | ช้อนโต๊ะ | ช้อนชา | ฟอง | ลูก | กำ | ต้น | กลีบ | เม็ด | มล. | ซอง | ก้อน",
      "section": "MAIN | VEG | SEASONING",
      "marketZone": "MEAT_SEAFOOD | VEG_HERB | EGG_DAIRY | SAUCE_SPICE | DRY_NOODLE",
      "scaleMode": "LINEAR | SEASONING | FIXED_MIN"
    }
  ],
  "steps": [
    {
      "order": 1,
      "instruction": "ขั้นตอนการทำอาหารละเอียด เข้าใจง่าย",
      "timerSeconds": 180,
      "tip": "ทริคสั้นๆ ถ้ามี"
    }
  ]
}
"""

    suspend fun generateRecipe(
        context: Context,
        apiKey: String,
        prompt: String,
        people: Int,
        meals: Int,
        budgetThb: Int?,
        dietaryNote: String
    ): AiRecipeResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiRecipeResult.Error(
                "ยังไม่ได้ตั้งค่า Gemini API Key (รับฟรีที่ Google AI Studio ในหน้าตั้งค่าครับ)",
                missingApiKey = true
            )
        }
        val totalServings = (people * meals).coerceIn(1, 30)
        val budgetClause = if (budgetThb != null && budgetThb > 0) "งบประมาณรวมไม่เกินประมาณ $budgetThb บาท" else "งบประมาณเหมาะสมตามราคาตลาดไทย"
        val dietClause = if (dietaryNote.isNotBlank()) "เงื่อนไขพิเศษ: $dietaryNote" else ""

        val fullPrompt = """
คุณคือ "เชฟครัวเอไอ" เชฟมืออาชีพอารมณ์ดีที่เชี่ยวชาญอาหารไทยและอาหารนานาชาติ สูตรต้องทำได้จริง อร่อย กลมกล่อม และใช้หน่วยตวงแบบครัวไทยที่หาซื้อได้ตามตลาดสด/ซูเปอร์มาร์เก็ตไทย
คำขอจากผู้ใช้: "$prompt"
ปรับสัดส่วนวัตถุดิบให้พอดีสำหรับ $totalServings ที่ ($people คน × $meals มื้อ) โดยตั้งค่า baseServings = $totalServings
$budgetClause
$dietClause
ใช้ scaleMode = "SEASONING" สำหรับเครื่องปรุงรส/พริก/พริกแกง, "FIXED_MIN" สำหรับน้ำมันเคลือบกระทะ/ผักโรยหน้า และ "LINEAR" สำหรับเนื้อสัตว์ ผัก ข้าว เส้น
ใส่ timerSeconds เป็นวินาทีสำหรับขั้นตอนที่ต้องต้ม/เคี่ยว/ทอด/หมัก (ถ้าไม่ต้องจับเวลาให้ใส่ 0)
$RECIPE_JSON_SCHEMA_HINT
        """.trimIndent()

        try {
            val rawJson = callGeminiJson(apiKey, fullPrompt, null)
            val parsed = parseRecipeJsonWithEnglishHint(rawJson, defaultServings = totalServings)
            val downloadedPhoto = fetchMatchingDishPhoto(context, parsed.first.id, parsed.first.title, parsed.second)
            val finalRecipe = if (downloadedPhoto != null) parsed.first.copy(customPhotoPath = downloadedPhoto) else parsed.first
            AiRecipeResult.Success(finalRecipe, "สร้างสูตรโดย Gemini 3.5 Flash-Lite สำหรับ $totalServings ที่เรียบร้อยแล้ว!")
        } catch (e: Exception) {
            AiRecipeResult.Error("เรียก Gemini AI ไม่สำเร็จ: ${e.message ?: "โปรดตรวจสอบเน็ตหรือ API Key"}")
        }
    }

    suspend fun adaptRecipe(
        context: Context,
        apiKey: String,
        baseRecipe: Recipe,
        tweakRequest: String
    ): AiRecipeResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiRecipeResult.Error(
                "กรุณาใส่ Gemini API Key ฟรีในหน้าตั้งค่าก่อนใช้ AI ปรับสูตรครับ",
                missingApiKey = true
            )
        }
        val ingSummary = baseRecipe.ingredients.joinToString("\n") { "- ${it.name}: ${it.amount} ${it.unit}" }
        val fullPrompt = """
คุณคือ "เชฟครัวเอไอ" ช่วยปรับสูตรอาหารต่อไปนี้ตามคำขอของผู้ใช้ให้อร่อยและลงตัวที่สุด:
สูตรเดิม: ${baseRecipe.title} (สำหรับ ${baseRecipe.baseServings} ที่)
วัตถุดิบเดิม:
$ingSummary
คำขอปรับสูตร: "$tweakRequest"

ตั้งชื่อ title ใหม่ให้สื่อถึงเวอร์ชันที่ปรับแล้ว (เช่น "${baseRecipe.title} (สูตรปรับพิเศษ)")
$RECIPE_JSON_SCHEMA_HINT
        """.trimIndent()

        try {
            val rawJson = callGeminiJson(apiKey, fullPrompt, null)
            val parsed = parseRecipeJsonWithEnglishHint(rawJson, defaultServings = baseRecipe.baseServings)
            val finalRecipe = parsed.first.copy(
                photoKey = baseRecipe.photoKey,
                customPhotoPath = baseRecipe.customPhotoPath
            )
            AiRecipeResult.Success(finalRecipe, "AI ปรับสูตรเรียบร้อย! กดบันทึกเพื่อเก็บเป็นสูตรใหม่ได้เลย")
        } catch (e: Exception) {
            AiRecipeResult.Error("ปรับสูตรไม่สำเร็จ: ${e.message ?: "โปรดลองใหม่อีกครั้ง"}")
        }
    }

    suspend fun suggestFromPantry(
        apiKey: String,
        ingredientsText: String,
        photoPath: String?,
        localRecipes: List<Recipe>
    ): PantrySuggestionResult = withContext(Dispatchers.IO) {
        // Offline smart matching if no API key yet
        if (apiKey.isBlank()) {
            val tokens = ingredientsText.split(",", " ", "\n", "และ").map { it.trim() }.filter { it.length >= 2 }
            val matched = if (tokens.isEmpty()) {
                localRecipes.take(4)
            } else {
                localRecipes
                    .map { r -> r to tokens.count { tok -> r.title.contains(tok, true) || r.ingredients.any { it.name.contains(tok, true) } } }
                    .filter { it.second > 0 }
                    .sortedByDescending { it.second }
                    .map { it.first }
                    .take(4)
            }
            return@withContext PantrySuggestionResult(
                detectedSummary = if (tokens.isEmpty()) "โหมดออฟไลน์: แนะนำเมนูยอดนิยมติดเครื่อง (ใส่ Gemini API Key ฟรีในหน้าตั้งค่าเพื่อวิเคราะห์รูปตู้เย็นและคิดสูตรใหม่ได้ไม่จำกัด)"
                else "โหมดออฟไลน์: พบเมนูในคลังที่ตรงกับ \"${tokens.joinToString(", ")}\" จำนวน ${matched.size} เมนู",
                ideas = matched.map { r ->
                    PantryIdea(
                        title = r.title,
                        subtitle = r.subtitle,
                        cookMinutes = r.totalMinutes,
                        missingItems = "เปิดดูในคลังสูตรได้เลย"
                    )
                },
                isOfflineFallback = true
            )
        }

        val prompt = """
คุณคือ "เชฟครัวเอไอ" ดูวัตถุดิบที่ผู้ใช้มี (จากข้อความและ/หรือรูปภาพที่แนบมา) แล้วช่วยแนะนำ 3 เมนูอาหารอร่อยๆ (เน้นอาหารไทยหรือเอเชียที่ทำง่ายที่บ้าน)
วัตถุดิบที่ผู้ใช้พิมพ์เพิ่ม: "${ingredientsText.ifBlank { "(ดูจากรูปภาพที่แนบมา)" }}"
ตอบเป็น JSON Object เท่านั้น:
{
  "detectedSummary": "สรุปวัตถุดิบที่เห็น/ที่มีสั้นๆ 1-2 ประโยคภาษาไทย",
  "ideas": [
    {
      "title": "ชื่อเมนูที่ทำได้ทันที",
      "subtitle": "จุดเด่นความอร่อยสั้นๆ",
      "cookMinutes": 15,
      "missingItems": "ของที่อาจต้องซื้อเพิ่มเล็กน้อย หรือ 'ไม่ต้องซื้อเพิ่ม!'"
    }
  ]
}
        """.trimIndent()

        return@withContext try {
            val raw = callGeminiJson(apiKey, prompt, photoPath)
            val obj = JSONObject(stripCodeFence(raw))
            val summary = obj.optString("detectedSummary", "วิเคราะห์วัตถุดิบเรียบร้อย")
            val arr = obj.optJSONArray("ideas") ?: JSONArray()
            val ideas = List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                PantryIdea(
                    title = o.optString("title", "เมนูแนะนำ"),
                    subtitle = o.optString("subtitle", ""),
                    cookMinutes = o.optInt("cookMinutes", 15),
                    missingItems = o.optString("missingItems", "")
                )
            }
            PantrySuggestionResult(summary, ideas, isOfflineFallback = false)
        } catch (e: Exception) {
            PantrySuggestionResult(
                detectedSummary = "วิเคราะห์ไม่สำเร็จ: ${e.message ?: "โปรดตรวจสอบอินเทอร์เน็ตหรือ API Key"}",
                ideas = emptyList(),
                isOfflineFallback = false
            )
        }
    }

    private fun callGeminiJson(apiKey: String, prompt: String, photoPath: String?): String {
        val parts = JSONArray()
        parts.put(JSONObject().put("text", prompt))
        if (!photoPath.isNullOrBlank()) {
            val file = File(photoPath)
            if (file.exists() && file.length() > 0) {
                val b64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
                parts.put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject().put("mimeType", "image/jpeg").put("data", b64)
                    )
                )
            }
        }

        val payload = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.7)
                    put("responseMimeType", "application/json")
                }
            )
        }
        val payloadStr = payload.toString()

        var lastError: String = "ไม่สามารถเชื่อมต่อ Gemini AI ได้"
        for (model in MODEL_CANDIDATES) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
            val req = Request.Builder()
                .url(url)
                .post(payloadStr.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = runCatching {
                        JSONObject(bodyStr).optJSONObject("error")?.optString("message")
                    }.getOrNull() ?: "HTTP ${resp.code}"
                    lastError = errMsg
                    // Fallback to next model on 404 (deprecated/unavailable model) or 429/503 transient capacity
                    if (resp.code == 404 || resp.code == 429 || resp.code == 503) {
                        return@use
                    }
                    throw IllegalStateException(errMsg)
                }
                val root = JSONObject(bodyStr)
                val respParts = root.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                var answerText = ""
                if (respParts != null) {
                    for (i in 0 until respParts.length()) {
                        val p = respParts.optJSONObject(i) ?: continue
                        if (p.optBoolean("thought", false)) continue
                        val t = p.optString("text", "")
                        if (t.isNotBlank()) answerText = t
                    }
                }
                if (answerText.isNotBlank()) return answerText
                lastError = "Gemini ไม่ได้ส่งข้อความกลับมา"
            }
        }
        throw IllegalStateException(lastError)
    }

    suspend fun testConnection(apiKey: String): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext Result.failure(IllegalArgumentException("กรุณาใส่ API Key ก่อนทดสอบ"))
        runCatching {
            val raw = callGeminiJson(apiKey.trim(), "ตอบเป็น JSON เท่านั้น: {\"status\":\"ok\",\"message\":\"เชฟ AI พร้อมทำอาหารแล้วครับ!\"}", null)
            val obj = JSONObject(stripCodeFence(raw))
            obj.optString("message", "เชื่อมต่อ Gemini AI สำเร็จ!")
        }
    }

    internal fun parseRecipeJson(rawText: String, defaultServings: Int = 2): Recipe =
        parseRecipeJsonWithEnglishHint(rawText, defaultServings).first

    private fun parseRecipeJsonWithEnglishHint(rawText: String, defaultServings: Int = 2): Pair<Recipe, String> {
        val obj = JSONObject(stripCodeFence(rawText))
        val englishHint = obj.optString("englishDishName", "").trim()
        val id = "ai_${UUID.randomUUID().toString().take(10)}"
        val cuisine = runCatching { CuisineType.valueOf(obj.optString("cuisine", "THAI").uppercase()) }
            .getOrDefault(CuisineType.THAI)
        val category = runCatching { DishCategory.valueOf(obj.optString("category", "STIR_FRY").uppercase()) }
            .getOrDefault(DishCategory.STIR_FRY)
        val defaultPhoto = when (cuisine) {
            CuisineType.JAPANESE -> "dish_japanese"
            CuisineType.KOREAN -> "dish_korean"
            CuisineType.WESTERN -> "dish_western"
            else -> when (category) {
                DishCategory.SOUP_BOIL -> "dish_thai_soup"
                DishCategory.CURRY -> "dish_thai_curry"
                DishCategory.SALAD_ISAN -> "dish_thai_salad"
                DishCategory.NOODLE_RICE -> "dish_thai_noodle"
                else -> "dish_thai_stirfry"
            }
        }
        val validPhotos = setOf(
            "dish_thai_stirfry", "dish_thai_soup", "dish_thai_curry",
            "dish_thai_salad", "dish_thai_noodle", "dish_japanese", "dish_korean", "dish_western"
        )
        val photoKey = obj.optString("photoKey", defaultPhoto).let { if (it in validPhotos) it else defaultPhoto }

        val ingArr = obj.optJSONArray("ingredients") ?: JSONArray()
        val ingredients = List(ingArr.length()) { idx ->
            val o = ingArr.getJSONObject(idx)
            RecipeIngredient(
                id = "${id}_i${idx + 1}",
                recipeId = id,
                name = o.optString("name", "วัตถุดิบ").trim(),
                amount = o.optDouble("amount", 1.0).coerceAtLeast(0.1),
                unit = o.optString("unit", "กรัม").trim(),
                section = runCatching { IngredientSection.valueOf(o.optString("section", "MAIN").uppercase()) }
                    .getOrDefault(IngredientSection.MAIN),
                marketZone = runCatching { MarketZone.valueOf(o.optString("marketZone", "MEAT_SEAFOOD").uppercase()) }
                    .getOrDefault(MarketZone.MEAT_SEAFOOD),
                scaleMode = runCatching { ScaleMode.valueOf(o.optString("scaleMode", "LINEAR").uppercase()) }
                    .getOrDefault(ScaleMode.LINEAR)
            )
        }

        val stepArr = obj.optJSONArray("steps") ?: JSONArray()
        val steps = List(stepArr.length()) { idx ->
            val o = stepArr.getJSONObject(idx)
            RecipeStep(
                order = o.optInt("order", idx + 1),
                instruction = o.optString("instruction", "").trim(),
                timerSeconds = o.optInt("timerSeconds", 0).coerceAtLeast(0),
                tip = o.optString("tip", "").trim()
            )
        }.filter { it.instruction.isNotBlank() }

        return Recipe(
            id = id,
            title = obj.optString("title", "สูตรอาหารจาก AI เชฟ").trim(),
            subtitle = obj.optString("subtitle", "รังสรรค์สูตรเฉพาะโดย KruaAI").trim(),
            cuisine = cuisine,
            category = category,
            baseServings = obj.optInt("baseServings", defaultServings).coerceIn(1, 30),
            prepMinutes = obj.optInt("prepMinutes", 10).coerceIn(1, 180),
            cookMinutes = obj.optInt("cookMinutes", 15).coerceIn(1, 240),
            spiceLevel = obj.optInt("spiceLevel", 1).coerceIn(0, 3),
            caloriesPerServing = obj.optInt("caloriesPerServing", 450).coerceIn(50, 2500),
            source = RecipeSource.AI_GENERATED,
            photoKey = photoKey,
            chefTips = obj.optString("chefTips", "").trim(),
            ingredients = ingredients,
            steps = steps
        ) to englishHint
    }

    /**
     * Fetches a real matching dish photograph from Wikipedia REST API (free, no quota)
     * so brand-new AI-generated recipes also show an authentic matching photo!
     */
    private fun fetchMatchingDishPhoto(
        context: Context,
        recipeId: String,
        thaiTitle: String,
        englishHint: String
    ): String? {
        val queries = listOfNotNull(
            englishHint.takeIf { it.isNotBlank() }?.let { "en" to it },
            "th" to thaiTitle.substringBefore("(").trim()
        )
        val ua = "KruaAI-Android/1.1 (https://github.com/oatzilla/KruaAI)"
        for ((lang, term) in queries) {
            try {
                // Step 1: OpenSearch to resolve exact Wikipedia article title
                val enc = URLEncoder.encode(term, "UTF-8")
                val searchReq = Request.Builder()
                    .url("https://$lang.wikipedia.org/w/api.php?action=opensearch&search=$enc&limit=2&format=json")
                    .header("User-Agent", ua)
                    .build()
                val articleTitle = client.newCall(searchReq).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val arr = JSONArray(r.body?.string().orEmpty())
                    arr.optJSONArray(1)?.optString(0)?.takeIf { it.isNotBlank() }
                } ?: term

                val pageEnc = URLEncoder.encode(articleTitle.replace(" ", "_"), "UTF-8")
                val sumReq = Request.Builder()
                    .url("https://$lang.wikipedia.org/api/rest_v1/page/summary/$pageEnc")
                    .header("User-Agent", ua)
                    .build()
                val imgUrl = client.newCall(sumReq).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val j = JSONObject(r.body?.string().orEmpty())
                    j.optJSONObject("thumbnail")?.optString("source")
                        ?.takeIf { it.isNotBlank() && !it.endsWith(".svg.png", true) }
                        ?: j.optJSONObject("originalimage")?.optString("source")
                            ?.takeIf { it.isNotBlank() && !it.endsWith(".svg", true) }
                } ?: continue

                val imgReq = Request.Builder().url(imgUrl).header("User-Agent", ua).build()
                client.newCall(imgReq).execute().use { r ->
                    if (!r.isSuccessful) return@use
                    val bytes = r.body?.bytes() ?: return@use
                    if (bytes.size > 4000) {
                        val dir = File(context.filesDir, "dishes").apply { mkdirs() }
                        val outFile = File(dir, "ai_photo_${recipeId}.jpg")
                        outFile.writeBytes(bytes)
                        return outFile.absolutePath
                    }
                }
            } catch (_: Exception) {
                // Silent fallback to category studio photo
            }
        }
        return null
    }

    private fun stripCodeFence(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("```")) {
            trimmed.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        } else {
            trimmed
        }
    }
}
