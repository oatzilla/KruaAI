package com.kruaai.app.engine

import com.kruaai.app.data.model.*
import kotlin.math.max

/**
 * Pure Kotlin Smart Chef Math Engine:
 * 1. Scales recipes by (people × meals) with Non-Linear Seasoning Curve (prevents over-salting big batches!)
 * 2. Supports Reverse Ingredient Anchor ("I only have 180g minced pork -> scale everything else to match!")
 * 3. Estimates real Thai market cost in THB and separates pantry staples already at home.
 */
object ChefMathEngine {

    /**
     * Scales a recipe either by (people × meals) or anchored to a specific ingredient amount.
     */
    fun scaleRecipe(
        recipe: Recipe,
        people: Int,
        meals: Int,
        pricesMap: Map<String, IngredientPriceItem>,
        anchorIngredientId: String? = null,
        anchorAmount: Double? = null
    ): ScaledRecipeBreakdown {
        val safePeople = people.coerceIn(1, 30)
        val safeMeals = meals.coerceIn(1, 14)
        val base = recipe.baseServings.coerceAtLeast(1).toDouble()

        var anchorName: String? = null
        val rawMultiplier: Double = if (anchorIngredientId != null && anchorAmount != null && anchorAmount > 0.0) {
            val ing = recipe.ingredients.find { it.id == anchorIngredientId }
            if (ing != null && ing.amount > 0.0) {
                anchorName = "${ing.name} (${KruaFormat.formatQty(anchorAmount, ing.unit)})"
                (anchorAmount / ing.amount).coerceIn(0.15, 20.0)
            } else {
                (safePeople * safeMeals) / base
            }
        } else {
            (safePeople * safeMeals) / base
        }

        val effectiveTotalServings = max(0.5, base * rawMultiplier)
        var anyDampened = false

        val scaledList = recipe.ingredients.map { ing ->
            val (mult, dampened) = when {
                anchorIngredientId == ing.id -> Pair(rawMultiplier, false)
                ing.scaleMode == ScaleMode.SEASONING && rawMultiplier > 1.5 -> {
                    anyDampened = true
                    Pair(1.0 + (rawMultiplier - 1.0) * 0.82, true)
                }
                ing.scaleMode == ScaleMode.FIXED_MIN && rawMultiplier > 1.5 -> {
                    Pair(1.0 + (rawMultiplier - 1.0) * 0.55, true)
                }
                else -> Pair(rawMultiplier, false)
            }

            val newAmt = ing.amount * mult
            val priceItem = findPriceMatch(ing.name, pricesMap)
            val estCost = estimateCostThb(newAmt, ing.unit, priceItem)
            val inPantry = priceItem?.inPantryNow ?: false

            ScaledIngredient(
                original = ing,
                scaledAmount = newAmt,
                formattedAmount = KruaFormat.formatQty(newAmt, ing.unit),
                estimatedCostThb = estCost,
                inPantry = inPantry,
                wasDampened = dampened
            )
        }

        val totalCost = scaledList.sumOf { it.estimatedCostThb }
        val toBuyCost = scaledList.filter { !it.inPantry }.sumOf { it.estimatedCostThb }
        val perServing = if (effectiveTotalServings > 0) totalCost / effectiveTotalServings else totalCost

        val seasoningNote = if (anyDampened) {
            "ปรับลดเครื่องปรุง/พริกแบบสูตรเชฟ (~18%) สำหรับหม้อใหญ่ เพื่อไม่ให้เค็มหรือเผ็ดโดด ชิมแล้วค่อยเติมเพิ่มได้"
        } else null

        return ScaledRecipeBreakdown(
            recipe = recipe,
            people = safePeople,
            meals = safeMeals,
            totalServings = effectiveTotalServings,
            rawMultiplier = rawMultiplier,
            reverseAnchorName = anchorName,
            ingredients = scaledList,
            totalCostThb = totalCost,
            toBuyCostThb = toBuyCost,
            costPerServingThb = perServing,
            seasoningAdjustedNote = seasoningNote
        )
    }

    fun findPriceMatch(name: String, pricesMap: Map<String, IngredientPriceItem>): IngredientPriceItem? {
        val clean = name.trim().lowercase()
        pricesMap[clean]?.let { return it }
        return pricesMap.values.firstOrNull { item ->
            val key = item.name.lowercase()
            clean.contains(key) || key.contains(clean)
        }
    }

    /**
     * Converts recipe quantity + Thai kitchen unit into estimated THB cost using market master prices.
     */
    fun estimateCostThb(amount: Double, unit: String, priceItem: IngredientPriceItem?): Double {
        if (amount <= 0.0 || priceItem == null || priceItem.refPriceThb <= 0.0) return 0.0
        val u = unit.trim().lowercase()
        val refU = priceItem.refUnit.trim().lowercase()
        val isSmallWeightUnit = refU in setOf("กรัม", "ก.", "g", "มล.", "ml")
        if (u == refU && !(isSmallWeightUnit && priceItem.gramsPerRefUnit > 1.0)) {
            return (amount * priceItem.refPriceThb).coerceAtLeast(1.0)
        }

        // Convert kitchen units to grams/ml equivalent
        val gramsEquiv: Double = when (u) {
            "กรัม", "ก.", "g", "มล.", "ml" -> amount
            "กก.", "กิโลกรัม", "ลิตร" -> amount * 1000.0
            "ขีด" -> amount * 100.0
            "ช้อนโต๊ะ", "ชต." -> amount * 15.0
            "ช้อนชา", "ชช." -> amount * 5.0
            "ถ้วย", "ถ้วยตวง" -> amount * 240.0
            "กลีบ" -> amount * 5.0
            "เม็ด" -> amount * 2.5
            "ใบ" -> amount * 1.5
            "ต้น", "ก้าน", "หัว", "ลูก", "ฟอง", "ชิ้น", "ก้อน", "แผ่น", "แท่ง", "หลอด", "กำ", "ซอง", "กระป๋อง", "ขวด" -> {
                // If reference unit is also countable or weight-based, use gramsPerRefUnit ratio
                if (priceItem.gramsPerRefUnit > 0) {
                    val unitGrams = when (u) {
                        "ฟอง" -> 55.0
                        "ต้น", "ก้าน" -> 20.0
                        "หัว" -> 40.0
                        "ลูก" -> 60.0
                        "กำ" -> 50.0
                        "หลอด" -> 120.0
                        "ก้อน" -> 150.0
                        "แผ่น" -> 25.0
                        "ชิ้น" -> 80.0
                        "กระป๋อง" -> 185.0
                        "ซอง" -> 50.0
                        else -> 30.0
                    }
                    amount * unitGrams
                } else {
                    amount * 50.0
                }
            }
            else -> amount * 20.0
        }

        val refGrams = priceItem.gramsPerRefUnit.coerceAtLeast(10.0)
        val rawCost = (gramsEquiv / refGrams) * priceItem.refPriceThb
        return max(0.5, rawCost)
    }

    /**
     * Merges scaled ingredients into an existing shopping list, aggregating identical items + units cleanly.
     */
    fun mergeIntoShoppingList(
        existing: List<ShoppingItem>,
        breakdown: ScaledRecipeBreakdown
    ): List<ShoppingItem> {
        val byKey = existing.associateBy { "${it.name.trim().lowercase()}|${it.unit.trim().lowercase()}" }.toMutableMap()
        val recipeTag = "${breakdown.recipe.title} (${breakdown.totalServings.toInt().coerceAtLeast(1)} ที่)"

        for (si in breakdown.ingredients) {
            if (si.original.isOptional) continue
            val key = "${si.original.name.trim().lowercase()}|${si.original.unit.trim().lowercase()}"
            val prev = byKey[key]
            if (prev != null && !prev.isChecked) {
                val mergedSources = if (prev.sourceRecipes.contains(breakdown.recipe.title)) {
                    prev.sourceRecipes
                } else {
                    listOf(prev.sourceRecipes, recipeTag).filter { it.isNotBlank() }.joinToString(", ")
                }
                byKey[key] = prev.copy(
                    neededAmount = prev.neededAmount + si.scaledAmount,
                    estimatedPriceThb = prev.estimatedPriceThb + si.estimatedCostThb,
                    sourceRecipes = mergedSources,
                    isPantryAvailable = si.inPantry,
                    updatedAt = System.currentTimeMillis()
                )
            } else {
                val newId = java.util.UUID.randomUUID().toString()
                byKey[key] = ShoppingItem(
                    id = newId,
                    name = si.original.name,
                    marketZone = si.original.marketZone,
                    neededAmount = si.scaledAmount,
                    unit = si.original.unit,
                    estimatedPriceThb = si.estimatedCostThb,
                    sourceRecipes = recipeTag,
                    isPantryAvailable = si.inPantry,
                    isChecked = false
                )
            }
        }
        return byKey.values.sortedWith(
            compareBy<ShoppingItem> { it.isChecked }
                .thenBy { it.isPantryAvailable }
                .thenBy { it.marketZone.sortOrder }
                .thenBy { it.name }
        )
    }

    /**
     * Thai <-> International Kitchen Unit Converter (Volume, Weight & Oven Temperature).
     */
    fun convertKitchenUnit(value: Double, fromUnit: String, toUnit: String): Double {
        if (fromUnit == toUnit) return value
        // Temperature special case
        if (fromUnit == "°C" && toUnit == "°F") return value * 9.0 / 5.0 + 32.0
        if (fromUnit == "°F" && toUnit == "°C") return (value - 32.0) * 5.0 / 9.0

        val toGramsOrMl = mapOf(
            "กรัม" to 1.0,
            "ขีด" to 100.0,
            "กก." to 1000.0,
            "oz" to 28.3495,
            "lb" to 453.592,
            "มล." to 1.0,
            "ช้อนชา" to 5.0,
            "ช้อนโต๊ะ" to 15.0,
            "ถ้วยตวง" to 240.0,
            "ลิตร" to 1000.0
        )
        val fromFactor = toGramsOrMl[fromUnit] ?: return value
        val toFactor = toGramsOrMl[toUnit] ?: return value
        return (value * fromFactor) / toFactor
    }
}
