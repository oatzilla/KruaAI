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
    val selectedRecipeId: String? = null,
    val cookingRecipeId: String? = null,
    val cookingPeople: Int = 2,
    val cookingMeals: Int = 1,
    val themeMode: String = "system",
    val defaultPeople: Int = 2,
    val geminiApiKey: String = "",
    val toastMessage: String? = null,

    // AI Chef states
    val aiBusy: Boolean = false,
    val aiGeneratedRecipe: Recipe? = null,
    val aiStatusText: String? = null,
    val aiMissingKeyPrompt: Boolean = false,
    val pantrySuggestion: PantrySuggestionResult? = null,
    val pantryPhotoPath: String? = null,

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
        _ui.value = _ui.value.copy(activeTab = tab, selectedRecipeId = null, cookingRecipeId = null)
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
