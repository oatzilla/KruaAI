package com.kruaai.app.data.repo

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.kruaai.app.data.db.KruaDbHelper
import com.kruaai.app.data.model.*
import com.kruaai.app.data.seed.KruaSeedCatalog
import com.kruaai.app.engine.ChefMathEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max

class KruaRepository(
    private val context: Context,
    private val dbHelper: KruaDbHelper
) {
    private val _snapshot = MutableStateFlow(KruaSnapshot())
    val snapshot: StateFlow<KruaSnapshot> = _snapshot.asStateFlow()

    private val prefs = context.getSharedPreferences("kruaai_prefs", Context.MODE_PRIVATE)

    suspend fun initializeAndSeed() = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val recipeCount = db.rawQuery("SELECT COUNT(*) FROM recipes", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        val priceCount = db.rawQuery("SELECT COUNT(*) FROM ingredient_prices", null).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        if (priceCount == 0) {
            db.beginTransaction()
            try {
                KruaSeedCatalog.defaultMarketPrices().forEach { item ->
                    db.insertWithOnConflict(
                        "ingredient_prices",
                        null,
                        priceToCv(item),
                        android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } else {
            // Fix legacy v1.0.x coconut milk ref_unit bug on existing installs
            val fixCv = ContentValues().apply { put("ref_unit", "กล่อง") }
            db.update("ingredient_prices", fixCv, "name = ? AND ref_unit = ?", arrayOf("กะทิกล่อง", "มล."))
        }
        if (recipeCount == 0) {
            db.beginTransaction()
            try {
                KruaSeedCatalog.popularRecipes().forEach { recipe ->
                    db.insertWithOnConflict(
                        "recipes",
                        null,
                        recipeToCv(recipe),
                        android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } else {
            // Upgrade existing installs so every built-in recipe immediately gets its exact 1-to-1 photoKey
            db.beginTransaction()
            try {
                KruaSeedCatalog.popularRecipes().forEach { recipe ->
                    val cv = ContentValues().apply { put("photo_key", recipe.photoKey) }
                    db.update("recipes", cv, "id = ? AND source = 'BUILTIN'", arrayOf(recipe.id))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        refreshSnapshotLocked()
    }

    suspend fun refreshSnapshot() = withContext(Dispatchers.IO) {
        refreshSnapshotLocked()
    }

    private fun refreshSnapshotLocked() {
        val db = dbHelper.readableDatabase
        val recipes = readAllRecipes(db)
        val prices = readAllPrices(db)
        val shopping = readAllShopping(db)
        val cookLogs = readAllCookLogs(db)
        val mealPlans = readAllMealPlans(db)
        val fridgeItems = readAllFridgeItems(db)
        _snapshot.value = KruaSnapshot(
            recipes = recipes,
            prices = prices,
            shopping = shopping,
            cookLogs = cookLogs,
            mealPlans = mealPlans,
            fridgeItems = fridgeItems
        )
    }

    // ---- Preferences ----

    fun getGeminiApiKey(): String = prefs.getString("gemini_api_key", "")?.trim() ?: ""
    fun setGeminiApiKey(key: String) {
        prefs.edit().putString("gemini_api_key", key.trim()).apply()
    }

    fun getThemeMode(): String = prefs.getString("theme_mode", "system") ?: "system"
    fun setThemeMode(mode: String) {
        prefs.edit().putString("theme_mode", mode).apply()
    }

    fun getDefaultPeople(): Int = prefs.getInt("default_people", 2).coerceIn(1, 20)
    fun setDefaultPeople(people: Int) {
        prefs.edit().putInt("default_people", people.coerceIn(1, 20)).apply()
    }

    // ---- Recipes CRUD ----

    suspend fun upsertRecipe(recipe: Recipe) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val stamped = recipe.copy(updatedAt = System.currentTimeMillis())
        db.insertWithOnConflict(
            "recipes",
            null,
            recipeToCv(stamped),
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
        )
        refreshSnapshotLocked()
    }

    suspend fun toggleFavorite(recipeId: String) = withContext(Dispatchers.IO) {
        val current = _snapshot.value.recipes.find { it.id == recipeId } ?: return@withContext
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply {
            put("is_favorite", if (current.isFavorite) 0 else 1)
            put("updated_at", System.currentTimeMillis())
        }
        db.update("recipes", cv, "id = ?", arrayOf(recipeId))
        refreshSnapshotLocked()
    }

    suspend fun updateRecipeCustomPhoto(recipeId: String, photoPath: String?) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply {
            put("custom_photo_path", photoPath)
            put("updated_at", System.currentTimeMillis())
        }
        db.update("recipes", cv, "id = ?", arrayOf(recipeId))
        refreshSnapshotLocked()
    }

    suspend fun deleteRecipe(recipeId: String) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete("recipes", "id = ?", arrayOf(recipeId))
        refreshSnapshotLocked()
    }

    // ---- Cook Journal Logs ----

    suspend fun addCookLog(log: CookLog, setAsRecipePhoto: Boolean = false) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.insertWithOnConflict(
            "cook_logs",
            null,
            cookLogToCv(log),
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
        )
        if (setAsRecipePhoto && !log.photoPath.isNullOrBlank()) {
            val cv = ContentValues().apply {
                put("custom_photo_path", log.photoPath)
                put("updated_at", System.currentTimeMillis())
            }
            db.update("recipes", cv, "id = ?", arrayOf(log.recipeId))
        }
        refreshSnapshotLocked()
    }

    suspend fun deleteCookLog(logId: String) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete("cook_logs", "id = ?", arrayOf(logId))
        refreshSnapshotLocked()
    }

    // ---- Market Prices & Pantry ----

    suspend fun upsertPriceItem(item: IngredientPriceItem) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val stamped = item.copy(updatedAt = System.currentTimeMillis())
        db.insertWithOnConflict(
            "ingredient_prices",
            null,
            priceToCv(stamped),
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
        )
        // Sync pantry flag on active shopping items with matching name
        val cv = ContentValues().apply {
            put("is_pantry_available", if (stamped.inPantryNow) 1 else 0)
        }
        db.update("shopping_items", cv, "LOWER(name) = LOWER(?)", arrayOf(stamped.name))
        refreshSnapshotLocked()
    }

    suspend fun togglePantryStatus(name: String) = withContext(Dispatchers.IO) {
        val existing = _snapshot.value.prices.find { it.name.equals(name, ignoreCase = true) } ?: return@withContext
        upsertPriceItem(existing.copy(inPantryNow = !existing.inPantryNow))
    }

    // ---- Smart Shopping Checklist ----

    suspend fun addBreakdownToShopping(breakdown: ScaledRecipeBreakdown) = withContext(Dispatchers.IO) {
        val current = _snapshot.value.shopping
        val merged = ChefMathEngine.mergeIntoShoppingList(current, breakdown)
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("shopping_items", null, null)
            merged.forEach { item ->
                db.insert("shopping_items", null, shoppingToCv(item))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refreshSnapshotLocked()
    }

    suspend fun addManualShoppingItem(
        name: String,
        amount: Double,
        unit: String,
        zone: MarketZone,
        estimatedPriceThb: Double
    ) = withContext(Dispatchers.IO) {
        val item = ShoppingItem(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            marketZone = zone,
            neededAmount = amount.coerceAtLeast(0.25),
            unit = unit.trim().ifBlank { "ชิ้น" },
            estimatedPriceThb = estimatedPriceThb.coerceAtLeast(0.0),
            sourceRecipes = "เพิ่มเอง",
            isPantryAvailable = false,
            isChecked = false
        )
        val db = dbHelper.writableDatabase
        db.insert("shopping_items", null, shoppingToCv(item))
        refreshSnapshotLocked()
    }

    suspend fun toggleShoppingChecked(itemId: String) = withContext(Dispatchers.IO) {
        val item = _snapshot.value.shopping.find { it.id == itemId } ?: return@withContext
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply {
            put("is_checked", if (item.isChecked) 0 else 1)
            put("updated_at", System.currentTimeMillis())
        }
        db.update("shopping_items", cv, "id = ?", arrayOf(itemId))
        refreshSnapshotLocked()
    }

    suspend fun updateShoppingActualPrice(itemId: String, actualPriceThb: Double?) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val cv = ContentValues().apply {
            if (actualPriceThb == null) putNull("actual_price_thb") else put("actual_price_thb", actualPriceThb)
            put("is_checked", 1)
            put("updated_at", System.currentTimeMillis())
        }
        db.update("shopping_items", cv, "id = ?", arrayOf(itemId))
        refreshSnapshotLocked()
    }

    suspend fun deleteShoppingItem(itemId: String) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete("shopping_items", "id = ?", arrayOf(itemId))
        refreshSnapshotLocked()
    }

    suspend fun clearCheckedShoppingItems() = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete("shopping_items", "is_checked = 1", null)
        refreshSnapshotLocked()
    }

    suspend fun clearAllShoppingItems() = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete("shopping_items", null, null)
        refreshSnapshotLocked()
    }

    /**
     * Generates a clean, well-formatted Thai market checklist ready to share to LINE or Notes.
     */
    fun buildLineShareChecklistText(): String {
        val items = _snapshot.value.shopping.filter { !it.isChecked }
        if (items.isEmpty()) return "🛒 โพยจ่ายตลาด KruaAI ว่างอยู่ครับ"
        val toBuy = items.filter { !it.isPantryAvailable }
        val inPantry = items.filter { it.isPantryAvailable }
        val totalEst = toBuy.sumOf { it.actualPriceThb ?: it.estimatedPriceThb }

        val sb = StringBuilder()
        sb.appendLine("🛒 โพยจ่ายตลาด — KruaAI ครัวเอไอ")
        sb.appendLine("งบประมาณของต้องซื้อ: ${KruaFormat.formatThb(totalEst)}")
        sb.appendLine("━━━━━━━━━━━━━━")
        MarketZone.entries.sortedBy { it.sortOrder }.forEach { zone ->
            val zoneItems = toBuy.filter { it.marketZone == zone }
            if (zoneItems.isNotEmpty()) {
                sb.appendLine()
                sb.appendLine("${zone.emoji} ${zone.labelTh}")
                zoneItems.forEach { item ->
                    val price = item.actualPriceThb ?: item.estimatedPriceThb
                    val priceTxt = if (price > 0) " (~${KruaFormat.formatThb(price)})" else ""
                    sb.appendLine("  ☐ ${item.name} ${KruaFormat.formatQty(item.neededAmount, item.unit)}$priceTxt")
                }
            }
        }
        if (inPantry.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("🏠 ของที่มีติดครัวแล้ว (เช็กก่อนซื้อ):")
            inPantry.forEach { item ->
                sb.appendLine("  ✓ ${item.name} (${KruaFormat.formatQty(item.neededAmount, item.unit)})")
            }
        }
        return sb.toString().trim()
    }

    // ---- Weekly Meal Planner ----

    suspend fun upsertMealPlan(entry: MealPlanEntry) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.insertWithOnConflict(
            "meal_plans",
            null,
            mealPlanToCv(entry.copy(updatedAt = System.currentTimeMillis())),
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
        )
        refreshSnapshotLocked()
    }

    suspend fun replaceWeeklyMealPlan(entries: List<MealPlanEntry>) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("meal_plans", null, null)
            entries.forEach { entry ->
                db.insert("meal_plans", null, mealPlanToCv(entry))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refreshSnapshotLocked()
    }

    suspend fun deleteMealPlan(id: String) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete("meal_plans", "id = ?", arrayOf(id))
        refreshSnapshotLocked()
    }

    suspend fun clearMealPlans() = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete("meal_plans", null, null)
        refreshSnapshotLocked()
    }

    suspend fun sendWeeklyPlanToShoppingList(): Int = withContext(Dispatchers.IO) {
        val snap = _snapshot.value
        if (snap.mealPlans.isEmpty()) return@withContext 0
        val recipesById = snap.recipes.associateBy { it.id }
        val pricesMap = snap.prices.associateBy { it.name.lowercase() }
        var merged = snap.shopping
        var addedRecipes = 0
        snap.mealPlans.forEach { entry ->
            val recipe = recipesById[entry.recipeId]
            if (recipe != null) {
                val breakdown = ChefMathEngine.scaleRecipe(recipe, entry.servings, 1, pricesMap)
                merged = ChefMathEngine.mergeIntoShoppingList(merged, breakdown)
                addedRecipes++
            }
        }
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("shopping_items", null, null)
            merged.forEach { db.insert("shopping_items", null, shoppingToCv(it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        refreshSnapshotLocked()
        addedRecipes
    }

    // ---- Smart Fridge & Expiry Tracker ----

    suspend fun upsertFridgeItem(item: FridgeItem) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.insertWithOnConflict(
            "fridge_items",
            null,
            fridgeToCv(item.copy(updatedAt = System.currentTimeMillis())),
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
        )
        refreshSnapshotLocked()
    }

    suspend fun deleteFridgeItem(id: String) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete("fridge_items", "id = ?", arrayOf(id))
        refreshSnapshotLocked()
    }

    // ---- Full JSON Backup & Restore ----

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val snap = _snapshot.value
        val root = JSONObject().apply {
            put("app", "KruaAI")
            put("schemaVersion", 2)
            put("exportedAt", System.currentTimeMillis())
        }
        val recArr = JSONArray()
        snap.recipes.forEach { r ->
            recArr.put(JSONObject().apply {
                put("id", r.id)
                put("title", r.title)
                put("subtitle", r.subtitle)
                put("cuisine", r.cuisine.name)
                put("category", r.category.name)
                put("baseServings", r.baseServings)
                put("prepMinutes", r.prepMinutes)
                put("cookMinutes", r.cookMinutes)
                put("spiceLevel", r.spiceLevel)
                put("calories", r.caloriesPerServing)
                put("proteinG", r.proteinG)
                put("carbsG", r.carbsG)
                put("fatG", r.fatG)
                put("sodiumMg", r.sodiumMg)
                put("source", r.source.name)
                put("sourceUrl", r.sourceUrl)
                put("isFavorite", r.isFavorite)
                put("photoKey", r.photoKey)
                put("chefTips", r.chefTips)
                put("ingredients", JSONArray(serializeIngredients(r.ingredients)))
                put("steps", JSONArray(serializeSteps(r.steps)))
            })
        }
        root.put("recipes", recArr)

        val logArr = JSONArray()
        snap.cookLogs.forEach { l ->
            logArr.put(JSONObject().apply {
                put("id", l.id)
                put("recipeId", l.recipeId)
                put("recipeTitle", l.recipeTitle)
                put("cookedAt", l.cookedAt)
                put("servingsMade", l.servingsMade)
                put("rating", l.rating)
                if (l.actualCostThb != null) put("actualCostThb", l.actualCostThb)
                put("tasteNotes", l.tasteNotes)
                put("adjustmentNotes", l.adjustmentNotes)
            })
        }
        root.put("cookLogs", logArr)

        val planArr = JSONArray()
        snap.mealPlans.forEach { m ->
            planArr.put(JSONObject().apply {
                put("id", m.id)
                put("dayOfWeek", m.dayOfWeek)
                put("mealSlot", m.mealSlot.name)
                put("recipeId", m.recipeId)
                put("recipeTitle", m.recipeTitle)
                put("servings", m.servings)
                put("notes", m.notes)
            })
        }
        root.put("mealPlans", planArr)

        val fridgeArr = JSONArray()
        snap.fridgeItems.forEach { f ->
            fridgeArr.put(JSONObject().apply {
                put("id", f.id)
                put("name", f.name)
                put("quantity", f.quantity)
                put("unit", f.unit)
                put("marketZone", f.marketZone.name)
                put("expiresAt", f.expiresAt)
                put("notes", f.notes)
            })
        }
        root.put("fridgeItems", fridgeArr)
        root.toString(2)
    }

    suspend fun importBackupJson(rawJson: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject(rawJson)
            if (root.optString("app") != "KruaAI") error("ไฟล์นี้ไม่ใช่ไฟล์สำรองข้อมูลของ KruaAI")
            val db = dbHelper.writableDatabase
            var recCount = 0
            var logCount = 0
            var planCount = 0
            var fridgeCount = 0

            db.beginTransaction()
            try {
                val recArr = root.optJSONArray("recipes") ?: JSONArray()
                for (i in 0 until recArr.length()) {
                    val o = recArr.getJSONObject(i)
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val rec = Recipe(
                        id = id,
                        title = o.optString("title", "เมนูนำเข้า"),
                        subtitle = o.optString("subtitle", ""),
                        cuisine = runCatching { CuisineType.valueOf(o.optString("cuisine")) }.getOrDefault(CuisineType.THAI),
                        category = runCatching { DishCategory.valueOf(o.optString("category")) }.getOrDefault(DishCategory.STIR_FRY),
                        baseServings = o.optInt("baseServings", 2),
                        prepMinutes = o.optInt("prepMinutes", 10),
                        cookMinutes = o.optInt("cookMinutes", 15),
                        spiceLevel = o.optInt("spiceLevel", 1),
                        caloriesPerServing = o.optInt("calories", 450),
                        proteinG = o.optInt("proteinG", 0),
                        carbsG = o.optInt("carbsG", 0),
                        fatG = o.optInt("fatG", 0),
                        sodiumMg = o.optInt("sodiumMg", 0),
                        source = runCatching { RecipeSource.valueOf(o.optString("source")) }.getOrDefault(RecipeSource.USER_CUSTOM),
                        sourceUrl = o.optString("sourceUrl", ""),
                        isFavorite = o.optBoolean("isFavorite", false),
                        photoKey = o.optString("photoKey", "dish_thai_stirfry"),
                        chefTips = o.optString("chefTips", ""),
                        ingredients = parseIngredientsJson(id, o.optJSONArray("ingredients")?.toString() ?: "[]"),
                        steps = parseStepsJson(o.optJSONArray("steps")?.toString() ?: "[]")
                    )
                    db.insertWithOnConflict("recipes", null, recipeToCv(rec), android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                    recCount++
                }

                val logArr = root.optJSONArray("cookLogs") ?: JSONArray()
                for (i in 0 until logArr.length()) {
                    val o = logArr.getJSONObject(i)
                    val log = CookLog(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        recipeId = o.optString("recipeId", ""),
                        recipeTitle = o.optString("recipeTitle", ""),
                        cookedAt = o.optLong("cookedAt", System.currentTimeMillis()),
                        servingsMade = o.optInt("servingsMade", 2),
                        rating = o.optInt("rating", 5),
                        actualCostThb = if (o.has("actualCostThb")) o.optDouble("actualCostThb") else null,
                        tasteNotes = o.optString("tasteNotes", ""),
                        adjustmentNotes = o.optString("adjustmentNotes", "")
                    )
                    db.insertWithOnConflict("cook_logs", null, cookLogToCv(log), android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                    logCount++
                }

                val planArr = root.optJSONArray("mealPlans") ?: JSONArray()
                for (i in 0 until planArr.length()) {
                    val o = planArr.getJSONObject(i)
                    val entry = MealPlanEntry(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        dayOfWeek = o.optInt("dayOfWeek", 1).coerceIn(1, 7),
                        mealSlot = runCatching { MealSlot.valueOf(o.optString("mealSlot")) }.getOrDefault(MealSlot.DINNER),
                        recipeId = o.optString("recipeId", ""),
                        recipeTitle = o.optString("recipeTitle", ""),
                        servings = o.optInt("servings", 2),
                        notes = o.optString("notes", "")
                    )
                    db.insertWithOnConflict("meal_plans", null, mealPlanToCv(entry), android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                    planCount++
                }

                val fridgeArr = root.optJSONArray("fridgeItems") ?: JSONArray()
                for (i in 0 until fridgeArr.length()) {
                    val o = fridgeArr.getJSONObject(i)
                    val item = FridgeItem(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        name = o.optString("name", ""),
                        quantity = o.optDouble("quantity", 1.0),
                        unit = o.optString("unit", "แพ็ค"),
                        marketZone = runCatching { MarketZone.valueOf(o.optString("marketZone")) }.getOrDefault(MarketZone.VEG_HERB),
                        expiresAt = o.optLong("expiresAt", System.currentTimeMillis() + 3 * 86_400_000L),
                        notes = o.optString("notes", "")
                    )
                    db.insertWithOnConflict("fridge_items", null, fridgeToCv(item), android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                    fridgeCount++
                }

                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            refreshSnapshotLocked()
            "กู้คืนสำเร็จ: $recCount สูตร, $logCount บันทึกทำจริง, $planCount ตารางอาหาร, $fridgeCount ของในตู้เย็น"
        }
    }

    // ---- Dish & Fridge Photo Persistence ----

    suspend fun saveCompressedPhotoFromUri(uri: Uri, prefix: String = "dish"): String? = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
            val maxDim = max(opts.outWidth, opts.outHeight).coerceAtLeast(1)
            val sample = (maxDim / 1080).coerceAtLeast(1)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return@runCatching null
            val dir = File(context.filesDir, "dishes").apply { mkdirs() }
            val outFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 84, fos)
            }
            bmp.recycle()
            outFile.absolutePath
        }.getOrNull()
    }

    // ---- SQLite Readers & Converters ----

    private fun readAllRecipes(db: android.database.sqlite.SQLiteDatabase): List<Recipe> {
        val list = mutableListOf<Recipe>()
        db.rawQuery("SELECT * FROM recipes ORDER BY is_favorite DESC, updated_at DESC, title ASC", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(c.getColumnIndexOrThrow("id"))
                list += Recipe(
                    id = id,
                    title = c.getString(c.getColumnIndexOrThrow("title")),
                    subtitle = c.getString(c.getColumnIndexOrThrow("subtitle")),
                    cuisine = runCatching { CuisineType.valueOf(c.getString(c.getColumnIndexOrThrow("cuisine"))) }.getOrDefault(CuisineType.THAI),
                    category = runCatching { DishCategory.valueOf(c.getString(c.getColumnIndexOrThrow("category"))) }.getOrDefault(DishCategory.STIR_FRY),
                    baseServings = c.getInt(c.getColumnIndexOrThrow("base_servings")),
                    prepMinutes = c.getInt(c.getColumnIndexOrThrow("prep_minutes")),
                    cookMinutes = c.getInt(c.getColumnIndexOrThrow("cook_minutes")),
                    spiceLevel = c.getInt(c.getColumnIndexOrThrow("spice_level")),
                    caloriesPerServing = c.getInt(c.getColumnIndexOrThrow("calories")),
                    proteinG = c.getColumnIndex("protein_g").let { if (it >= 0) c.getInt(it) else 0 },
                    carbsG = c.getColumnIndex("carbs_g").let { if (it >= 0) c.getInt(it) else 0 },
                    fatG = c.getColumnIndex("fat_g").let { if (it >= 0) c.getInt(it) else 0 },
                    sodiumMg = c.getColumnIndex("sodium_mg").let { if (it >= 0) c.getInt(it) else 0 },
                    source = runCatching { RecipeSource.valueOf(c.getString(c.getColumnIndexOrThrow("source"))) }.getOrDefault(RecipeSource.BUILTIN),
                    sourceUrl = c.getColumnIndex("source_url").let { if (it >= 0) c.getString(it).orEmpty() else "" },
                    isFavorite = c.getInt(c.getColumnIndexOrThrow("is_favorite")) == 1,
                    photoKey = c.getString(c.getColumnIndexOrThrow("photo_key")),
                    customPhotoPath = c.getString(c.getColumnIndexOrThrow("custom_photo_path")),
                    chefTips = c.getString(c.getColumnIndexOrThrow("chef_tips")),
                    ingredients = parseIngredientsJson(id, c.getString(c.getColumnIndexOrThrow("ingredients_json"))),
                    steps = parseStepsJson(c.getString(c.getColumnIndexOrThrow("steps_json"))),
                    createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
            }
        }
        return list
    }

    private fun readAllPrices(db: android.database.sqlite.SQLiteDatabase): List<IngredientPriceItem> {
        val list = mutableListOf<IngredientPriceItem>()
        db.rawQuery("SELECT * FROM ingredient_prices ORDER BY name ASC", null).use { c ->
            while (c.moveToNext()) {
                list += IngredientPriceItem(
                    name = c.getString(c.getColumnIndexOrThrow("name")),
                    marketZone = runCatching { MarketZone.valueOf(c.getString(c.getColumnIndexOrThrow("market_zone"))) }.getOrDefault(MarketZone.VEG_HERB),
                    refUnit = c.getString(c.getColumnIndexOrThrow("ref_unit")),
                    gramsPerRefUnit = c.getDouble(c.getColumnIndexOrThrow("grams_per_ref")),
                    refPriceThb = c.getDouble(c.getColumnIndexOrThrow("ref_price_thb")),
                    isPantryStaple = c.getInt(c.getColumnIndexOrThrow("is_pantry_staple")) == 1,
                    inPantryNow = c.getInt(c.getColumnIndexOrThrow("in_pantry_now")) == 1,
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
            }
        }
        return list.sortedWith(compareBy<IngredientPriceItem> { it.marketZone.sortOrder }.thenBy { it.name })
    }

    private fun readAllShopping(db: android.database.sqlite.SQLiteDatabase): List<ShoppingItem> {
        val list = mutableListOf<ShoppingItem>()
        db.rawQuery("SELECT * FROM shopping_items", null).use { c ->
            val actualIdx = c.getColumnIndexOrThrow("actual_price_thb")
            while (c.moveToNext()) {
                list += ShoppingItem(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    name = c.getString(c.getColumnIndexOrThrow("name")),
                    marketZone = runCatching { MarketZone.valueOf(c.getString(c.getColumnIndexOrThrow("market_zone"))) }.getOrDefault(MarketZone.VEG_HERB),
                    neededAmount = c.getDouble(c.getColumnIndexOrThrow("needed_amount")),
                    unit = c.getString(c.getColumnIndexOrThrow("unit")),
                    estimatedPriceThb = c.getDouble(c.getColumnIndexOrThrow("estimated_price_thb")),
                    actualPriceThb = if (c.isNull(actualIdx)) null else c.getDouble(actualIdx),
                    sourceRecipes = c.getString(c.getColumnIndexOrThrow("source_recipes")),
                    isPantryAvailable = c.getInt(c.getColumnIndexOrThrow("is_pantry_available")) == 1,
                    isChecked = c.getInt(c.getColumnIndexOrThrow("is_checked")) == 1,
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
            }
        }
        return list.sortedWith(
            compareBy<ShoppingItem> { it.isChecked }
                .thenBy { it.isPantryAvailable }
                .thenBy { it.marketZone.sortOrder }
                .thenBy { it.name }
        )
    }

    private fun readAllCookLogs(db: android.database.sqlite.SQLiteDatabase): List<CookLog> {
        val list = mutableListOf<CookLog>()
        db.rawQuery("SELECT * FROM cook_logs ORDER BY cooked_at DESC", null).use { c ->
            val costIdx = c.getColumnIndexOrThrow("actual_cost_thb")
            while (c.moveToNext()) {
                list += CookLog(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    recipeId = c.getString(c.getColumnIndexOrThrow("recipe_id")),
                    recipeTitle = c.getString(c.getColumnIndexOrThrow("recipe_title")),
                    cookedAt = c.getLong(c.getColumnIndexOrThrow("cooked_at")),
                    servingsMade = c.getInt(c.getColumnIndexOrThrow("servings_made")),
                    rating = c.getInt(c.getColumnIndexOrThrow("rating")),
                    actualCostThb = if (c.isNull(costIdx)) null else c.getDouble(costIdx),
                    photoPath = c.getString(c.getColumnIndexOrThrow("photo_path")),
                    tasteNotes = c.getString(c.getColumnIndexOrThrow("taste_notes")),
                    adjustmentNotes = c.getString(c.getColumnIndexOrThrow("adjustment_notes"))
                )
            }
        }
        return list
    }

    private fun readAllMealPlans(db: android.database.sqlite.SQLiteDatabase): List<MealPlanEntry> {
        val list = mutableListOf<MealPlanEntry>()
        db.rawQuery("SELECT * FROM meal_plans ORDER BY day_of_week ASC", null).use { c ->
            while (c.moveToNext()) {
                list += MealPlanEntry(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    dayOfWeek = c.getInt(c.getColumnIndexOrThrow("day_of_week")),
                    mealSlot = runCatching { MealSlot.valueOf(c.getString(c.getColumnIndexOrThrow("meal_slot"))) }.getOrDefault(MealSlot.DINNER),
                    recipeId = c.getString(c.getColumnIndexOrThrow("recipe_id")),
                    recipeTitle = c.getString(c.getColumnIndexOrThrow("recipe_title")),
                    servings = c.getInt(c.getColumnIndexOrThrow("servings")),
                    notes = c.getString(c.getColumnIndexOrThrow("notes")),
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
            }
        }
        return list.sortedWith(compareBy<MealPlanEntry> { it.dayOfWeek }.thenBy { it.mealSlot.sortOrder })
    }

    private fun readAllFridgeItems(db: android.database.sqlite.SQLiteDatabase): List<FridgeItem> {
        val list = mutableListOf<FridgeItem>()
        db.rawQuery("SELECT * FROM fridge_items ORDER BY expires_at ASC", null).use { c ->
            while (c.moveToNext()) {
                list += FridgeItem(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    name = c.getString(c.getColumnIndexOrThrow("name")),
                    quantity = c.getDouble(c.getColumnIndexOrThrow("quantity")),
                    unit = c.getString(c.getColumnIndexOrThrow("unit")),
                    marketZone = runCatching { MarketZone.valueOf(c.getString(c.getColumnIndexOrThrow("market_zone"))) }.getOrDefault(MarketZone.VEG_HERB),
                    expiresAt = c.getLong(c.getColumnIndexOrThrow("expires_at")),
                    notes = c.getString(c.getColumnIndexOrThrow("notes")),
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
            }
        }
        return list
    }

    private fun mealPlanToCv(m: MealPlanEntry) = ContentValues().apply {
        put("id", m.id)
        put("day_of_week", m.dayOfWeek)
        put("meal_slot", m.mealSlot.name)
        put("recipe_id", m.recipeId)
        put("recipe_title", m.recipeTitle)
        put("servings", m.servings)
        put("notes", m.notes)
        put("updated_at", m.updatedAt)
    }

    private fun fridgeToCv(f: FridgeItem) = ContentValues().apply {
        put("id", f.id)
        put("name", f.name)
        put("quantity", f.quantity)
        put("unit", f.unit)
        put("market_zone", f.marketZone.name)
        put("expires_at", f.expiresAt)
        put("notes", f.notes)
        put("updated_at", f.updatedAt)
    }

    private fun recipeToCv(r: Recipe) = ContentValues().apply {
        put("id", r.id)
        put("title", r.title)
        put("subtitle", r.subtitle)
        put("cuisine", r.cuisine.name)
        put("category", r.category.name)
        put("base_servings", r.baseServings)
        put("prep_minutes", r.prepMinutes)
        put("cook_minutes", r.cookMinutes)
        put("spice_level", r.spiceLevel)
        put("calories", r.caloriesPerServing)
        put("protein_g", r.proteinG)
        put("carbs_g", r.carbsG)
        put("fat_g", r.fatG)
        put("sodium_mg", r.sodiumMg)
        put("source", r.source.name)
        put("source_url", r.sourceUrl)
        put("is_favorite", if (r.isFavorite) 1 else 0)
        put("photo_key", r.photoKey)
        put("custom_photo_path", r.customPhotoPath)
        put("chef_tips", r.chefTips)
        put("ingredients_json", serializeIngredients(r.ingredients))
        put("steps_json", serializeSteps(r.steps))
        put("created_at", r.createdAt)
        put("updated_at", r.updatedAt)
    }

    private fun priceToCv(p: IngredientPriceItem) = ContentValues().apply {
        put("name", p.name)
        put("market_zone", p.marketZone.name)
        put("ref_unit", p.refUnit)
        put("grams_per_ref", p.gramsPerRefUnit)
        put("ref_price_thb", p.refPriceThb)
        put("is_pantry_staple", if (p.isPantryStaple) 1 else 0)
        put("in_pantry_now", if (p.inPantryNow) 1 else 0)
        put("updated_at", p.updatedAt)
    }

    private fun shoppingToCv(s: ShoppingItem) = ContentValues().apply {
        put("id", s.id)
        put("name", s.name)
        put("market_zone", s.marketZone.name)
        put("needed_amount", s.neededAmount)
        put("unit", s.unit)
        put("estimated_price_thb", s.estimatedPriceThb)
        if (s.actualPriceThb == null) putNull("actual_price_thb") else put("actual_price_thb", s.actualPriceThb)
        put("source_recipes", s.sourceRecipes)
        put("is_pantry_available", if (s.isPantryAvailable) 1 else 0)
        put("is_checked", if (s.isChecked) 1 else 0)
        put("updated_at", s.updatedAt)
    }

    private fun cookLogToCv(log: CookLog) = ContentValues().apply {
        put("id", log.id)
        put("recipe_id", log.recipeId)
        put("recipe_title", log.recipeTitle)
        put("cooked_at", log.cookedAt)
        put("servings_made", log.servingsMade)
        put("rating", log.rating)
        if (log.actualCostThb == null) putNull("actual_cost_thb") else put("actual_cost_thb", log.actualCostThb)
        put("photo_path", log.photoPath)
        put("taste_notes", log.tasteNotes)
        put("adjustment_notes", log.adjustmentNotes)
    }

    private fun serializeIngredients(list: List<RecipeIngredient>): String {
        val arr = JSONArray()
        list.forEach { ing ->
            arr.put(JSONObject().apply {
                put("id", ing.id)
                put("name", ing.name)
                put("amount", ing.amount)
                put("unit", ing.unit)
                put("section", ing.section.name)
                put("marketZone", ing.marketZone.name)
                put("scaleMode", ing.scaleMode.name)
                put("isOptional", ing.isOptional)
            })
        }
        return arr.toString()
    }

    private fun parseIngredientsJson(recipeId: String, json: String): List<RecipeIngredient> = runCatching {
        val arr = JSONArray(json)
        List(arr.length()) { idx ->
            val o = arr.getJSONObject(idx)
            RecipeIngredient(
                id = o.optString("id", "${recipeId}_ing_$idx"),
                recipeId = recipeId,
                name = o.optString("name", ""),
                amount = o.optDouble("amount", 0.0),
                unit = o.optString("unit", "กรัม"),
                section = runCatching { IngredientSection.valueOf(o.optString("section")) }.getOrDefault(IngredientSection.MAIN),
                marketZone = runCatching { MarketZone.valueOf(o.optString("marketZone")) }.getOrDefault(MarketZone.MEAT_SEAFOOD),
                scaleMode = runCatching { ScaleMode.valueOf(o.optString("scaleMode")) }.getOrDefault(ScaleMode.LINEAR),
                isOptional = o.optBoolean("isOptional", false)
            )
        }
    }.getOrDefault(emptyList())

    private fun serializeSteps(list: List<RecipeStep>): String {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("order", s.order)
                put("instruction", s.instruction)
                put("timerSeconds", s.timerSeconds)
                put("tip", s.tip)
            })
        }
        return arr.toString()
    }

    private fun parseStepsJson(json: String): List<RecipeStep> = runCatching {
        val arr = JSONArray(json)
        List(arr.length()) { idx ->
            val o = arr.getJSONObject(idx)
            RecipeStep(
                order = o.optInt("order", idx + 1),
                instruction = o.optString("instruction", ""),
                timerSeconds = o.optInt("timerSeconds", 0),
                tip = o.optString("tip", "")
            )
        }
    }.getOrDefault(emptyList())
}
