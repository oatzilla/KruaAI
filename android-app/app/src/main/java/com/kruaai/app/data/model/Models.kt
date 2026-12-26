package com.kruaai.app.data.model

import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

enum class CuisineType(val labelTh: String, val emoji: String) {
    THAI("อาหารไทย", "🇹🇭"),
    JAPANESE("อาหารญี่ปุ่น", "🇯🇵"),
    KOREAN("อาหารเกาหลี", "🇰🇷"),
    WESTERN("อาหารตะวันตก", "🍝"),
    CHINESE_FUSION("จีน / ฟิวชั่น", "🥢")
}

enum class DishCategory(val labelTh: String, val emoji: String) {
    STIR_FRY("ผัด / จานด่วน", "🍳"),
    SOUP_BOIL("ต้ม / แกงจืด", "🍲"),
    CURRY("แกงไทย / แกงกะหรี่", "🍛"),
    SALAD_ISAN("ยำ / อีสาน", "🥗"),
    NOODLE_RICE("เส้น / ข้าวผัด", "🍜"),
    GRILL_FRY("ทอด / ย่าง / สเต็ก", "🥩"),
    BREAKFAST_LIGHT("อาหารเช้า / เบาๆ", "🥪")
}

enum class IngredientSection(val labelTh: String) {
    MAIN("วัตถุดิบหลัก"),
    VEG("ผัก & สมุนไพร"),
    SEASONING("เครื่องปรุงรส")
}

enum class ScaleMode {
    LINEAR,     // เนื้อสัตว์ / ผัก / ข้าว / เส้น -> คูณตรงตามจำนวนคน × มื้อ
    SEASONING,  // น้ำปลา / เกลือ / พริก / พริกแกง -> ลดทอนความเค็ม/เผ็ดแบบเชฟเมื่อทำหม้อใหญ่
    FIXED_MIN   // น้ำมันเคลือบกระทะ / ผักโรยหน้า -> ไม่พุ่งเกินจริง
}

enum class MarketZone(val labelTh: String, val emoji: String, val sortOrder: Int) {
    MEAT_SEAFOOD("เนื้อสัตว์ & อาหารทะเล", "🥩", 1),
    VEG_HERB("ผักสด & สมุนไพร", "🥬", 2),
    EGG_DAIRY("ไข่ เต้าหู้ & นม", "🥚", 3),
    SAUCE_SPICE("เครื่องปรุง & พริกแกง", "🧂", 4),
    DRY_NOODLE("ข้าว เส้น & ของแห้ง", "🌾", 5)
}

enum class RecipeSource {
    BUILTIN,
    AI_GENERATED,
    USER_CUSTOM
}

data class RecipeIngredient(
    val id: String,
    val recipeId: String,
    val name: String,
    val amount: Double,
    val unit: String,
    val section: IngredientSection = IngredientSection.MAIN,
    val marketZone: MarketZone = MarketZone.MEAT_SEAFOOD,
    val scaleMode: ScaleMode = ScaleMode.LINEAR,
    val isOptional: Boolean = false
)

data class RecipeStep(
    val order: Int,
    val instruction: String,
    val timerSeconds: Int = 0,
    val tip: String = ""
)

data class Recipe(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val cuisine: CuisineType = CuisineType.THAI,
    val category: DishCategory = DishCategory.STIR_FRY,
    val baseServings: Int = 2,
    val prepMinutes: Int = 10,
    val cookMinutes: Int = 15,
    val spiceLevel: Int = 1, // 0..3
    val caloriesPerServing: Int = 450,
    val source: RecipeSource = RecipeSource.BUILTIN,
    val isFavorite: Boolean = false,
    val photoKey: String = "dish_thai_stirfry", // drawable resource name
    val customPhotoPath: String? = null,
    val chefTips: String = "",
    val ingredients: List<RecipeIngredient> = emptyList(),
    val steps: List<RecipeStep> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val totalMinutes: Int get() = prepMinutes + cookMinutes
}

data class IngredientPriceItem(
    val name: String,
    val marketZone: MarketZone,
    val refUnit: String,       // "กก." | "ฟอง" | "กำ" | "ขวด" | "ซอง" | "ก้อน" | "หัว" | "ลูก"
    val gramsPerRefUnit: Double, // Used to convert grams/tbsp/tsp to Baht accurately
    val refPriceThb: Double,
    val isPantryStaple: Boolean = false,
    val inPantryNow: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

data class ShoppingItem(
    val id: String,
    val name: String,
    val marketZone: MarketZone,
    val neededAmount: Double,
    val unit: String,
    val estimatedPriceThb: Double,
    val actualPriceThb: Double? = null,
    val sourceRecipes: String = "",
    val isPantryAvailable: Boolean = false,
    val isChecked: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Cook Journal: records every time the user actually cooks a dish,
 * including rating, photo of their real result, and what to tweak next time!
 */
data class CookLog(
    val id: String,
    val recipeId: String,
    val recipeTitle: String,
    val cookedAt: Long = System.currentTimeMillis(),
    val servingsMade: Int = 2,
    val rating: Int = 5, // 1..5
    val actualCostThb: Double? = null,
    val photoPath: String? = null,
    val tasteNotes: String = "",
    val adjustmentNotes: String = "" // "โน้ตปรับแก้รอบหน้า เช่น ลดน้ำปลาครึ่งช้อนชา"
)

data class ScaledIngredient(
    val original: RecipeIngredient,
    val scaledAmount: Double,
    val formattedAmount: String,
    val estimatedCostThb: Double,
    val inPantry: Boolean,
    val wasDampened: Boolean
)

data class ScaledRecipeBreakdown(
    val recipe: Recipe,
    val people: Int,
    val meals: Int,
    val totalServings: Double,
    val rawMultiplier: Double,
    val reverseAnchorName: String? = null,
    val ingredients: List<ScaledIngredient>,
    val totalCostThb: Double,
    val toBuyCostThb: Double,
    val costPerServingThb: Double,
    val seasoningAdjustedNote: String? = null
)

data class KruaSnapshot(
    val recipes: List<Recipe> = emptyList(),
    val prices: List<IngredientPriceItem> = emptyList(),
    val shopping: List<ShoppingItem> = emptyList(),
    val cookLogs: List<CookLog> = emptyList()
)

object KruaFormat {
    fun formatThb(amount: Double): String {
        val nf = NumberFormat.getNumberInstance(Locale.US).apply {
            maximumFractionDigits = if (amount % 1.0 == 0.0) 0 else 1
        }
        return "฿${nf.format(amount)}"
    }

    fun formatDateBe(millis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        val d = cal.get(Calendar.DAY_OF_MONTH)
        val m = cal.get(Calendar.MONTH) + 1
        val y = cal.get(Calendar.YEAR) + 543
        return "%02d/%02d/%04d".format(d, m, y)
    }

    /**
     * Human-friendly kitchen measurements (e.g., 0.25 -> "¼", 0.5 -> "½", 1.5 -> "1½", 180.0 -> "180").
     */
    fun formatQty(amount: Double, unit: String): String {
        if (amount <= 0.0) return "เล็กน้อย"
        val isLargeUnit = unit in setOf("กรัม", "ก.", "มล.", "ml")
        if (isLargeUnit) {
            val rounded = if (amount >= 100) (round(amount / 5.0) * 5.0).toInt() else round(amount).toInt().coerceAtLeast(1)
            return "$rounded $unit"
        }
        val whole = amount.toInt()
        val frac = amount - whole
        val fracStr = when {
            frac < 0.15 -> ""
            abs(frac - 0.25) <= 0.12 -> "¼"
            abs(frac - 0.5) <= 0.14 -> "½"
            abs(frac - 0.75) <= 0.14 -> "¾"
            else -> return "${whole + 1} $unit"
        }
        val numStr = when {
            whole == 0 && fracStr.isEmpty() -> "¼"
            whole == 0 -> fracStr
            fracStr.isEmpty() -> "$whole"
            else -> "$whole$fracStr"
        }
        return "$numStr $unit"
    }

    fun spiceLabel(level: Int): String = when (level) {
        0 -> "ไม่เผ็ด"
        1 -> "🌶️ เผ็ดน้อย"
        2 -> "🌶️🌶️ เผ็ดกลาง"
        else -> "🌶️🌶️🌶️ แซ่บจัด"
    }
}
