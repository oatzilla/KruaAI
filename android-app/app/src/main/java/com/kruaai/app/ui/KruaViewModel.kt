package com.kruaai.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kruaai.app.KruaAiApp
import com.kruaai.app.ai.AiRecipeResult
import com.kruaai.app.ai.GeminiChefEngine
import com.kruaai.app.ai.PantrySuggestionResult
import com.kruaai.app.data.model.*
import com.kruaai.app.updater.KruaGitHubUpdater
import com.kruaai.app.updater.KruaReleaseInfo
import com.kruaai.app.updater.UpdateCheckResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

enum class KruaTab(val labelTh: String) {
    HOME("หน้าแรก"),
    RECIPES("สูตรอาหาร"),
    AI_CHEF("AI เชฟ"),
    MARKET("จ่ายตลาด"),
    SETTINGS("ตั้งค่า")
}

data class KruaUiState(
    val activeTab: KruaTab = KruaTab.HOME,
    val aiChefSubMode: Int = 0,     // 0=ขอสูตรใหม่, 1=นำเข้าลิงก์/สแกนรูป, 2=ของในตู้เย็น
    val marketSubTab: Int = 0,      // 0=โพยตลาด, 1=ตารางสัปดาห์, 2=ตู้เย็น & ราคา
    val selectedRecipeId: String? = null,
    val editingRecipe: Recipe? = null,
    val isCreatingNewRecipe: Boolean = false,
    val cookingRecipeId: String? = null,
    val cookingPeople: Int = 2,
    val cookingMeals: Int = 1,
    val themeMode: String = "system",
    val defaultPeople: Int = 2,
    val geminiApiKey: String = "",
    val toastMessage: String? = null,

    // Share Sheet incoming URL/text & AI Chef states
    val sharedImportDraft: String = "",
    val pantryPromptPrefill: String = "",
    val aiBusy: Boolean = false,
    val aiGeneratedRecipe: Recipe? = null,
    val aiStatusText: String? = null,
    val aiExtractedPreview: String = "",
    val aiLowContentWarning: Boolean = false,
    val aiMissingKeyPrompt: Boolean = false,
    val pantrySuggestion: PantrySuggestionResult? = null,
    val pantryPhotoPath: String? = null,
    val plannerBusy: Boolean = false,

    // OTA Update states
    val updateChecking: Boolean = false,
    val availableRelease: KruaReleaseInfo? = null,
    val updateStatusMessage: String? = null,
    val downloadProgress: Float? = null
)

class KruaViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as KruaAiApp
    val repo = app.repository
    val snapshot: StateFlow<KruaSnapshot> = repo.snapshot

    private val _ui = MutableStateFlow(
        KruaUiState(
            themeMode = repo.getThemeMode(),
            defaultPeople = repo.getDefaultPeople(),
            geminiApiKey = repo.getGeminiApiKey()
        )
    )
    val ui: StateFlow<KruaUiState> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            repo.initializeAndSeed()
            checkForUpdates(silent = true)
        }
    }

    fun selectTab(tab: KruaTab) {
        _ui.value = _ui.value.copy(
            activeTab = tab,
            selectedRecipeId = null,
            cookingRecipeId = null,
            editingRecipe = null,
            isCreatingNewRecipe = false
        )
    }

    fun openAiImport(prefillText: String = "") {
        _ui.value = _ui.value.copy(
            activeTab = KruaTab.AI_CHEF,
            aiChefSubMode = 1,
            sharedImportDraft = prefillText.ifBlank { _ui.value.sharedImportDraft },
            selectedRecipeId = null,
            cookingRecipeId = null
        )
        if (prefillText.isNotBlank() && _ui.value.geminiApiKey.isNotBlank()) {
            importRecipeFromUrlOrText(prefillText)
        }
    }

    fun setAiChefSubMode(mode: Int) {
        _ui.value = _ui.value.copy(aiChefSubMode = mode.coerceIn(0, 2))
    }

    fun setMarketSubTab(tab: Int) {
        _ui.value = _ui.value.copy(marketSubTab = tab.coerceIn(0, 2))
    }

    fun openMarketSubTab(subTab: Int) {
        _ui.value = _ui.value.copy(
            activeTab = KruaTab.MARKET,
            marketSubTab = subTab.coerceIn(0, 2),
            selectedRecipeId = null,
            cookingRecipeId = null
        )
    }

    fun openCreateRecipe() {
        _ui.value = _ui.value.copy(isCreatingNewRecipe = true, editingRecipe = null)
    }

    fun openEditRecipe(recipe: Recipe) {
        _ui.value = _ui.value.copy(editingRecipe = recipe, isCreatingNewRecipe = false)
    }

    fun closeRecipeEditor() {
        _ui.value = _ui.value.copy(editingRecipe = null, isCreatingNewRecipe = false)
    }

    fun saveCustomOrEditedRecipe(recipe: Recipe) {
        viewModelScope.launch {
            repo.upsertRecipe(recipe)
            _ui.value = _ui.value.copy(
                editingRecipe = null,
                isCreatingNewRecipe = false,
                selectedRecipeId = recipe.id,
                toastMessage = "บันทึกสูตร \"${recipe.title}\" เรียบร้อย! 📝"
            )
        }
    }

    fun openRecipe(recipeId: String) {
        _ui.value = _ui.value.copy(selectedRecipeId = recipeId, cookingRecipeId = null)
    }

    fun closeRecipeDetail() {
        _ui.value = _ui.value.copy(selectedRecipeId = null)
    }

    fun startCookingMode(recipeId: String, people: Int, meals: Int) {
        _ui.value = _ui.value.copy(
            cookingRecipeId = recipeId,
            cookingPeople = people,
            cookingMeals = meals
        )
    }

    fun exitCookingMode() {
        _ui.value = _ui.value.copy(cookingRecipeId = null)
    }

    fun consumeToast() {
        _ui.value = _ui.value.copy(toastMessage = null)
    }

    fun showToast(msg: String) {
        _ui.value = _ui.value.copy(toastMessage = msg)
    }

    // ---- Settings ----

    fun saveGeminiApiKey(key: String) {
        repo.setGeminiApiKey(key)
        _ui.value = _ui.value.copy(
            geminiApiKey = key.trim(),
            aiMissingKeyPrompt = false,
            toastMessage = if (key.isBlank()) "ล้าง Gemini API Key แล้ว" else "บันทึก Gemini API Key เรียบร้อย! กำลังพร้อมใช้งาน AI เชฟ"
        )
    }

    fun testGeminiConnection(keyInput: String) {
        val clean = keyInput.trim()
        if (clean.isBlank()) {
            showToast("กรุณาวาง Gemini API Key ก่อนทดสอบครับ")
            return
        }
        repo.setGeminiApiKey(clean)
        _ui.value = _ui.value.copy(geminiApiKey = clean, aiBusy = true)
        viewModelScope.launch {
            val res = GeminiChefEngine.testConnection(clean)
            _ui.value = _ui.value.copy(aiBusy = false)
            res.onSuccess { msg -> showToast("✅ $msg") }
                .onFailure { err -> showToast("❌ เชื่อมต่อไม่สำเร็จ: ${err.message}") }
        }
    }

    fun setThemeMode(mode: String) {
        repo.setThemeMode(mode)
        _ui.value = _ui.value.copy(themeMode = mode)
    }

    fun setDefaultPeople(people: Int) {
        repo.setDefaultPeople(people)
        _ui.value = _ui.value.copy(defaultPeople = people.coerceIn(1, 20))
    }

    // ---- Recipes & Cook Journal ----

    fun toggleFavorite(recipeId: String) {
        viewModelScope.launch { repo.toggleFavorite(recipeId) }
    }

    fun deleteRecipe(recipeId: String) {
        viewModelScope.launch {
            repo.deleteRecipe(recipeId)
            _ui.value = _ui.value.copy(selectedRecipeId = null, toastMessage = "ลบสูตรอาหารแล้ว")
        }
    }

    fun saveRecipePhotoFromUri(recipeId: String, uri: Uri) {
        viewModelScope.launch {
            val path = repo.saveCompressedPhotoFromUri(uri, "recipe_$recipeId")
            if (path != null) {
                repo.updateRecipeCustomPhoto(recipeId, path)
                showToast("อัปเดตรูปหน้าตาอาหารแล้ว 📸")
            }
        }
    }

    fun recordCookLog(
        recipe: Recipe,
        servingsMade: Int,
        rating: Int,
        actualCostThb: Double?,
        photoUri: Uri?,
        tasteNotes: String,
        adjustmentNotes: String,
        setAsRecipePhoto: Boolean
    ) {
        viewModelScope.launch {
            val savedPhoto = if (photoUri != null) {
                repo.saveCompressedPhotoFromUri(photoUri, "cooklog")
            } else null

            val log = CookLog(
                id = UUID.randomUUID().toString(),
                recipeId = recipe.id,
                recipeTitle = recipe.title,
                cookedAt = System.currentTimeMillis(),
                servingsMade = servingsMade,
                rating = rating.coerceIn(1, 5),
                actualCostThb = actualCostThb,
                photoPath = savedPhoto,
                tasteNotes = tasteNotes.trim(),
                adjustmentNotes = adjustmentNotes.trim()
            )
            repo.addCookLog(log, setAsRecipePhoto = setAsRecipePhoto)
            showToast("บันทึกการทำอาหาร & โน้ตปรับแก้เรียบร้อย! 🍳")
        }
    }

    fun deleteCookLog(logId: String) {
        viewModelScope.launch {
            repo.deleteCookLog(logId)
            showToast("ลบบันทึกการทำอาหารแล้ว")
        }
    }

    // ---- Smart Shopping & Market Prices ----

    fun addScaledRecipeToMarket(breakdown: ScaledRecipeBreakdown) {
        viewModelScope.launch {
            repo.addBreakdownToShopping(breakdown)
            showToast("เพิ่มวัตถุดิบ \"${breakdown.recipe.title}\" ลงโพยจ่ายตลาดแล้ว 🛒")
        }
    }

    fun addManualShopping(name: String, amount: Double, unit: String, zone: MarketZone, price: Double) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repo.addManualShoppingItem(name, amount, unit, zone, price)
            showToast("เพิ่ม \"$name\" ลงโพยตลาดแล้ว")
        }
    }

    fun toggleShoppingChecked(id: String) {
        viewModelScope.launch { repo.toggleShoppingChecked(id) }
    }

    fun updateActualPrice(id: String, price: Double?) {
        viewModelScope.launch {
            repo.updateShoppingActualPrice(id, price)
            showToast("บันทึกราคาจ่ายจริงแล้ว 💰")
        }
    }

    fun deleteShoppingItem(id: String) {
        viewModelScope.launch { repo.deleteShoppingItem(id) }
    }

    fun clearCheckedShopping() {
        viewModelScope.launch {
            repo.clearCheckedShoppingItems()
            showToast("ล้างรายการที่ซื้อแล้วออกเรียบร้อย")
        }
    }

    fun clearAllShopping() {
        viewModelScope.launch {
            repo.clearAllShoppingItems()
            showToast("ล้างโพยจ่ายตลาดทั้งหมดแล้ว")
        }
    }

    fun togglePantry(name: String) {
        viewModelScope.launch { repo.togglePantryStatus(name) }
    }

    fun updateMasterPrice(item: IngredientPriceItem, newPriceThb: Double) {
        viewModelScope.launch {
            repo.upsertPriceItem(item.copy(refPriceThb = newPriceThb.coerceAtLeast(1.0)))
            showToast("อัปเดตราคากลาง \"${item.name}\" เป็น ${KruaFormat.formatThb(newPriceThb)}")
        }
    }

    fun buildLineChecklistText(): String = repo.buildLineShareChecklistText()

    // ---- Gemini AI Chef ----

    fun askAiForRecipe(prompt: String, people: Int, meals: Int, budgetThb: Int?, dietaryNote: String) {
        if (prompt.isBlank()) {
            showToast("พิมพ์ชื่อเมนูหรือวัตถุดิบที่อยากทำก่อนนะครับ")
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(aiBusy = true, aiStatusText = "เชฟ AI กำลังคิดสูตรและคำนวณสัดส่วน...", aiMissingKeyPrompt = false)
            when (val res = GeminiChefEngine.generateRecipe(app, _ui.value.geminiApiKey, prompt, people, meals, budgetThb, dietaryNote)) {
                is AiRecipeResult.Success -> {
                    _ui.value = _ui.value.copy(
                        aiBusy = false,
                        aiGeneratedRecipe = res.recipe,
                        aiStatusText = res.note
                    )
                }
                is AiRecipeResult.Error -> {
                    _ui.value = _ui.value.copy(
                        aiBusy = false,
                        aiStatusText = res.message,
                        aiMissingKeyPrompt = res.missingApiKey
                    )
                }
            }
        }
    }

    fun adaptRecipeWithAi(recipe: Recipe, tweakRequest: String) {
        if (tweakRequest.isBlank()) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(
                activeTab = KruaTab.AI_CHEF,
                selectedRecipeId = null,
                aiBusy = true,
                aiStatusText = "เชฟ AI กำลังปรับสูตร \"${recipe.title}\"...",
                aiMissingKeyPrompt = false
            )
            when (val res = GeminiChefEngine.adaptRecipe(app, _ui.value.geminiApiKey, recipe, tweakRequest)) {
                is AiRecipeResult.Success -> {
                    _ui.value = _ui.value.copy(
                        aiBusy = false,
                        aiGeneratedRecipe = res.recipe,
                        aiStatusText = res.note
                    )
                }
                is AiRecipeResult.Error -> {
                    _ui.value = _ui.value.copy(
                        aiBusy = false,
                        aiStatusText = res.message,
                        aiMissingKeyPrompt = res.missingApiKey
                    )
                }
            }
        }
    }

    fun saveAiGeneratedRecipe(openAfterSave: Boolean = true) {
        val recipe = _ui.value.aiGeneratedRecipe ?: return
        viewModelScope.launch {
            repo.upsertRecipe(recipe)
            _ui.value = _ui.value.copy(
                toastMessage = "บันทึก \"${recipe.title}\" ลงคลังสูตรแล้ว! 🎉",
                selectedRecipeId = if (openAfterSave) recipe.id else _ui.value.selectedRecipeId
            )
        }
    }

    fun setPantryPhotoUri(uri: Uri) {
        viewModelScope.launch {
            val saved = repo.saveCompressedPhotoFromUri(uri, "fridge")
            if (saved != null) {
                _ui.value = _ui.value.copy(pantryPhotoPath = saved)
                showToast("แนบรูปวัตถุดิบเรียบร้อย พร้อมให้ AI วิเคราะห์!")
            }
        }
    }

    fun clearPantryPhoto() {
        _ui.value = _ui.value.copy(pantryPhotoPath = null)
    }

    fun analyzePantryForIdeas(ingredientsText: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(aiBusy = true, aiStatusText = "กำลังสำรวจวัตถุดิบและคิดเมนูให้...")
            val result = GeminiChefEngine.suggestFromPantry(
                apiKey = _ui.value.geminiApiKey,
                ingredientsText = ingredientsText,
                photoPath = _ui.value.pantryPhotoPath,
                localRecipes = snapshot.value.recipes
            )
            _ui.value = _ui.value.copy(
                aiBusy = false,
                pantrySuggestion = result,
                aiStatusText = null
            )
        }
    }

    // ---- #1 & #3 Import from URL / Video / Text & Scan Cookbook Photo ----

    fun updateSharedImportDraft(text: String) {
        _ui.value = _ui.value.copy(sharedImportDraft = text)
    }

    fun importRecipeFromUrlOrText(rawInput: String) {
        if (rawInput.isBlank()) {
            showToast("กรุณาวางลิงก์ YouTube / TikTok / เว็บ หรือข้อความสูตรก่อนครับ")
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(
                aiBusy = true,
                aiStatusText = "กำลังดึงคำบรรยาย/ซับไตเติล/เนื้อหาสูตรต้นฉบับจากลิงก์...",
                aiExtractedPreview = "",
                aiLowContentWarning = false,
                aiMissingKeyPrompt = false
            )
            when (val res = GeminiChefEngine.importRecipeFromUrlOrText(app, _ui.value.geminiApiKey, rawInput, _ui.value.defaultPeople)) {
                is AiRecipeResult.Success -> {
                    _ui.value = _ui.value.copy(
                        aiBusy = false,
                        aiGeneratedRecipe = res.recipe,
                        aiStatusText = res.note,
                        aiExtractedPreview = res.extractedPreview,
                        aiLowContentWarning = res.lowContentWarning
                    )
                }
                is AiRecipeResult.Error -> {
                    _ui.value = _ui.value.copy(
                        aiBusy = false,
                        aiStatusText = res.message,
                        aiMissingKeyPrompt = res.missingApiKey
                    )
                }
            }
        }
    }

    fun scanRecipeFromPhotoUri(uri: Uri) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(aiBusy = true, aiStatusText = "กำลังอ่านและสแกนสูตรอาหารจากรูปภาพ...", aiMissingKeyPrompt = false)
            val saved = repo.saveCompressedPhotoFromUri(uri, "scan_recipe")
            if (saved == null) {
                _ui.value = _ui.value.copy(aiBusy = false, aiStatusText = "อ่านไฟล์รูปภาพไม่สำเร็จ")
                return@launch
            }
            when (val res = GeminiChefEngine.scanRecipeFromPhoto(app, _ui.value.geminiApiKey, saved, _ui.value.defaultPeople)) {
                is AiRecipeResult.Success -> {
                    _ui.value = _ui.value.copy(
                        aiBusy = false,
                        aiGeneratedRecipe = res.recipe,
                        aiStatusText = res.note
                    )
                }
                is AiRecipeResult.Error -> {
                    _ui.value = _ui.value.copy(
                        aiBusy = false,
                        aiStatusText = res.message,
                        aiMissingKeyPrompt = res.missingApiKey
                    )
                }
            }
        }
    }

    // ---- #2 Weekly Meal Planner ----

    fun assignMealPlan(dayOfWeek: Int, slot: MealSlot, recipe: Recipe, servings: Int) {
        viewModelScope.launch {
            val entry = MealPlanEntry(
                id = "mp_${dayOfWeek}_${slot.name}",
                dayOfWeek = dayOfWeek.coerceIn(1, 7),
                mealSlot = slot,
                recipeId = recipe.id,
                recipeTitle = recipe.title,
                servings = servings.coerceIn(1, 20)
            )
            repo.upsertMealPlan(entry)
            showToast("จัด \"${recipe.title}\" ลงวัน${KruaFormat.dayOfWeekThai(dayOfWeek)} (${slot.labelTh}) แล้ว 📅")
        }
    }

    fun removeMealPlan(id: String) {
        viewModelScope.launch { repo.deleteMealPlan(id) }
    }

    fun clearWeeklyMealPlan() {
        viewModelScope.launch {
            repo.clearMealPlans()
            showToast("ล้างตารางอาหารสัปดาห์นี้แล้ว")
        }
    }

    fun aiPlanWholeWeek(goal: String) {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(plannerBusy = true)
            val res = GeminiChefEngine.generateWeeklyMealPlan(
                apiKey = _ui.value.geminiApiKey,
                recipes = snapshot.value.recipes,
                people = _ui.value.defaultPeople,
                goal = goal
            )
            _ui.value = _ui.value.copy(plannerBusy = false)
            res.onSuccess { entries ->
                repo.replaceWeeklyMealPlan(entries)
                showToast("✨ จัดตารางอาหารครบ 7 วัน (${entries.size} มื้อ) เรียบร้อย!")
            }.onFailure { err ->
                showToast("จัดตารางไม่สำเร็จ: ${err.message}")
            }
        }
    }

    fun sendWeeklyPlanToMarket() {
        viewModelScope.launch {
            val count = repo.sendWeeklyPlanToShoppingList()
            if (count == 0) {
                showToast("ยังไม่มีเมนูในตารางสัปดาห์ครับ")
            } else {
                _ui.value = _ui.value.copy(marketSubTab = 0)
                showToast("รวมวัตถุดิบจาก $count มื้อทั้งสัปดาห์ลงโพยจ่ายตลาดแล้ว 🛒")
            }
        }
    }

    // ---- #4 Smart Fridge & Expiry Tracker ----

    fun addFridgeItem(name: String, qty: Double, unit: String, zone: MarketZone, daysUntilExpire: Int, notes: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val expiresAt = System.currentTimeMillis() + daysUntilExpire.coerceIn(0, 365) * 86_400_000L
            repo.upsertFridgeItem(
                FridgeItem(
                    id = UUID.randomUUID().toString(),
                    name = name.trim(),
                    quantity = qty.coerceAtLeast(0.25),
                    unit = unit.trim().ifBlank { "แพ็ค" },
                    marketZone = zone,
                    expiresAt = expiresAt,
                    notes = notes.trim()
                )
            )
            showToast("เพิ่ม \"$name\" เข้าตู้เย็นแล้ว 🧊")
        }
    }

    fun deleteFridgeItem(id: String) {
        viewModelScope.launch { repo.deleteFridgeItem(id) }
    }

    fun cookWithExpiringFridgeItems() {
        val expiring = snapshot.value.fridgeItems
            .filter { it.daysUntilExpiry() <= 4 }
            .ifEmpty { snapshot.value.fridgeItems.take(5) }
        val text = expiring.joinToString(", ") { "${it.name} ${KruaFormat.formatQty(it.quantity, it.unit)}" }
        _ui.value = _ui.value.copy(
            activeTab = KruaTab.AI_CHEF,
            aiChefSubMode = 2,
            pantryPromptPrefill = text,
            selectedRecipeId = null
        )
        if (text.isNotBlank()) {
            analyzePantryForIdeas(text)
        }
    }

    // ---- #6 JSON Backup & Restore ----

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val json = repo.exportBackupJson()
                app.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("ไม่สามารถเปิดไฟล์สำหรับบันทึกได้")
            }.onSuccess {
                showToast("💾 สำรองข้อมูล KruaAI เป็นไฟล์ JSON สำเร็จ!")
            }.onFailure { err ->
                showToast("สำรองข้อมูลไม่สำเร็จ: ${err.message}")
            }
        }
    }

    fun importBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val json = app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("ไม่สามารถอ่านไฟล์ได้")
                repo.importBackupJson(json).getOrThrow()
            }.onSuccess { msg ->
                showToast("✅ $msg")
            }.onFailure { err ->
                showToast("กู้คืนไม่สำเร็จ: ${err.message}")
            }
        }
    }

    // ---- GitHub OTA Updater ----

    fun checkForUpdates(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) {
                _ui.value = _ui.value.copy(updateChecking = true, updateStatusMessage = "กำลังตรวจสอบเวอร์ชันล่าสุดบน GitHub...")
            }
            when (val res = KruaGitHubUpdater.checkForUpdate()) {
                is UpdateCheckResult.Available -> {
                    _ui.value = _ui.value.copy(
                        updateChecking = false,
                        availableRelease = res.release,
                        updateStatusMessage = "พบเวอร์ชันใหม่ v${res.release.versionName} พร้อมติดตั้ง!"
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    _ui.value = _ui.value.copy(
                        updateChecking = false,
                        availableRelease = null,
                        updateStatusMessage = if (silent) null else "KruaAI v${res.currentVersion} เป็นเวอร์ชันล่าสุดแล้ว"
                    )
                }
                is UpdateCheckResult.Error -> {
                    _ui.value = _ui.value.copy(
                        updateChecking = false,
                        updateStatusMessage = if (silent) null else res.message
                    )
                }
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val rel = _ui.value.availableRelease ?: return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(downloadProgress = 0.02f, updateStatusMessage = "กำลังดาวน์โหลด KruaAI v${rel.versionName}...")
            val result = KruaGitHubUpdater.downloadApk(app, rel) { prog ->
                _ui.value = _ui.value.copy(downloadProgress = prog)
            }
            result.onSuccess { file ->
                _ui.value = _ui.value.copy(downloadProgress = null, updateStatusMessage = "ดาวน์โหลดเสร็จสิ้น กำลังเปิดหน้าติดตั้ง...")
                val launched = KruaGitHubUpdater.installApk(app, file)
                if (!launched) {
                    showToast("กรุณาอนุญาต 'ติดตั้งแอปที่ไม่รู้จัก' สำหรับ KruaAI แล้วกดติดตั้งอีกครั้ง")
                }
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    downloadProgress = null,
                    updateStatusMessage = "ดาวน์โหลดไม่สำเร็จ: ${err.message}"
                )
            }
        }
    }
}
