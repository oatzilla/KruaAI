package com.kruaai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kruaai.app.engine.ChefMathEngine
import com.kruaai.app.ui.KruaTab
import com.kruaai.app.ui.KruaViewModel
import com.kruaai.app.ui.screens.*
import com.kruaai.app.ui.theme.*

class MainActivity : ComponentActivity() {
    private val vm: KruaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val ui by vm.ui.collectAsStateWithLifecycle()
            val snapshot by vm.snapshot.collectAsStateWithLifecycle()

            val darkTheme = when (ui.themeMode) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }

            KruaAiTheme(darkTheme = darkTheme) {
                KruaRootScaffold(
                    vm = vm,
                    onConfirmExit = { finish() }
                )
            }
        }
    }
}

@Composable
private fun KruaRootScaffold(
    vm: KruaViewModel,
    onConfirmExit: () -> Unit
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snapshot by vm.snapshot.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showExitDialog by remember { mutableStateOf(false) }

    LaunchedEffect(ui.toastMessage) {
        ui.toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            vm.consumeToast()
        }
    }

    // Full Edge-Swipe Back Navigation + Exit Confirmation Dialog (consistent with AssetVault & ChiCare)
    BackHandler {
        when {
            ui.cookingRecipeId != null -> vm.exitCookingMode()
            ui.selectedRecipeId != null -> vm.closeRecipeDetail()
            ui.activeTab != KruaTab.HOME -> vm.selectTab(KruaTab.HOME)
            else -> showExitDialog = true
        }
    }

    val cookingRecipe = ui.cookingRecipeId?.let { id -> snapshot.recipes.find { it.id == id } }
    val selectedRecipe = ui.selectedRecipeId?.let { id -> snapshot.recipes.find { it.id == id } }

    // Full-screen Hands-Free Cooking Mode takes over when active
    if (cookingRecipe != null) {
        val pricesMap = remember(snapshot.prices) { snapshot.prices.associateBy { it.name.lowercase() } }
        val breakdown = remember(cookingRecipe, ui.cookingPeople, ui.cookingMeals, pricesMap) {
            ChefMathEngine.scaleRecipe(cookingRecipe, ui.cookingPeople, ui.cookingMeals, pricesMap)
        }
        val latestAdj = remember(snapshot.cookLogs, cookingRecipe.id) {
            snapshot.cookLogs.firstOrNull { it.recipeId == cookingRecipe.id && it.adjustmentNotes.isNotBlank() }
        }
        CookingModeScreen(
            recipe = cookingRecipe,
            breakdown = breakdown,
            latestAdjustment = latestAdj,
            onExit = { vm.exitCookingMode() },
            onFinishAndLog = { servings, rating, cost, uri, taste, adjust, setCover ->
                vm.recordCookLog(cookingRecipe, servings, rating, cost, uri, taste, adjust, setCover)
                vm.exitCookingMode()
            }
        )
        return
    }

    val pendingMarketCount = remember(snapshot.shopping) {
        snapshot.shopping.count { !it.isChecked && !it.isPantryAvailable }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        if (selectedRecipe != null) {
            RecipeDetailScreen(
                recipe = selectedRecipe,
                snapshot = snapshot,
                defaultPeople = ui.defaultPeople,
                onBack = { vm.closeRecipeDetail() },
                onToggleFavorite = { vm.toggleFavorite(selectedRecipe.id) },
                onUpdatePhoto = { uri -> vm.saveRecipePhotoFromUri(selectedRecipe.id, uri) },
                onAddToMarket = { breakdown -> vm.addScaledRecipeToMarket(breakdown) },
                onStartCooking = { p, m -> vm.startCookingMode(selectedRecipe.id, p, m) },
                onAskAiAdapt = { req -> vm.adaptRecipeWithAi(selectedRecipe, req) },
                onSaveCookLog = { servings, rating, cost, uri, taste, adjust, setCover ->
                    vm.recordCookLog(selectedRecipe, servings, rating, cost, uri, taste, adjust, setCover)
                },
                onDeleteCookLog = { logId -> vm.deleteCookLog(logId) },
                onDeleteRecipe = { vm.deleteRecipe(selectedRecipe.id) }
            )
        } else {
            when (ui.activeTab) {
                KruaTab.HOME -> HomeDashboardScreen(
                    snapshot = snapshot,
                    ui = ui,
                    onOpenRecipe = { vm.openRecipe(it) },
                    onNavigateTab = { vm.selectTab(it) },
                    onDownloadUpdate = { vm.downloadAndInstallUpdate() }
                )
                KruaTab.RECIPES -> RecipesCatalogScreen(
                    snapshot = snapshot,
                    defaultPeople = ui.defaultPeople,
                    onOpenRecipe = { vm.openRecipe(it) },
                    onToggleFavorite = { vm.toggleFavorite(it) }
                )
                KruaTab.AI_CHEF -> AiChefScreen(
                    ui = ui,
                    snapshot = snapshot,
                    onAskRecipe = { p, ppl, ml, budget, diet -> vm.askAiForRecipe(p, ppl, ml, budget, diet) },
                    onSaveGeneratedRecipe = { vm.saveAiGeneratedRecipe(it) },
                    onAddGeneratedToMarket = { vm.addScaledRecipeToMarket(it) },
                    onPickPantryPhoto = { vm.setPantryPhotoUri(it) },
                    onClearPantryPhoto = { vm.clearPantryPhoto() },
                    onAnalyzePantry = { vm.analyzePantryForIdeas(it) },
                    onGoToSettingsForKey = { vm.selectTab(KruaTab.SETTINGS) }
                )
                KruaTab.MARKET -> MarketPantryScreen(
                    snapshot = snapshot,
                    onToggleChecked = { vm.toggleShoppingChecked(it) },
                    onUpdateActualPrice = { id, p -> vm.updateActualPrice(id, p) },
                    onDeleteShopping = { vm.deleteShoppingItem(it) },
                    onAddManualShopping = { n, a, u, z, p -> vm.addManualShopping(n, a, u, z, p) },
                    onClearChecked = { vm.clearCheckedShopping() },
                    onClearAll = { vm.clearAllShopping() },
                    onTogglePantry = { vm.togglePantry(it) },
                    onUpdateMasterPrice = { item, p -> vm.updateMasterPrice(item, p) },
                    buildShareText = { vm.buildLineChecklistText() }
                )
                KruaTab.SETTINGS -> KruaSettingsScreen(
                    ui = ui,
                    snapshot = snapshot,
                    onSaveApiKey = { vm.saveGeminiApiKey(it) },
                    onTestApiKey = { vm.testGeminiConnection(it) },
                    onSetThemeMode = { vm.setThemeMode(it) },
                    onSetDefaultPeople = { vm.setDefaultPeople(it) },
                    onCheckUpdates = { vm.checkForUpdates(silent = false) },
                    onDownloadUpdate = { vm.downloadAndInstallUpdate() }
                )
            }
        }

        // Snackbar positioned cleanly above the Floating Pill Nav
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 96.dp, start = 16.dp, end = 16.dp)
        )

        // Floating Pill Bottom Navigation Island
        if (selectedRecipe == null) {
            FloatingPillNavBar(
                activeTab = ui.activeTab,
                marketBadgeCount = pendingMarketCount,
                onSelect = { vm.selectTab(it) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("ออกจาก KruaAI?") },
            text = { Text("ต้องการปิดแอพครัวเอไอตอนนี้ใช่ไหมครับ?") },
            confirmButton = {
                Button(onClick = { showExitDialog = false; onConfirmExit() }) {
                    Text("ออกเลย")
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitDialog = false }) {
                    Text("อยู่ต่อ")
                }
            }
        )
    }
}

@Composable
private fun FloatingPillNavBar(
    activeTab: KruaTab,
    marketBadgeCount: Int,
    onSelect: (KruaTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = KruaPillShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = kruaBorder(),
        modifier = modifier
            .fillMaxWidth()
            .shadow(14.dp, KruaPillShape, ambientColor = Color.Black.copy(alpha = 0.16f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val items: List<Triple<KruaTab, ImageVector, Int>> = listOf(
                Triple(KruaTab.HOME, Icons.Rounded.Home, 0),
                Triple(KruaTab.RECIPES, Icons.Rounded.MenuBook, 0),
                Triple(KruaTab.AI_CHEF, Icons.Rounded.AutoAwesome, 0),
                Triple(KruaTab.MARKET, Icons.Rounded.ShoppingBasket, marketBadgeCount),
                Triple(KruaTab.SETTINGS, Icons.Rounded.Tune, 0)
            )
            items.forEach { (tab, icon, badge) ->
                val selected = activeTab == tab
                val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                val fg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(KruaPillShape)
                        .background(bg)
                        .clickable { onSelect(tab) }
                        .padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box {
                        Icon(icon, contentDescription = tab.labelTh, tint = fg, modifier = Modifier.size(22.dp))
                        if (badge > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 8.dp, y = (-4).dp)
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(KruaTerracotta),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (badge > 9) "9+" else "$badge",
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                    Text(
                        tab.labelTh,
                        color = fg,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
