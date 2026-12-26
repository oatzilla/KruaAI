package com.kruaai.app

import com.kruaai.app.data.model.*
import com.kruaai.app.data.seed.KruaSeedCatalog
import com.kruaai.app.engine.ChefMathEngine
import com.kruaai.app.updater.KruaGitHubUpdater
import org.junit.Assert.*
import org.junit.Test

class KruaCoreTest {

    @Test
    fun seedCatalogHasAtLeast40ValidDeliciousRecipesAnd100MarketPrices() {
        val recipes = KruaSeedCatalog.popularRecipes()
        val prices = KruaSeedCatalog.defaultMarketPrices()

        assertTrue("Expected >= 40 recipes, got ${recipes.size}", recipes.size >= 40)
        assertTrue("Expected >= 100 market prices, got ${prices.size}", prices.size >= 100)

        val ids = mutableSetOf<String>()
        val photoKeys = mutableSetOf<String>()
        recipes.forEach { r ->
            assertTrue("Duplicate recipe id ${r.id}", ids.add(r.id))
            assertTrue("Recipe ${r.id} missing ingredients", r.ingredients.size >= 4)
            assertTrue("Recipe ${r.id} missing steps", r.steps.size >= 2)
            assertEquals("Expected exact 1-to-1 dish photoKey", "dish_${r.id}", r.photoKey)
            assertTrue("Duplicate photoKey ${r.photoKey}", photoKeys.add(r.photoKey))
        }
    }

    @Test
    fun nonLinearSeasoningCurveDampensSaltinessForLargeBatches() {
        val kaprao = KruaSeedCatalog.popularRecipes().first { it.id == "th_kaprao_pork" }
        val pricesMap = KruaSeedCatalog.defaultMarketPrices().associateBy { it.name.lowercase() }

        // Base is 2 servings. Scale to 4 people × 2 meals = 8 servings (4x multiplier)
        val scaled = ChefMathEngine.scaleRecipe(kaprao, people = 4, meals = 2, pricesMap = pricesMap)
        assertEquals(4.0, scaled.rawMultiplier, 0.001)
        assertNotNull("Expected chef seasoning adjustment note for 4x batch", scaled.seasoningAdjustedNote)

        val pork = scaled.ingredients.first { it.original.name == "หมูสับ" }
        val fishSauce = scaled.ingredients.first { it.original.name == "น้ำปลา" }

        // Pork scales linearly: 250g * 4 = 1000g
        assertEquals(1000.0, pork.scaledAmount, 0.1)
        assertFalse(pork.wasDampened)

        // Fish sauce dampens: 1.0 * (1 + (4 - 1) * 0.82) = 3.46 tbsp (< 4.0)
        assertEquals(3.46, fishSauce.scaledAmount, 0.05)
        assertTrue(fishSauce.wasDampened)
        assertTrue("Total cost should be positive", scaled.totalCostThb > 0.0)
        assertTrue("To-buy cost should be <= total cost (pantry staples deducted)", scaled.toBuyCostThb <= scaled.totalCostThb)
    }

    @Test
    fun reverseIngredientAnchorRecalculatesEntireDish() {
        val kaprao = KruaSeedCatalog.popularRecipes().first { it.id == "th_kaprao_pork" }
        val porkIng = kaprao.ingredients.first { it.name == "หมูสับ" } // base = 250g
        val pricesMap = KruaSeedCatalog.defaultMarketPrices().associateBy { it.name.lowercase() }

        // User only has 125g minced pork -> half the recipe!
        val scaled = ChefMathEngine.scaleRecipe(
            recipe = kaprao,
            people = 2,
            meals = 1,
            pricesMap = pricesMap,
            anchorIngredientId = porkIng.id,
            anchorAmount = 125.0
        )

        assertEquals(0.5, scaled.rawMultiplier, 0.001)
        assertEquals(1.0, scaled.totalServings, 0.01)
        assertNotNull(scaled.reverseAnchorName)
        val eggs = scaled.ingredients.first { it.original.name == "ไข่ไก่" }
        assertEquals(1.0, eggs.scaledAmount, 0.01)
    }

    @Test
    fun shoppingListAggregatorCombinesMatchingIngredientsAcrossRecipes() {
        val pricesMap = KruaSeedCatalog.defaultMarketPrices().associateBy { it.name.lowercase() }
        val kaprao = KruaSeedCatalog.popularRecipes().first { it.id == "th_kaprao_pork" }
        val omelette = KruaSeedCatalog.popularRecipes().first { it.id == "th_pork_omelette" }

        val b1 = ChefMathEngine.scaleRecipe(kaprao, 2, 1, pricesMap)
        val b2 = ChefMathEngine.scaleRecipe(omelette, 2, 1, pricesMap)

        val list1 = ChefMathEngine.mergeIntoShoppingList(emptyList(), b1)
        val list2 = ChefMathEngine.mergeIntoShoppingList(list1, b2)

        // Minced pork: 250g + 120g = 370g combined cleanly!
        val combinedPork = list2.first { it.name == "หมูสับ" }
        assertEquals(370.0, combinedPork.neededAmount, 0.1)
        assertTrue(combinedPork.sourceRecipes.contains(kaprao.title))
        assertTrue(combinedPork.sourceRecipes.contains(omelette.title))
    }

    @Test
    fun kitchenFractionFormattingProducesFriendlyThaiUnits() {
        assertEquals("½ ช้อนโต๊ะ", KruaFormat.formatQty(0.5, "ช้อนโต๊ะ"))
        assertEquals("1½ ช้อนโต๊ะ", KruaFormat.formatQty(1.5, "ช้อนโต๊ะ"))
        assertEquals("¼ ช้อนชา", KruaFormat.formatQty(0.25, "ช้อนชา"))
        assertEquals("250 กรัม", KruaFormat.formatQty(248.0, "กรัม"))
    }

    @Test
    fun all42RecipesHaveRealisticThaiHomeCookingCosts() {
        val recipes = KruaSeedCatalog.popularRecipes()
        val pricesMap = KruaSeedCatalog.defaultMarketPrices().associateBy { it.name.lowercase() }

        recipes.forEach { r ->
            val breakdown = ChefMathEngine.scaleRecipe(r, people = r.baseServings, meals = 1, pricesMap = pricesMap)
            assertTrue(
                "Unrealistic low cost for ${r.title}: ${breakdown.costPerServingThb}",
                breakdown.costPerServingThb >= 12.0
            )
            assertTrue(
                "Unrealistic high cost for ${r.title}: ${breakdown.costPerServingThb}",
                breakdown.costPerServingThb <= 250.0
            )
        }

        // Specifically verify Thai Green Curry Chicken (~40-60 THB/serving, not 3,000+!)
        val greenCurry = recipes.first { it.id == "th_green_curry" }
        val gcBreakdown = ChefMathEngine.scaleRecipe(greenCurry, people = 3, meals = 1, pricesMap = pricesMap)
        assertTrue(
            "Green curry per-serving cost should be ~30-80 THB, got ${gcBreakdown.costPerServingThb}",
            gcBreakdown.costPerServingThb in 25.0..85.0
        )
    }

    @Test
    fun kitchenUnitConverterAndMacrosAndFridgeExpiryWork() {
        // 1 tbsp = 3 tsp = 15 ml
        assertEquals(3.0, ChefMathEngine.convertKitchenUnit(1.0, "ช้อนโต๊ะ", "ช้อนชา"), 0.01)
        assertEquals(15.0, ChefMathEngine.convertKitchenUnit(1.0, "ช้อนโต๊ะ", "มล."), 0.01)
        assertEquals(100.0, ChefMathEngine.convertKitchenUnit(1.0, "ขีด", "กรัม"), 0.01)
        // Oven temperature 180°C -> 356°F
        assertEquals(356.0, ChefMathEngine.convertKitchenUnit(180.0, "°C", "°F"), 0.1)
        assertEquals(180.0, ChefMathEngine.convertKitchenUnit(356.0, "°F", "°C"), 0.1)

        // Macros auto-estimate for built-in recipes
        val kaprao = KruaSeedCatalog.popularRecipes().first { it.id == "th_kaprao_pork" }
        val macros = kaprao.effectiveMacros()
        assertTrue(macros.proteinG > 15)
        assertTrue(macros.carbsG > 15)
        assertTrue(macros.fatG > 10)
        assertTrue(macros.sodiumMg > 300)

        // Fridge expiry countdown
        val now = 1_700_000_000_000L
        val item = FridgeItem("f1", "อกไก่", 500.0, "กรัม", MarketZone.MEAT_SEAFOOD, now + 3 * 86_400_000L)
        assertEquals(3, item.daysUntilExpiry(now))
    }

    @Test
    fun linkExtractorParsesYoutubeIdsCaptionsAndMetaTagsAccurately() {
        assertEquals("noQTuNaSItI", com.kruaai.app.ai.GeminiChefEngine.extractYouTubeVideoId("https://www.youtube.com/watch?v=noQTuNaSItI&t=12s"))
        assertEquals("noQTuNaSItI", com.kruaai.app.ai.GeminiChefEngine.extractYouTubeVideoId("https://youtu.be/noQTuNaSItI?si=abc"))
        assertEquals("noQTuNaSItI", com.kruaai.app.ai.GeminiChefEngine.extractYouTubeVideoId("https://youtube.com/shorts/noQTuNaSItI"))
        assertNull(com.kruaai.app.ai.GeminiChefEngine.extractYouTubeVideoId("https://www.wongnai.com/recipes/test"))

        val xml = """<timedtext format="3"><body><p t="0">ใส่หมูสับ 200 กรัม</p><p t="1000"><s>น้ำปลา</s> <s>1 ช้อนโต๊ะ</s></p><p t="2000">[Music]</p></body></timedtext>"""
        val transcript = com.kruaai.app.ai.GeminiChefEngine.parseTimedTextXml(xml)
        assertTrue(transcript.contains("ใส่หมูสับ 200 กรัม"))
        assertTrue(transcript.contains("น้ำปลา"))
        assertFalse(transcript.contains("[Music]"))

        val htmlReversedMeta = """<meta content="สูตรกะเพราหมูสับพริกแห้ง" property="og:description">"""
        assertEquals("สูตรกะเพราหมูสับพริกแห้ง", com.kruaai.app.ai.GeminiChefEngine.extractMetaTag(htmlReversedMeta, "og:description"))
    }

    @Test
    fun githubUpdaterVersionComparisonWorks() {
        assertTrue(KruaGitHubUpdater.isNewerVersion("1.0.0", "1.0.1"))
        assertTrue(KruaGitHubUpdater.isNewerVersion("1.0.0", "1.1.0"))
        assertTrue(KruaGitHubUpdater.isNewerVersion("1.2.3", "2.0.0"))
        assertFalse(KruaGitHubUpdater.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(KruaGitHubUpdater.isNewerVersion("1.2.0", "1.1.9"))
    }
}
