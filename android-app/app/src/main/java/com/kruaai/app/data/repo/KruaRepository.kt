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
        _snapshot.value = KruaSnapshot(
            recipes = recipes,
            prices = prices,
            shopping = shopping,
            cookLogs = cookLogs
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
                    source = runCatching { RecipeSource.valueOf(c.getString(c.getColumnIndexOrThrow("source"))) }.getOrDefault(RecipeSource.BUILTIN),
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
        put("source", r.source.name)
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
