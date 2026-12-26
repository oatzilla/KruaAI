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
    data class Success(
        val recipe: Recipe,
        val note: String = "",
        val sourceSummary: String = "",
        val extractedPreview: String = "",
        val lowContentWarning: Boolean = false
    ) : AiRecipeResult()
    data class Error(val message: String, val missingApiKey: Boolean = false) : AiRecipeResult()
}

internal data class ExtractedWebRecipeData(
    val content: String,
    val thumbnailUrl: String?,
    val sourceLabel: String,
    val hasRichRecipeContent: Boolean
)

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
  "proteinG": 28,
  "carbsG": 45,
  "fatG": 18,
  "sodiumMg": 850,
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

            var foundAnswer: String? = null
            client.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = runCatching {
                        JSONObject(bodyStr).optJSONObject("error")?.optString("message")
                    }.getOrNull() ?: "HTTP ${resp.code}"
                    lastError = errMsg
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
                if (answerText.isNotBlank()) {
                    foundAnswer = answerText
                } else {
                    lastError = "Gemini ไม่ได้ส่งข้อความกลับมา"
                }
            }
            if (foundAnswer != null) return foundAnswer!!
        }
        throw IllegalStateException(lastError)
    }

    /**
     * #1 Pro Feature (v2.0.1 High-Fidelity): Import a recipe directly from a shared YouTube,
     * TikTok, Wongnai, Cookpad, food blog URL, or pasted recipe text — preserving exact
     * ingredients, quantities, and steps from the original source without hallucinating!
     */
    suspend fun importRecipeFromUrlOrText(
        context: Context,
        apiKey: String,
        rawInput: String,
        defaultServings: Int = 2
    ): AiRecipeResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiRecipeResult.Error(
                "กรุณาตั้งค่า Gemini API Key ฟรีในหน้าตั้งค่าก่อนนำเข้าสูตรด้วย AI ครับ",
                missingApiKey = true
            )
        }
        val cleanInput = rawInput.trim()
        if (cleanInput.isBlank()) {
            return@withContext AiRecipeResult.Error("กรุณาวางลิงก์ YouTube / TikTok / เว็บสูตรอาหาร หรือข้อความสูตรก่อนครับ")
        }

        val urlRegex = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
        val detectedUrl = urlRegex.find(cleanInput)?.value?.trimEnd('.', ',', ')', ']', '"', '\'') ?: ""
        val extraUserText = cleanInput.replace(detectedUrl, "").trim()

        var webData: ExtractedWebRecipeData? = null
        if (detectedUrl.isNotBlank()) {
            webData = fetchWebOrVideoMetadata(detectedUrl)
        }

        val combinedSourceText = buildString {
            if (extraUserText.isNotBlank()) {
                appendLine("=== ข้อความที่ผู้ใช้แนบมา ===")
                appendLine(extraUserText)
                appendLine()
            }
            if (webData != null && webData.content.isNotBlank()) {
                appendLine("=== เนื้อหาต้นฉบับที่ดึงได้จากลิงก์ ($detectedUrl) [${webData.sourceLabel}] ===")
                appendLine(webData.content.take(14_000))
            }
        }.trim()

        val hasRichContent = (webData?.hasRichRecipeContent == true) || extraUserText.length >= 120
        val fidelityInstruction = if (hasRichContent) {
            """
กฎเหล็ก (สำคัญมาก):
1. ต้องถอดชื่อเมนู วัตถุดิบ ปริมาณ หน่วยตวง และขั้นตอน "ตรงตามข้อมูลต้นฉบับที่ดึงมาด้านล่างอย่างเคร่งครัด 100%"
2. ห้ามเปลี่ยนวัตถุดิบ ห้ามตัดส่วนผสมสำคัญออก และห้ามแต่งสูตรใหม่มาทับสูตรต้นฉบับเด็ดขาด!
3. ถ้าต้นฉบับเป็นภาษาอังกฤษ ให้แปลเป็นภาษาไทยที่เข้าใจง่ายแต่คงวัตถุดิบและปริมาณเดิมไว้ครบทุกตัว
4. ถ้าต้นฉบับระบุจำนวนเสิร์ฟ/ที่ ให้ใช้ตามต้นฉบับ แต่ถ้าไม่ระบุให้ตั้ง baseServings = $defaultServings
            """.trimIndent()
        } else {
            """
หมายเหตุ: ลิงก์ต้นทางมีข้อมูลน้อยหรือเว็บจำกัดการเข้าถึง ให้ใช้ชื่อเมนู/ข้อมูลเท่าที่ดึงได้เป็นแกนหลักอย่างซื่อสัตย์ อย่าเปลี่ยนชื่อเมนูเป็นเมนูอื่น และระบุใน chefTips ว่าข้อมูลต้นทางมีจำกัด
            """.trimIndent()
        }

        val fullPrompt = """
คุณคือ "เชฟครัวเอไอ" ผู้เชี่ยวชาญการถอดสูตรอาหารจากต้นฉบับ YouTube / TikTok / เว็บสูตรอาหาร (Wongnai, Cookpad ฯลฯ) อย่างแม่นยำ
$fidelityInstruction

$combinedSourceText

$RECIPE_JSON_SCHEMA_HINT
        """.trimIndent()

        try {
            val rawJson = callGeminiJson(apiKey, fullPrompt, null)
            val (baseRec, engHint) = parseRecipeJsonWithEnglishHint(rawJson, defaultServings)
            var savedPhoto: String? = null
            val thumbUrl = webData?.thumbnailUrl
            if (!thumbUrl.isNullOrBlank()) {
                savedPhoto = downloadPhotoUrlToLocal(context, baseRec.id, thumbUrl)
            }
            if (savedPhoto == null) {
                savedPhoto = fetchMatchingDishPhoto(context, baseRec.id, baseRec.title, engHint)
            }
            val finalRecipe = baseRec.copy(
                sourceUrl = detectedUrl,
                customPhotoPath = savedPhoto
            )
            val srcLabel = webData?.sourceLabel ?: "ข้อความที่วาง"
            val noteText = when {
                detectedUrl.isBlank() -> "ถอดสูตรจากข้อความสำเร็จ!"
                hasRichContent -> "ดึงสูตรตรงจากต้นฉบับสำเร็จ ($srcLabel)"
                else -> "⚠️ เว็บ/คลิปต้นทางจำกัดการดึงข้อมูล ($srcLabel) — สูตรนี้อาจมีบางส่วนที่ AI ประมาณจากชื่อคลิป แนะนำให้ก๊อปคำบรรยายใต้คลิปมาวางเพิ่มเพื่อให้ตรงเป๊ะ 100%"
            }
            AiRecipeResult.Success(
                recipe = finalRecipe,
                note = noteText,
                sourceSummary = srcLabel,
                extractedPreview = combinedSourceText.take(650),
                lowContentWarning = detectedUrl.isNotBlank() && !hasRichContent
            )
        } catch (e: Exception) {
            AiRecipeResult.Error("นำเข้าสูตรไม่สำเร็จ: ${e.message ?: "ตรวจสอบลิงก์หรืออินเทอร์เน็ต"}")
        }
    }

    /**
     * #3 Pro Feature: Scan a cookbook page, handwritten recipe, or screenshot via Gemini Vision
     * and turn it into a structured KruaAI recipe!
     */
    suspend fun scanRecipeFromPhoto(
        context: Context,
        apiKey: String,
        photoPath: String,
        defaultServings: Int = 2
    ): AiRecipeResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext AiRecipeResult.Error(
                "กรุณาใส่ Gemini API Key ฟรีในหน้าตั้งค่าก่อนสแกนสูตรจากรูปครับ",
                missingApiKey = true
            )
        }
        val prompt = """
คุณคือ "เชฟครัวเอไอ" อ่านสูตรอาหารจากรูปภาพที่แนบมานี้ (อาจเป็นหน้าหนังสือสูตรอาหาร โพสต์โซเชียล หรือกระดาษจดสูตร) แล้วถอดออกมาเป็นสูตรอาหารภาษาไทยที่ครบถ้วนและเป็นระเบียบ
ถ้าบางจุดในรูปอ่านไม่ชัดให้เติมสัดส่วนที่เหมาะสมให้อร่อยลงตัว ตั้งค่า baseServings = $defaultServings (หรือตามสูตรในรูป)
$RECIPE_JSON_SCHEMA_HINT
        """.trimIndent()

        try {
            val rawJson = callGeminiJson(apiKey, prompt, photoPath)
            val (baseRec, engHint) = parseRecipeJsonWithEnglishHint(rawJson, defaultServings)
            val dishPhoto = fetchMatchingDishPhoto(context, baseRec.id, baseRec.title, engHint)
            val finalRecipe = if (dishPhoto != null) baseRec.copy(customPhotoPath = dishPhoto) else baseRec
            AiRecipeResult.Success(finalRecipe, "สแกนสูตรจากรูปภาพสำเร็จ! กดบันทึกลงคลังสูตรได้เลย")
        } catch (e: Exception) {
            AiRecipeResult.Error("สแกนสูตรจากรูปไม่สำเร็จ: ${e.message ?: "โปรดลองถ่ายให้ชัดขึ้น"}")
        }
    }

    /**
     * #2 Pro Feature: AI Weekly Meal Planner — plans 7 days of varied, balanced meals
     * linked directly to recipes in the user's catalog so 1 tap adds the entire week to Market!
     */
    suspend fun generateWeeklyMealPlan(
        apiKey: String,
        recipes: List<Recipe>,
        people: Int,
        goal: String
    ): Result<List<MealPlanEntry>> = withContext(Dispatchers.IO) {
        if (recipes.isEmpty()) return@withContext Result.failure(IllegalStateException("ยังไม่มีสูตรในคลัง"))

        // Smart offline fallback if no API key
        if (apiKey.isBlank()) {
            val shuffled = recipes.shuffled()
            val plan = mutableListOf<MealPlanEntry>()
            var idx = 0
            for (day in 1..7) {
                for (slot in listOf(MealSlot.LUNCH, MealSlot.DINNER)) {
                    val r = shuffled[idx % shuffled.size]
                    idx++
                    plan += MealPlanEntry(
                        id = "mp_${day}_${slot.name}",
                        dayOfWeek = day,
                        mealSlot = slot,
                        recipeId = r.id,
                        recipeTitle = r.title,
                        servings = people,
                        notes = "จัดอัตโนมัติ (ออฟไลน์)"
                    )
                }
            }
            return@withContext Result.success(plan)
        }

        val catalogLines = recipes.joinToString("\n") { r ->
            "${r.id} | ${r.title} | ${r.cuisine.labelTh} | ${r.category.labelTh} | ${r.caloriesPerServing}kcal"
        }
        val prompt = """
คุณคือ "นักโภชนาการและเชฟครัวเอไอ" ช่วยจัดตารางอาหาร 7 วัน (จันทร์=1 ถึง อาทิตย์=7) วันละ 2 มื้อหลัก (LUNCH และ DINNER) โดยเลือกเฉพาะ recipeId จากคลังด้านล่างให้หลากหลาย ไม่ซ้ำติดกัน อร่อย และตรงตามเป้าหมายผู้ใช้
เป้าหมายผู้ใช้: "${goal.ifBlank { "กินหลากหลาย อร่อย คุ้มงบ และสมดุลสารอาหาร" }}"

คลังเมนูที่มี:
$catalogLines

ตอบเป็น JSON Object เท่านั้น:
{
  "entries": [
    {"dayOfWeek": 1, "mealSlot": "LUNCH", "recipeId": "...", "notes": "เหตุผลสั้นๆ"},
    {"dayOfWeek": 1, "mealSlot": "DINNER", "recipeId": "...", "notes": "เหตุผลสั้นๆ"}
  ]
}
        """.trimIndent()

        runCatching {
            val raw = callGeminiJson(apiKey, prompt, null)
            val obj = JSONObject(stripCodeFence(raw))
            val arr = obj.optJSONArray("entries") ?: JSONArray()
            val byId = recipes.associateBy { it.id }
            val result = mutableListOf<MealPlanEntry>()
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                val day = e.optInt("dayOfWeek", (i / 2) + 1).coerceIn(1, 7)
                val slot = runCatching { MealSlot.valueOf(e.optString("mealSlot", "DINNER").uppercase()) }
                    .getOrDefault(if (i % 2 == 0) MealSlot.LUNCH else MealSlot.DINNER)
                val rec = byId[e.optString("recipeId")] ?: recipes[i % recipes.size]
                result += MealPlanEntry(
                    id = "mp_${day}_${slot.name}",
                    dayOfWeek = day,
                    mealSlot = slot,
                    recipeId = rec.id,
                    recipeTitle = rec.title,
                    servings = people,
                    notes = e.optString("notes", "")
                )
            }
            if (result.isEmpty()) error("AI ไม่ได้ส่งรายการตารางอาหารกลับมา")
            result
        }
    }

    internal fun extractYouTubeVideoId(url: String): String? {
        val patterns = listOf(
            Regex("""(?:youtube\.com/watch\?.*?v=|youtu\.be/|youtube\.com/shorts/|youtube\.com/embed/|youtube\.com/live/)([A-Za-z0-9_-]{11})""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            p.find(url)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return null
    }

    internal fun parseTimedTextXml(xml: String): String {
        val sb = StringBuilder()
        // Format 3 (<p t="...">...</p>) and legacy (<text ...>...</text>)
        val pMatches = Regex("""<(?:p|text)\b[^>]*>(.*?)</(?:p|text)>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .findAll(xml)
        for (m in pMatches) {
            val inner = m.groupValues[1]
                .replace(Regex("<[^>]+>"), " ")
                .let { unescapeHtmlEntities(it) }
                .replace(Regex("\\s+"), " ")
                .trim()
            if (inner.isNotBlank() && inner != "[Music]" && inner != "[เพลง]") {
                sb.append(inner).append(' ')
            }
        }
        return sb.toString().trim()
    }

    internal fun unescapeHtmlEntities(text: String): String {
        return text
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace(Regex("&#(\\d+);")) { m ->
                m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
            }
    }

    internal fun extractMetaTag(html: String, key: String): String? {
        val p1 = Regex("""<meta[^>]+(?:property|name)=["']$key["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val p2 = Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']$key["']""", RegexOption.IGNORE_CASE)
        return (p1.find(html)?.groupValues?.getOrNull(1) ?: p2.find(html)?.groupValues?.getOrNull(1))
            ?.let { unescapeHtmlEntities(it).trim() }
            ?.takeIf { it.isNotBlank() }
    }

    private fun fetchYouTubeViaInnertube(videoId: String): ExtractedWebRecipeData? {
        return try {
            val bodyJson = JSONObject().apply {
                put("context", JSONObject().put("client", JSONObject().apply {
                    put("clientName", "ANDROID")
                    put("clientVersion", "20.10.38")
                    put("hl", "th")
                    put("gl", "TH")
                }))
                put("videoId", videoId)
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .header("User-Agent", "com.google.android.youtube/20.10.38 (Linux; U; Android 14)")
                .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            var playerJson: JSONObject? = null
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    playerJson = JSONObject(resp.body?.string().orEmpty())
                }
            }
            val vd = playerJson?.optJSONObject("videoDetails") ?: return null
            val title = vd.optString("title", "").trim()
            val author = vd.optString("author", "").trim()
            val desc = vd.optString("shortDescription", "").trim()
            val thumbs = vd.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            val thumbUrl = if (thumbs != null && thumbs.length() > 0) {
                thumbs.getJSONObject(thumbs.length() - 1).optString("url").takeIf { it.isNotBlank() }
            } else {
                "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            }

            // Fetch spoken transcript (prefer Thai 'th', else first available caption track)
            var transcript = ""
            val tracks = playerJson?.optJSONObject("captions")
                ?.optJSONObject("playerCaptionsTracklistRenderer")
                ?.optJSONArray("captionTracks")
            if (tracks != null && tracks.length() > 0) {
                var chosenUrl: String? = null
                for (i in 0 until tracks.length()) {
                    val tr = tracks.getJSONObject(i)
                    val lang = tr.optString("languageCode", "")
                    if (lang.startsWith("th", ignoreCase = true)) {
                        chosenUrl = tr.optString("baseUrl")
                        break
                    }
                }
                if (chosenUrl == null) {
                    chosenUrl = tracks.getJSONObject(0).optString("baseUrl")
                }
                if (!chosenUrl.isNullOrBlank()) {
                    try {
                        val capReq = Request.Builder()
                            .url(chosenUrl)
                            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15)")
                            .build()
                        client.newCall(capReq).execute().use { cr ->
                            if (cr.isSuccessful) {
                                transcript = parseTimedTextXml(cr.body?.string().orEmpty()).take(7000)
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            val sb = StringBuilder()
            if (title.isNotBlank()) sb.appendLine("ชื่อคลิป YouTube: $title")
            if (author.isNotBlank()) sb.appendLine("ช่อง: $author")
            if (desc.isNotBlank()) {
                sb.appendLine("\n--- คำบรรยายใต้คลิป (Description) ---")
                sb.appendLine(desc.take(6000))
            }
            if (transcript.isNotBlank()) {
                sb.appendLine("\n--- คำพูด/ซับไตเติลในคลิป (Transcript) ---")
                sb.appendLine(transcript)
            }

            val hasDesc = desc.length >= 60
            val hasTranscript = transcript.length >= 80
            val label = when {
                hasDesc && hasTranscript -> "YouTube คำบรรยาย + ซับไตเติล"
                hasDesc -> "YouTube คำบรรยายใต้คลิป"
                hasTranscript -> "YouTube ซับไตเติลคำพูด"
                else -> "YouTube เฉพาะชื่อคลิป"
            }
            ExtractedWebRecipeData(
                content = sb.toString().trim(),
                thumbnailUrl = thumbUrl,
                sourceLabel = label,
                hasRichRecipeContent = hasDesc || hasTranscript
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchWebOrVideoMetadata(url: String): ExtractedWebRecipeData {
        // 1. Dedicated High-Fidelity YouTube Extractor (Description + Spoken Captions!)
        val directYtId = extractYouTubeVideoId(url)
        if (directYtId != null) {
            val ytData = fetchYouTubeViaInnertube(directYtId)
            if (ytData != null && ytData.content.isNotBlank()) return ytData
        }

        val ua = "Mozilla/5.0 (Linux; Android 15; SM-S948B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        val sb = StringBuilder()
        var thumb: String? = null
        var hasRich = false
        val labels = mutableListOf<String>()

        // 2. TikTok oEmbed for caption & thumbnail
        if (url.contains("tiktok.com", true)) {
            try {
                val enc = URLEncoder.encode(url, "UTF-8")
                val oembedReq = Request.Builder()
                    .url("https://www.tiktok.com/oembed?url=$enc")
                    .header("User-Agent", ua)
                    .build()
                client.newCall(oembedReq).execute().use { r ->
                    if (r.isSuccessful) {
                        val j = JSONObject(r.body?.string().orEmpty())
                        val ttTitle = j.optString("title").trim()
                        val ttAuthor = j.optString("author_name").trim()
                        if (ttTitle.isNotBlank()) {
                            sb.appendLine("คำบรรยาย TikTok: $ttTitle")
                            if (ttTitle.length >= 80) hasRich = true
                        }
                        if (ttAuthor.isNotBlank()) sb.appendLine("ผู้สร้าง: $ttAuthor")
                        thumb = j.optString("thumbnail_url").takeIf { it.isNotBlank() }
                        labels += "TikTok"
                    }
                }
            } catch (_: Exception) {
            }
        }

        // 3. Full Webpage HTML Fetch (up to 1.5MB so JSON-LD & __NEXT_DATA__ are never truncated!)
        var redirectedYoutubeData: ExtractedWebRecipeData? = null
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ua)
                .header("Accept-Language", "th-TH,th;q=0.9,en-US;q=0.8,en;q=0.7")
                .build()
            var html = ""
            var finalUrl = url
            client.newCall(req).execute().use { r ->
                if (r.isSuccessful) {
                    finalUrl = r.request.url.toString()
                    html = r.body?.string().orEmpty().take(1_500_000)
                }
            }

            // If redirected to YouTube (e.g. via shortener), run YouTube extractor cleanly outside .use!
            val redirectedYtId = extractYouTubeVideoId(finalUrl)
            if (redirectedYtId != null) {
                redirectedYoutubeData = fetchYouTubeViaInnertube(redirectedYtId)
            }

            if (redirectedYoutubeData == null && html.isNotBlank()) {
                Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(html)?.groupValues?.getOrNull(1)?.let {
                        val cleanTitle = unescapeHtmlEntities(it).replace(Regex("\\s+"), " ").trim()
                        if (cleanTitle.isNotBlank()) sb.appendLine("หัวข้อหน้าเว็บ: $cleanTitle")
                    }

                if (thumb == null) {
                    thumb = extractMetaTag(html, "og:image") ?: extractMetaTag(html, "twitter:image")
                }
                val ogDesc = extractMetaTag(html, "og:description") ?: extractMetaTag(html, "description")
                if (!ogDesc.isNullOrBlank()) {
                    sb.appendLine("คำอธิบาย: $ogDesc")
                    if (ogDesc.length >= 120) hasRich = true
                }

                // Extract ALL JSON-LD Recipe schemas (handles both direct Recipe and @graph arrays!)
                val ldMatches = Regex(
                    """<script[^>]*type=["']application/ld\+json["'][^>]*>(.*?)</script>""",
                    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
                ).findAll(html)
                var foundRecipeLd = false
                for (m in ldMatches) {
                    val block = m.groupValues[1].trim()
                    if (block.contains("recipeIngredient", ignoreCase = true) ||
                        block.contains("recipeInstructions", ignoreCase = true) ||
                        block.contains("\"@type\":\"Recipe\"", ignoreCase = true) ||
                        block.contains("\"@type\": \"Recipe\"", ignoreCase = true)
                    ) {
                        sb.appendLine("\n--- ข้อมูลสูตรมาตรฐานจากเว็บ (JSON-LD Recipe) ---")
                        sb.appendLine(block.take(12_000))
                        foundRecipeLd = true
                        hasRich = true
                        labels += "JSON-LD สูตรต้นฉบับ"
                        break
                    }
                }

                // Extract TikTok hydration caption if present
                if (!foundRecipeLd && html.contains("__UNIVERSAL_DATA_FOR_REHYDRATION__")) {
                    Regex(""""desc"\s*:\s*"([^"]{30,2000})"""").find(html)?.groupValues?.getOrNull(1)?.let { rawDesc ->
                        val unescaped = rawDesc.replace("\\n", "\n").replace("\\\"", "\"")
                        sb.appendLine("\n--- คำบรรยายคลิป ---")
                        sb.appendLine(unescaped)
                        if (unescaped.length >= 60) hasRich = true
                    }
                }

                // Extract clean article/body text if JSON-LD wasn't found
                if (!foundRecipeLd) {
                    val cleanedBody = html
                        .replace(Regex("<script[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
                        .replace(Regex("<style[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
                        .replace(Regex("<(?:nav|header|footer|aside|noscript|svg)[^>]*>.*?</(?:nav|header|footer|aside|noscript|svg)>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
                        .replace(Regex("<(?:br|p|div|li|tr|h[1-6])[^>]*>", RegexOption.IGNORE_CASE), "\n")
                        .replace(Regex("<[^>]+>"), " ")
                        .let { unescapeHtmlEntities(it) }
                        .replace(Regex("[ \\t]+"), " ")
                        .replace(Regex("\\n{3,}"), "\n\n")
                        .trim()

                    if (cleanedBody.length >= 180) {
                        sb.appendLine("\n--- เนื้อหาหน้าเว็บ ---")
                        sb.appendLine(cleanedBody.take(10_000))
                        val recipeHints = listOf("ส่วนผสม", "วัตถุดิบ", "วิธีทำ", "ขั้นตอน", "ช้อนโต๊ะ", "กรัม", "ingredients", "instructions", "tbsp", "grams")
                        if (recipeHints.any { cleanedBody.contains(it, ignoreCase = true) }) {
                            hasRich = true
                            labels += "เนื้อหาสูตรจากหน้าเว็บ"
                        } else {
                            labels += "หน้าเว็บทั่วไป"
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        if (redirectedYoutubeData != null) return redirectedYoutubeData!!

        val finalLabel = labels.distinct().joinToString(" + ").ifBlank { "ลิงก์ภายนอก" }
        return ExtractedWebRecipeData(
            content = sb.toString().trim(),
            thumbnailUrl = thumb,
            sourceLabel = finalLabel,
            hasRichRecipeContent = hasRich
        )
    }

    private fun downloadPhotoUrlToLocal(context: Context, recipeId: String, imgUrl: String): String? = runCatching {
        val req = Request.Builder().url(imgUrl).header("User-Agent", "KruaAI-Android/2.0").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val bytes = r.body?.bytes() ?: return@use null
            if (bytes.size > 3000) {
                val dir = File(context.filesDir, "dishes").apply { mkdirs() }
                val outFile = File(dir, "import_${recipeId}.jpg")
                outFile.writeBytes(bytes)
                outFile.absolutePath
            } else null
        }
    }.getOrNull()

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
            proteinG = obj.optInt("proteinG", 0).coerceIn(0, 200),
            carbsG = obj.optInt("carbsG", 0).coerceIn(0, 300),
            fatG = obj.optInt("fatG", 0).coerceIn(0, 180),
            sodiumMg = obj.optInt("sodiumMg", 0).coerceIn(0, 5000),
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
                var savedPath: String? = null
                client.newCall(imgReq).execute().use { r ->
                    if (r.isSuccessful) {
                        val bytes = r.body?.bytes()
                        if (bytes != null && bytes.size > 4000) {
                            val dir = File(context.filesDir, "dishes").apply { mkdirs() }
                            val outFile = File(dir, "ai_photo_${recipeId}.jpg")
                            outFile.writeBytes(bytes)
                            savedPath = outFile.absolutePath
                        }
                    }
                }
                if (savedPath != null) return savedPath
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
