package com.kruaai.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kruaai.app.data.model.*
import com.kruaai.app.engine.ChefMathEngine
import com.kruaai.app.ui.components.DishHeroImage
import com.kruaai.app.ui.components.ingredientEmoji
import com.kruaai.app.ui.theme.*
import java.io.File

@Composable
fun RecipesCatalogScreen(
    snapshot: KruaSnapshot,
    defaultPeople: Int,
    onOpenRecipe: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onCreateNewRecipe: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedCuisine by remember { mutableStateOf<CuisineType?>(null) }
    var selectedCategory by remember { mutableStateOf<DishCategory?>(null) }
    var favOnly by remember { mutableStateOf(false) }

    val pricesMap = remember(snapshot.prices) { snapshot.prices.associateBy { it.name.lowercase() } }
    val logsByRecipe = remember(snapshot.cookLogs) { snapshot.cookLogs.groupBy { it.recipeId } }

    val filtered = remember(snapshot.recipes, query, selectedCuisine, selectedCategory, favOnly) {
        snapshot.recipes.filter { r ->
            val matchQuery = query.isBlank() ||
                r.title.contains(query, ignoreCase = true) ||
                r.subtitle.contains(query, ignoreCase = true) ||
                r.ingredients.any { it.name.contains(query, ignoreCase = true) }
            val matchCuisine = selectedCuisine == null || r.cuisine == selectedCuisine
            val matchCat = selectedCategory == null || r.category == selectedCategory
            val matchFav = !favOnly || r.isFavorite
            matchQuery && matchCuisine && matchCat && matchFav
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "คลังสูตรอาหาร",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        "พบ ${filtered.size} จาก ${snapshot.recipes.size} สูตร (แตะเพื่อคำนวณสัดส่วนและราคา)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = onCreateNewRecipe) {
                        Icon(Icons.Rounded.Add, contentDescription = "จดสูตรเอง")
                    }
                    FilterChip(
                        selected = favOnly,
                        onClick = { favOnly = !favOnly },
                        label = { Text("โปรด") },
                        leadingIcon = {
                            Icon(
                                if (favOnly) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }
        }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("ค้นหาชื่อเมนู หรือ วัตถุดิบ เช่น กุ้ง, กะเพรา, ไข่...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "ล้าง")
                        }
                    }
                },
                shape = KruaCardShape,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Cuisine filter pills
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedCuisine == null,
                        onClick = { selectedCuisine = null },
                        label = { Text("ทุกสัญชาติ") }
                    )
                }
                items(CuisineType.entries) { c ->
                    FilterChip(
                        selected = selectedCuisine == c,
                        onClick = { selectedCuisine = if (selectedCuisine == c) null else c },
                        label = { Text("${c.emoji} ${c.labelTh}") }
                    )
                }
            }
        }

        // Category filter pills
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("ทุกประเภท") }
                    )
                }
                items(DishCategory.entries) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                        label = { Text("${cat.emoji} ${cat.labelTh}") }
                    )
                }
            }
        }

        items(filtered, key = { it.id }) { recipe ->
            val breakdown = remember(recipe.id, defaultPeople, pricesMap) {
                ChefMathEngine.scaleRecipe(recipe, defaultPeople, 1, pricesMap)
            }
            val latestNote = logsByRecipe[recipe.id]?.firstOrNull()?.adjustmentNotes.orEmpty()
            val cookCount = logsByRecipe[recipe.id]?.size ?: 0

            RecipeCatalogCard(
                recipe = recipe,
                costPerServing = breakdown.costPerServingThb,
                cookCount = cookCount,
                latestAdjustmentNote = latestNote,
                onClick = { onOpenRecipe(recipe.id) },
                onToggleFav = { onToggleFavorite(recipe.id) }
            )
        }
    }
}

@Composable
private fun RecipeCatalogCard(
    recipe: Recipe,
    costPerServing: Double,
    cookCount: Int,
    latestAdjustmentNote: String,
    onClick: () -> Unit,
    onToggleFav: () -> Unit
) {
    Card(
        shape = KruaCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = kruaBorder(),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(94.dp)
                    .clip(RoundedCornerShape(18.dp))
            ) {
                DishHeroImage(recipe = recipe, modifier = Modifier.fillMaxSize(), scrimBottom = false)
                if (recipe.source == RecipeSource.AI_GENERATED) {
                    Surface(
                        color = KruaBerry.copy(alpha = 0.9f),
                        shape = KruaPillShape,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp)
                    ) {
                        Text(
                            "✨ AI",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        recipe.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onToggleFav,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            if (recipe.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "โปรด",
                            tint = if (recipe.isFavorite) KruaChili else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Text(
                    recipe.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "⏱ ${recipe.totalMinutes} น.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "• ~${KruaFormat.formatThb(costPerServing)}/จาน",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = KruaBasil
                    )
                    if (cookCount > 0) {
                        Text(
                            "• ทำแล้ว $cookCount ครั้ง",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = KruaSaffron
                        )
                    }
                }
                if (latestAdjustmentNote.isNotBlank()) {
                    Text(
                        "📌 $latestAdjustmentNote",
                        style = MaterialTheme.typography.labelSmall,
                        color = KruaSaffron,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeDetailScreen(
    recipe: Recipe,
    snapshot: KruaSnapshot,
    defaultPeople: Int,
    onBack: () -> Unit,
    onEditRecipe: () -> Unit,
    onToggleFavorite: () -> Unit,
    onUpdatePhoto: (Uri) -> Unit,
    onAddToMarket: (ScaledRecipeBreakdown) -> Unit,
    onStartCooking: (Int, Int) -> Unit,
    onAskAiAdapt: (String) -> Unit,
    onSaveCookLog: (servings: Int, rating: Int, actualCost: Double?, photoUri: Uri?, tasteNotes: String, adjustNotes: String, setAsCover: Boolean) -> Unit,
    onDeleteCookLog: (String) -> Unit,
    onDeleteRecipe: () -> Unit
) {
    var people by remember(recipe.id) { mutableIntStateOf(defaultPeople.coerceIn(1, 20)) }
    var meals by remember(recipe.id) { mutableIntStateOf(1) }
    var anchorIngId by remember(recipe.id) { mutableStateOf<String?>(null) }
    var anchorAmount by remember(recipe.id) { mutableStateOf<Double?>(null) }

    var showAnchorDialogFor by remember { mutableStateOf<RecipeIngredient?>(null) }
    var showCookLogDialog by remember { mutableStateOf(false) }
    var showAiAdaptDialog by remember { mutableStateOf(false) }
    var showConverterSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onUpdatePhoto(uri)
    }

    val pricesMap = remember(snapshot.prices) { snapshot.prices.associateBy { it.name.lowercase() } }
    val recipeLogs = remember(snapshot.cookLogs, recipe.id) {
        snapshot.cookLogs.filter { it.recipeId == recipe.id }
    }
    val latestAdjustment = recipeLogs.firstOrNull { it.adjustmentNotes.isNotBlank() }

    val breakdown = remember(recipe, people, meals, pricesMap, anchorIngId, anchorAmount) {
        ChefMathEngine.scaleRecipe(
            recipe = recipe,
            people = people,
            meals = meals,
            pricesMap = pricesMap,
            anchorIngredientId = anchorIngId,
            anchorAmount = anchorAmount
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Mouthwatering Full-Bleed Hero Header
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
            ) {
                DishHeroImage(recipe = recipe, modifier = Modifier.fillMaxSize())
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FilledTonalIconButton(
                        onClick = onBack,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.55f),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "กลับ")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalIconButton(
                            onClick = onEditRecipe,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color.Black.copy(alpha = 0.55f),
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = "แก้ไขสูตร")
                        }
                        FilledTonalIconButton(
                            onClick = { coverPicker.launch("image/*") },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color.Black.copy(alpha = 0.55f),
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Rounded.AddAPhoto, contentDescription = "เปลี่ยนรูปอาหาร")
                        }
                        FilledTonalIconButton(
                            onClick = onToggleFavorite,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color.Black.copy(alpha = 0.55f),
                                contentColor = if (recipe.isFavorite) Color(0xFFFF6B6B) else Color.White
                            )
                        ) {
                            Icon(
                                if (recipe.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "เมนูโปรด"
                            )
                        }
                        if (recipe.source != RecipeSource.BUILTIN) {
                            FilledTonalIconButton(
                                onClick = { showDeleteConfirm = true },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = Color.Black.copy(alpha = 0.55f),
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "ลบสูตร")
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(shape = KruaPillShape, color = KruaTerracotta.copy(alpha = 0.92f)) {
                            Text(
                                "${recipe.cuisine.emoji} ${recipe.category.labelTh}",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Surface(shape = KruaPillShape, color = Color.Black.copy(alpha = 0.6f)) {
                            Text(
                                "⏱ ${recipe.totalMinutes} น. • ${KruaFormat.spiceLabel(recipe.spiceLevel)} • ${recipe.caloriesPerServing} kcal",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(
                        recipe.title,
                        color = Color.White,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        recipe.subtitle,
                        color = Color.White.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        // 1.5 Nutrition Macros Card (#6 Pro Feature)
        item {
            val macros = remember(recipe) { recipe.effectiveMacros() }
            Card(
                shape = KruaCardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = kruaBorder(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CostCol("พลังงาน", "${macros.calories} kcal", KruaTerracotta)
                    CostCol("โปรตีน", "${macros.proteinG}g", KruaBasil)
                    CostCol("คาร์บ", "${macros.carbsG}g", KruaSaffron)
                    CostCol("ไขมัน", "${macros.fatG}g", KruaBerry)
                    CostCol("โซเดียม", "${macros.sodiumMg}mg", MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // 2. Latest Adjustment Note Banner (If user previously logged tweaks!)
        if (latestAdjustment != null) {
            item {
                Card(
                    shape = KruaCardShape,
                    colors = CardDefaults.cardColors(containerColor = KruaSaffronBg),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Rounded.PushPin, contentDescription = null, tint = Color(0xFFB45309))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "โน้ตปรับแก้จากรอบล่าสุด (${KruaFormat.formatDateBe(latestAdjustment.cookedAt)})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF92400E)
                            )
                            Text(
                                latestAdjustment.adjustmentNotes,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF78350F)
                            )
                        }
                    }
                }
            }
        }

        // 3. Smart Chef Scaling & Cost Calculator Card
        item {
            Card(
                shape = KruaBentoShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = kruaBorder(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "🧮 ปรับสูตรอัจฉริยะ (คน × มื้อ)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold
                        )
                        if (breakdown.reverseAnchorName != null) {
                            TextButton(onClick = { anchorIngId = null; anchorAmount = null }) {
                                Text("รีเซ็ตล็อกของ")
                            }
                        }
                    }

                    if (breakdown.reverseAnchorName != null) {
                        Surface(
                            shape = KruaChipShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "🎯 คำนวณย้อนกลับจาก: ${breakdown.reverseAnchorName} (ได้ประมาณ ${"%.1f".format(breakdown.totalServings)} ที่)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            StepperControl(
                                label = "จำนวนคน",
                                valueText = "$people คน",
                                onMinus = { if (people > 1) people-- },
                                onPlus = { if (people < 20) people++ },
                                modifier = Modifier.weight(1f)
                            )
                            StepperControl(
                                label = "จำนวนมื้อ",
                                valueText = "$meals มื้อ",
                                onMinus = { if (meals > 1) meals-- },
                                onPlus = { if (meals < 14) meals++ },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Live Cost Breakdown Strip
                    Surface(
                        shape = KruaChipShape,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            CostCol("ต้นทุนรวม", KruaFormat.formatThb(breakdown.totalCostThb), MaterialTheme.colorScheme.onSurface)
                            CostCol("ต้องซื้อเพิ่ม", KruaFormat.formatThb(breakdown.toBuyCostThb), KruaTerracotta)
                            CostCol("เฉลี่ยต่อจาน", KruaFormat.formatThb(breakdown.costPerServingThb), KruaBasil)
                        }
                    }

                    breakdown.seasoningAdjustedNote?.let { note ->
                        Surface(
                            shape = KruaChipShape,
                            color = KruaBasilBg.copy(alpha = 0.85f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "👨‍🍳 $note",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF14532D),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    // Primary Action Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onAddToMarket(breakdown) },
                            shape = KruaChipShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.AddShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("ลงโพยตลาด", fontWeight = FontWeight.Bold)
                        }
                        FilledTonalButton(
                            onClick = { onStartCooking(people, meals) },
                            shape = KruaChipShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("เริ่มทำอาหาร", fontWeight = FontWeight.Bold)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showCookLogDialog = true },
                            shape = KruaChipShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("จดผลทำ")
                        }
                        OutlinedButton(
                            onClick = { showAiAdaptDialog = true },
                            shape = KruaChipShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("AI ปรับ")
                        }
                        OutlinedButton(
                            onClick = { showConverterSheet = true },
                            shape = KruaChipShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Scale, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("แปลงหน่วย")
                        }
                    }
                }
            }
        }

        // 4. Scaled Ingredients List (Tap any item to Reverse-Anchor!)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "🧺 ส่วนผสม (${breakdown.ingredients.size} อย่าง)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    "แตะที่วัตถุดิบใดก็ได้เพื่อกรอกปริมาณที่มีจริง แล้วให้แอพปรับสูตรทั้งจานย้อนกลับให้พอดี!",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Card(
                shape = KruaCardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = kruaBorder(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
            ) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    breakdown.ingredients.forEachIndexed { idx, si ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showAnchorDialogFor = si.original }
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        ingredientEmoji(si.original.name, si.original.marketZone.emoji),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        si.original.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (si.inPantry) {
                                        Surface(shape = KruaPillShape, color = KruaBasilBg) {
                                            Text(
                                                "มีติดครัว",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color(0xFF14532D),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    if (si.wasDampened) {
                                        Text(
                                            "ลดเค็ม",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = KruaSaffron
                                        )
                                    }
                                }
                                Text(
                                    "${si.original.marketZone.labelTh} • แตะเพื่อล็อกปริมาณ",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    si.formattedAmount,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (si.estimatedCostThb > 0) {
                                    Text(
                                        "~${KruaFormat.formatThb(si.estimatedCostThb)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        if (idx < breakdown.ingredients.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            )
                        }
                    }
                }
            }
        }

        // 5. Chef Tips Card
        if (recipe.chefTips.isNotBlank()) {
            item {
                Card(
                    shape = KruaCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("👨‍🍳", style = MaterialTheme.typography.titleLarge)
                        Column {
                            Text(
                                "เคล็ดลับความอร่อย",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                recipe.chefTips,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }

        // 6. Step-by-Step Instructions
        item {
            Text(
                "🔥 วิธีทำ (${recipe.steps.size} ขั้นตอน)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(horizontal = 18.dp)
            )
        }

        items(recipe.steps, key = { "${recipe.id}_s${it.order}" }) { step ->
            Card(
                shape = KruaCardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = kruaBorder(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                "${step.order}",
                                color = MaterialTheme.colorScheme.onPrimary,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            step.instruction,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (step.timerSeconds > 0) {
                                val min = step.timerSeconds / 60
                                val sec = step.timerSeconds % 60
                                val label = if (min > 0 && sec > 0) "${min} น. ${sec} วิ" else if (min > 0) "$min นาที" else "$sec วินาที"
                                Surface(shape = KruaPillShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Text(
                                        "⏱ จับเวลา $label",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        if (step.tip.isNotBlank()) {
                            Text(
                                "💡 ${step.tip}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 7. Cook Journal History for This Recipe
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "📝 ประวัติที่เคยทำ (${recipeLogs.size} ครั้ง)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold
                )
                TextButton(onClick = { showCookLogDialog = true }) {
                    Text("+ จดบันทึก")
                }
            }
        }

        if (recipeLogs.isEmpty()) {
            item {
                Text(
                    "ยังไม่มีบันทึกการทำเมนูนี้ กด '+ จดบันทึก' หลังทำเสร็จเพื่อเก็บรูปและโน้ตปรับแก้รอบหน้า",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }
        } else {
            items(recipeLogs, key = { it.id }) { log ->
                Card(
                    shape = KruaCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = kruaBorder(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${KruaFormat.formatDateBe(log.cookedAt)} • ${log.servingsMade} ที่ • ${"⭐".repeat(log.rating)}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = { onDeleteCookLog(log.id) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "ลบ", modifier = Modifier.size(18.dp))
                            }
                        }
                        log.photoPath?.let { path ->
                            val file = File(path)
                            if (file.exists()) {
                                AsyncImage(
                                    model = file,
                                    contentDescription = "รูปอาหารที่ทำจริง",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(160.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                )
                            }
                        }
                        if (log.tasteNotes.isNotBlank()) {
                            Text("😋 รสชาติรอบนี้: ${log.tasteNotes}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (log.adjustmentNotes.isNotBlank()) {
                            Surface(
                                shape = KruaChipShape,
                                color = KruaSaffronBg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "📌 ปรับแก้รอบหน้า: ${log.adjustmentNotes}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF78350F),
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Reverse Ingredient Anchor Dialog ----
    showAnchorDialogFor?.let { ing ->
        var amtText by remember(ing.id) { mutableStateOf(ing.amount.toString().removeSuffix(".0")) }
        AlertDialog(
            onDismissRequest = { showAnchorDialogFor = null },
            title = { Text("ปรับสูตรตามปริมาณที่มีจริง") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "คุณมี \"${ing.name}\" อยู่กี่ ${ing.unit}? แอพจะคำนวณสัดส่วนวัตถุดิบอื่นๆ ทั้งจานให้พอดีเป๊ะ!",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = amtText,
                        onValueChange = { amtText = it },
                        label = { Text("ปริมาณ (${ing.unit})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val v = amtText.toDoubleOrNull()
                    if (v != null && v > 0) {
                        anchorIngId = ing.id
                        anchorAmount = v
                    }
                    showAnchorDialogFor = null
                }) { Text("คำนวณย้อนกลับ") }
            },
            dismissButton = {
                TextButton(onClick = { showAnchorDialogFor = null }) { Text("ยกเลิก") }
            }
        )
    }

    // ---- Cook Journal Dialog ----
    if (showCookLogDialog) {
        CookLogEditorDialog(
            recipeTitle = recipe.title,
            defaultServings = (people * meals).coerceAtLeast(1),
            estimatedCost = breakdown.totalCostThb,
            onDismiss = { showCookLogDialog = false },
            onSave = { servings, rating, cost, uri, taste, adjust, setCover ->
                onSaveCookLog(servings, rating, cost, uri, taste, adjust, setCover)
                showCookLogDialog = false
            }
        )
    }

    // ---- AI Adapt Recipe Dialog ----
    if (showAiAdaptDialog) {
        var tweak by remember { mutableStateOf(latestAdjustment?.adjustmentNotes ?: "") }
        AlertDialog(
            onDismissRequest = { showAiAdaptDialog = false },
            title = { Text("✨ ให้ AI เชฟปรับสูตรนี้") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "พิมพ์สิ่งที่อยากปรับ เช่น \"ใช้อกไก่แทนหมู ทำแบบคลีนลดน้ำมัน\" หรือ \"ไม่เผ็ดสำหรับเด็ก\"",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = tweak,
                        onValueChange = { tweak = it },
                        label = { Text("คำขอปรับสูตร") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (tweak.isNotBlank()) {
                        showAiAdaptDialog = false
                        onAskAiAdapt(tweak)
                    }
                }) { Text("ให้ AI ปรับเลย") }
            },
            dismissButton = {
                TextButton(onClick = { showAiAdaptDialog = false }) { Text("ยกเลิก") }
            }
        )
    }

    if (showConverterSheet) {
        UnitConverterBottomSheet(onDismiss = { showConverterSheet = false })
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("ลบสูตรอาหารนี้?") },
            text = { Text("ต้องการลบ \"${recipe.title}\" ออกจากคลังสูตรของคุณใช่ไหม?") },
            confirmButton = {
                Button(
                    onClick = { showDeleteConfirm = false; onDeleteRecipe() },
                    colors = ButtonDefaults.buttonColors(containerColor = KruaChili)
                ) { Text("ลบสูตร") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("ยกเลิก") }
            }
        )
    }
}

@Composable
private fun StepperControl(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = KruaChipShape,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalIconButton(onClick = onMinus, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Remove, contentDescription = "ลด", modifier = Modifier.size(16.dp))
                }
                Text(valueText, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold)
                FilledTonalIconButton(onClick = onPlus, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Add, contentDescription = "เพิ่ม", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun CostCol(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, color = color)
    }
}

@Composable
fun CookLogEditorDialog(
    recipeTitle: String,
    defaultServings: Int,
    estimatedCost: Double,
    onDismiss: () -> Unit,
    onSave: (servings: Int, rating: Int, actualCost: Double?, photoUri: Uri?, tasteNotes: String, adjustNotes: String, setAsCover: Boolean) -> Unit
) {
    var servings by remember { mutableIntStateOf(defaultServings) }
    var rating by remember { mutableIntStateOf(5) }
    var costText by remember { mutableStateOf(if (estimatedCost > 0) estimatedCost.toInt().toString() else "") }
    var tasteNotes by remember { mutableStateOf("") }
    var adjustNotes by remember { mutableStateOf("") }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var setAsCover by remember { mutableStateOf(true) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) photoUri = uri
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("📝 บันทึกการทำจริง") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(recipeTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("ให้คะแนนความอร่อย:", style = MaterialTheme.typography.labelLarge)
                        Row {
                            for (i in 1..5) {
                                IconButton(onClick = { rating = i }, modifier = Modifier.size(32.dp)) {
                                    Icon(
                                        if (i <= rating) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                        contentDescription = "$i ดาว",
                                        tint = KruaSaffron
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = servings.toString(),
                            onValueChange = { servings = it.toIntOrNull()?.coerceIn(1, 30) ?: servings },
                            label = { Text("ทำกี่ที่") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = costText,
                            onValueChange = { costText = it },
                            label = { Text("จ่ายจริง (฿)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                item {
                    OutlinedTextField(
                        value = tasteNotes,
                        onValueChange = { tasteNotes = it },
                        label = { Text("รสชาติรอบนี้เป็นยังไงบ้าง?") },
                        placeholder = { Text("เช่น หอมกะเพรามาก ไข่แดงเยิ้มพอดี") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(
                        value = adjustNotes,
                        onValueChange = { adjustNotes = it },
                        label = { Text("📌 โน้ตปรับแก้รอบหน้า (จะเด้งเตือนตอนเปิดสูตร!)") },
                        placeholder = { Text("เช่น ลดน้ำปลา ½ ช้อนชา, เพิ่มพริกอีก 3 เม็ด") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedButton(
                        onClick = { picker.launch("image/*") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.AddAPhoto, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (photoUri == null) "แนบรูปอาหารที่ทำจริง (ไม่บังคับ)" else "เลือกรูปแล้ว ✓ แตะเพื่อเปลี่ยน")
                    }
                    if (photoUri != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = setAsCover, onCheckedChange = { setAsCover = it })
                            Text("ตั้งเป็นรูปปกของเมนูนี้ด้วย", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(servings, rating, costText.toDoubleOrNull(), photoUri, tasteNotes, adjustNotes, setAsCover)
            }) { Text("บันทึกเลย") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("ยกเลิก") }
        }
    )
}
