package com.kruaai.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kruaai.app.data.model.*
import com.kruaai.app.engine.ChefMathEngine
import com.kruaai.app.ui.KruaTab
import com.kruaai.app.ui.KruaUiState
import com.kruaai.app.ui.components.DishHeroImage
import com.kruaai.app.ui.theme.*

@Composable
fun HomeDashboardScreen(
    snapshot: KruaSnapshot,
    ui: KruaUiState,
    onOpenRecipe: (String) -> Unit,
    onNavigateTab: (KruaTab) -> Unit,
    onOpenAiImport: () -> Unit,
    onOpenWeeklyPlanner: () -> Unit,
    onOpenFridge: () -> Unit,
    onCookExpiringFridge: () -> Unit,
    onCreateNewRecipe: () -> Unit,
    onDownloadUpdate: () -> Unit
) {
    val pricesMap = remember(snapshot.prices) { snapshot.prices.associateBy { it.name.lowercase() } }
    val pendingShopping = remember(snapshot.shopping) { snapshot.shopping.filter { !it.isChecked && !it.isPantryAvailable } }
    val pendingBudget = remember(pendingShopping) { pendingShopping.sumOf { it.actualPriceThb ?: it.estimatedPriceThb } }
    val favCount = remember(snapshot.recipes) { snapshot.recipes.count { it.isFavorite } }
    val expiringFridge = remember(snapshot.fridgeItems) { snapshot.fridgeItems.filter { it.daysUntilExpiry() <= 3 } }
    val todayMeals = remember(snapshot.mealPlans) {
        val today = KruaFormat.todayIsoDayOfWeek()
        snapshot.mealPlans.filter { it.dayOfWeek == today }
    }
    val featured = remember(snapshot.recipes) {
        val favs = snapshot.recipes.filter { it.isFavorite }
        val aiOnes = snapshot.recipes.filter { it.source == RecipeSource.AI_GENERATED && !it.isFavorite }
        val rest = snapshot.recipes.filter { !it.isFavorite && it.source == RecipeSource.BUILTIN }
        (favs + aiOnes + rest).take(10)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Expressive Kitchen Hero Card
        item {
            Card(
                shape = KruaBentoShape,
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFFC94418), KruaTerracotta, Color(0xFFEA7A38))
                            )
                        )
                        .padding(22.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    "KruaAI • ครัวเอไอ",
                                    color = Color.White.copy(alpha = 0.88f),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "วันนี้ทำอะไรกินดี?",
                                    color = Color.White,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            Surface(
                                shape = KruaPillShape,
                                color = Color.White.copy(alpha = 0.2f)
                            ) {
                                Text(
                                    if (ui.geminiApiKey.isNotBlank()) "✨ AI พร้อม" else "📦 ออฟไลน์พร้อม",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Text(
                            "ปรับสูตรตามจำนวนคน × มื้อ หรือวัตถุดิบที่มี • คำนวณงบตลาดไทย & เก็บโน้ตปรับแก้ทุกครั้งที่ทำ",
                            color = Color.White.copy(alpha = 0.9f),
                            style = MaterialTheme.typography.bodySmall,
                            lineHeight = 18.sp
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HeroActionPill(
                                icon = Icons.Rounded.AutoAwesome,
                                label = "AI เชฟ",
                                modifier = Modifier.weight(1f),
                                onClick = { onNavigateTab(KruaTab.AI_CHEF) }
                            )
                            HeroActionPill(
                                icon = Icons.Rounded.Download,
                                label = "นำเข้าลิงก์",
                                modifier = Modifier.weight(1f),
                                onClick = onOpenAiImport
                            )
                            HeroActionPill(
                                icon = Icons.Rounded.CalendarMonth,
                                label = "ตารางสัปดาห์",
                                modifier = Modifier.weight(1f),
                                onClick = onOpenWeeklyPlanner
                            )
                            HeroActionPill(
                                icon = Icons.Rounded.Edit,
                                label = "จดสูตรเอง",
                                modifier = Modifier.weight(1f),
                                onClick = onCreateNewRecipe
                            )
                        }
                    }
                }
            }
        }

        // 1.5 Smart Fridge Expiry Alert Banner (#4 Pro Feature)
        if (expiringFridge.isNotEmpty()) {
            item {
                Card(
                    shape = KruaCardShape,
                    colors = CardDefaults.cardColors(containerColor = KruaSaffronBg),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("🧊", style = MaterialTheme.typography.headlineSmall)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "ของในตู้เย็นใกล้หมดอายุ (${expiringFridge.size} อย่าง)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF78350F)
                            )
                            Text(
                                expiringFridge.take(3).joinToString(", ") { it.name },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF92400E),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        FilledTonalButton(onClick = onCookExpiringFridge) {
                            Text("คิดเมนูเลย")
                        }
                    }
                }
            }
        }

        // 1.8 Today's Meal Plan Strip (#2 Pro Feature)
        if (todayMeals.isNotEmpty()) {
            item {
                Card(
                    shape = KruaCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = kruaBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "📅 เมนูวันนี้ (วัน${KruaFormat.dayOfWeekThai(KruaFormat.todayIsoDayOfWeek())})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold
                            )
                            TextButton(onClick = onOpenWeeklyPlanner) { Text("ดูทั้งสัปดาห์") }
                        }
                        todayMeals.forEach { m ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenRecipe(m.recipeId) }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${m.mealSlot.emoji} ${m.mealSlot.labelTh}: ${m.recipeTitle}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                Text("${m.servings} ที่ ›", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }

        // 2. OTA Update Banner (if GitHub has a newer release)
        ui.availableRelease?.let { rel ->
            item {
                Card(
                    shape = KruaCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(28.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "มีอัปเดต KruaAI v${rel.versionName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                rel.changelog.lines().firstOrNull().orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        FilledTonalButton(onClick = onDownloadUpdate) {
                            Text("อัปเดต")
                        }
                    }
                }
            }
        }

        // 3. 2x2 Bento Summary Grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BentoStatTile(
                        title = "คลังสูตรอร่อย",
                        value = "${snapshot.recipes.size} เมนู",
                        subtitle = "ไทย & นานาชาติ",
                        icon = Icons.Rounded.RestaurantMenu,
                        accent = KruaTerracotta,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigateTab(KruaTab.RECIPES) }
                    )
                    BentoStatTile(
                        title = "ของต้องจ่ายตลาด",
                        value = if (pendingShopping.isEmpty()) "ครบแล้ว" else "${pendingShopping.size} อย่าง",
                        subtitle = if (pendingBudget > 0) "งบ ~${KruaFormat.formatThb(pendingBudget)}" else "แตะดูโพยตลาด",
                        icon = Icons.Rounded.ShoppingCart,
                        accent = KruaBasil,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigateTab(KruaTab.MARKET) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BentoStatTile(
                        title = "บันทึกทำจริง",
                        value = "${snapshot.cookLogs.size} ครั้ง",
                        subtitle = "พร้อมโน้ตปรับแก้",
                        icon = Icons.Rounded.EditNote,
                        accent = KruaSaffron,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigateTab(KruaTab.RECIPES) }
                    )
                    BentoStatTile(
                        title = "เมนูโปรด",
                        value = "$favCount เมนู",
                        subtitle = "ค่าเริ่มต้น ${ui.defaultPeople} คน",
                        icon = Icons.Rounded.Favorite,
                        accent = KruaChili,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigateTab(KruaTab.RECIPES) }
                    )
                }
            }
        }

        // 4. Featured Mouthwatering Dish Carousel
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "🔥 สูตรยอดนิยมแนะนำวันนี้",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold
                )
                TextButton(onClick = { onNavigateTab(KruaTab.RECIPES) }) {
                    Text("ดูทั้งหมด")
                }
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(featured, key = { it.id }) { recipe ->
                    val breakdown = remember(recipe.id, ui.defaultPeople, pricesMap) {
                        ChefMathEngine.scaleRecipe(recipe, ui.defaultPeople, 1, pricesMap)
                    }
                    FeaturedDishCard(
                        recipe = recipe,
                        costPerServing = breakdown.costPerServingThb,
                        onClick = { onOpenRecipe(recipe.id) }
                    )
                }
            }
        }

        // 5. Recent Cook Journal & Refinement Notes
        item {
            Text(
                "📖 บันทึกการทำอาหารล่าสุด & โน้ตปรับแก้",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold
            )
        }

        if (snapshot.cookLogs.isEmpty()) {
            item {
                Card(
                    shape = KruaCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = kruaBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.OutdoorGrill, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "ยังไม่มีบันทึกการทำอาหาร",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "ลองเปิดเมนูแล้วกด 'บันทึกการทำจริง' เพื่อถ่ายรูปจานอร่อย + จดโน้ตปรับแก้รสชาติไว้ดูรอบหน้าได้เลย!",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            items(snapshot.cookLogs.take(5), key = { it.id }) { log ->
                Card(
                    shape = KruaCardShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = kruaBorder(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenRecipe(log.recipeId) }
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                log.recipeTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "⭐".repeat(log.rating.coerceIn(1, 5)),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        Text(
                            "${KruaFormat.formatDateBe(log.cookedAt)} • ทำ ${log.servingsMade} ที่" +
                                (log.actualCostThb?.let { " • จ่ายจริง ${KruaFormat.formatThb(it)}" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (log.adjustmentNotes.isNotBlank()) {
                            Surface(
                                shape = KruaChipShape,
                                color = KruaSaffronBg.copy(alpha = 0.85f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "📌 ปรับแก้รอบหน้า: ${log.adjustmentNotes}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF78350F),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        } else if (log.tasteNotes.isNotBlank()) {
                            Text(
                                log.tasteNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroActionPill(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = KruaChipShape,
        color = Color.White.copy(alpha = 0.22f),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(20.dp))
            Text(
                label,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun BentoStatTile(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        shape = KruaCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = kruaBorder(),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accent.copy(alpha = 0.14f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                }
            }
            Column {
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    value,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FeaturedDishCard(
    recipe: Recipe,
    costPerServing: Double,
    onClick: () -> Unit
) {
    Card(
        shape = KruaCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = kruaBorder(),
        modifier = Modifier
            .width(228.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(144.dp)
        ) {
            DishHeroImage(recipe = recipe, modifier = Modifier.fillMaxSize())
            Surface(
                shape = KruaPillShape,
                color = Color.Black.copy(alpha = 0.58f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            ) {
                Text(
                    "${recipe.cuisine.emoji} ${recipe.totalMinutes} นาที",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
            if (costPerServing > 0) {
                Surface(
                    shape = KruaPillShape,
                    color = KruaBasil.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                ) {
                    Text(
                        "~${KruaFormat.formatThb(costPerServing)}/จาน",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Text(
                recipe.title,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
            )
        }
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                recipe.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                minLines = 2
            )
        }
    }
}
