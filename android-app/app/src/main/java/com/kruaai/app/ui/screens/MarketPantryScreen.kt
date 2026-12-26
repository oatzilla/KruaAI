package com.kruaai.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kruaai.app.data.model.*
import com.kruaai.app.ui.components.ingredientEmoji
import com.kruaai.app.ui.theme.*

@Composable
fun MarketPantryScreen(
    snapshot: KruaSnapshot,
    activeSubTab: Int,
    defaultPeople: Int,
    plannerBusy: Boolean,
    onSetSubTab: (Int) -> Unit,
    onOpenRecipe: (String) -> Unit,
    onToggleChecked: (String) -> Unit,
    onUpdateActualPrice: (String, Double?) -> Unit,
    onDeleteShopping: (String) -> Unit,
    onAddManualShopping: (name: String, amount: Double, unit: String, zone: MarketZone, price: Double) -> Unit,
    onClearChecked: () -> Unit,
    onClearAll: () -> Unit,
    onTogglePantry: (String) -> Unit,
    onUpdateMasterPrice: (IngredientPriceItem, Double) -> Unit,
    buildShareText: () -> String,
    // #2 Weekly Meal Planner
    onAssignMealPlan: (dayOfWeek: Int, slot: MealSlot, recipe: Recipe, servings: Int) -> Unit,
    onRemoveMealPlan: (String) -> Unit,
    onClearMealPlans: () -> Unit,
    onAiPlanWholeWeek: (String) -> Unit,
    onSendWeeklyPlanToMarket: () -> Unit,
    // #4 Smart Fridge Tracker
    onAddFridgeItem: (name: String, qty: Double, unit: String, zone: MarketZone, daysToExpire: Int, notes: String) -> Unit,
    onDeleteFridgeItem: (String) -> Unit,
    onCookExpiringFridge: () -> Unit
) {
    val context = LocalContext.current
    var showAddShoppingDialog by remember { mutableStateOf(false) }
    var showAddFridgeDialog by remember { mutableStateOf(false) }
    var showAiPlannerDialog by remember { mutableStateOf(false) }
    var pickingMealSlot by remember { mutableStateOf<Pair<Int, MealSlot>?>(null) }

    var editingShoppingPrice by remember { mutableStateOf<ShoppingItem?>(null) }
    var editingMasterPrice by remember { mutableStateOf<IngredientPriceItem?>(null) }
    var pantrySearch by remember { mutableStateOf("") }

    val toBuyItems = remember(snapshot.shopping) { snapshot.shopping.filter { !it.isPantryAvailable } }
    val pantryMatchedItems = remember(snapshot.shopping) { snapshot.shopping.filter { it.isPantryAvailable } }
    val estTotal = remember(toBuyItems) { toBuyItems.sumOf { it.estimatedPriceThb } }
    val actualSpent = remember(toBuyItems) { toBuyItems.filter { it.isChecked }.sumOf { it.actualPriceThb ?: it.estimatedPriceThb } }
    val remainingCount = remember(toBuyItems) { toBuyItems.count { !it.isChecked } }
    val expiringCount = remember(snapshot.fridgeItems) { snapshot.fridgeItems.count { it.daysUntilExpiry() <= 3 } }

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
                Text(
                    when (activeSubTab) {
                        1 -> "📅 ตารางอาหารรายสัปดาห์"
                        2 -> "🧊 ตู้เย็น & ราคาตลาด"
                        else -> "🛒 จ่ายตลาด & โพยซื้อของ"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (activeSubTab == 0) {
                        FilledTonalIconButton(onClick = { showAddShoppingDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = "เพิ่มรายการ")
                        }
                        FilledTonalIconButton(onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, buildShareText())
                            }
                            context.startActivity(Intent.createChooser(intent, "แชร์โพยจ่ายตลาด"))
                        }) {
                            Icon(Icons.Rounded.Share, contentDescription = "แชร์ส่ง LINE")
                        }
                    } else if (activeSubTab == 2) {
                        FilledTonalButton(onClick = { showAddFridgeDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("เก็บเข้าตู้เย็น")
                        }
                    }
                }
            }
        }

        // 3-Way Segmented Switcher
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = activeSubTab == 0,
                    onClick = { onSetSubTab(0) },
                    shape = SegmentedButtonDefaults.itemShape(0, 3)
                ) { Text("🛒 โพย (${toBuyItems.size})") }
                SegmentedButton(
                    selected = activeSubTab == 1,
                    onClick = { onSetSubTab(1) },
                    shape = SegmentedButtonDefaults.itemShape(1, 3)
                ) { Text("📅 สัปดาห์ (${snapshot.mealPlans.size})") }
                SegmentedButton(
                    selected = activeSubTab == 2,
                    onClick = { onSetSubTab(2) },
                    shape = SegmentedButtonDefaults.itemShape(2, 3)
                ) { Text("🧊 ตู้เย็น (${snapshot.fridgeItems.size})") }
            }
        }

        when (activeSubTab) {
            0 -> {
                // ---- Sub-Tab 0: Market Checklist ----
                item {
                    Card(
                        shape = KruaBentoShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("งบประมาณของต้องซื้อ", style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        KruaFormat.formatThb(estTotal),
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("จ่ายแล้ว (ติ๊กซื้อ)", style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        KruaFormat.formatThb(actualSpent),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = KruaBasil
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("เหลือต้องซื้ออีก $remainingCount รายการ", style = MaterialTheme.typography.labelMedium)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (toBuyItems.any { it.isChecked }) {
                                        TextButton(onClick = onClearChecked) { Text("ล้างที่ซื้อแล้ว") }
                                    }
                                    if (snapshot.shopping.isNotEmpty()) {
                                        TextButton(onClick = onClearAll) { Text("ล้างทั้งหมด") }
                                    }
                                }
                            }
                        }
                    }
                }

                if (snapshot.shopping.isEmpty()) {
                    item {
                        Card(
                            shape = KruaCardShape,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = kruaBorder(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("🛒", style = MaterialTheme.typography.displaySmall)
                                Text("โพยจ่ายตลาดยังว่างอยู่", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "เลือกเมนูในคลังสูตรแล้วกด '+ ลงโพยตลาด' หรือจัดตารางอาหารรายสัปดาห์แล้วรวมวัตถุดิบลงโพยทีเดียวได้เลย!",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    MarketZone.entries.sortedBy { it.sortOrder }.forEach { zone ->
                        val zoneList = toBuyItems.filter { it.marketZone == zone }
                        if (zoneList.isNotEmpty()) {
                            item(key = "zone_${zone.name}") {
                                Text(
                                    "${zone.emoji} ${zone.labelTh} (${zoneList.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            items(zoneList, key = { it.id }) { item ->
                                ShoppingItemRow(
                                    item = item,
                                    onToggle = { onToggleChecked(item.id) },
                                    onEditPrice = { editingShoppingPrice = item },
                                    onDelete = { onDeleteShopping(item.id) }
                                )
                            }
                        }
                    }

                    if (pantryMatchedItems.isNotEmpty()) {
                        item {
                            Text(
                                "🏠 ของที่มีติดครัวแล้ว (เช็กก่อนซื้อ)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = KruaBasil,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(pantryMatchedItems, key = { it.id }) { item ->
                            ShoppingItemRow(
                                item = item,
                                onToggle = { onToggleChecked(item.id) },
                                onEditPrice = { editingShoppingPrice = item },
                                onDelete = { onDeleteShopping(item.id) }
                            )
                        }
                    }
                }
            }

            1 -> {
                // ---- Sub-Tab 1: #2 Weekly Meal Planner ----
                item {
                    Card(
                        shape = KruaBentoShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "วางแผนมื้ออร่อย 7 วัน (จันทร์–อาทิตย์)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                "แตะเลือกเมนูในแต่ละวัน หรือให้ AI จัดตาราง 7 วันให้อัตโนมัติ แล้วกดปุ่มเดียวรวมวัตถุดิบทั้งสัปดาห์ลงโพยตลาด!",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { showAiPlannerDialog = true },
                                    enabled = !plannerBusy,
                                    shape = KruaChipShape,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (plannerBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                        Spacer(Modifier.width(6.dp))
                                        Text("กำลังจัด...")
                                    } else {
                                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("AI จัด 7 วัน", fontWeight = FontWeight.Bold)
                                    }
                                }
                                FilledTonalButton(
                                    onClick = onSendWeeklyPlanToMarket,
                                    enabled = snapshot.mealPlans.isNotEmpty(),
                                    shape = KruaChipShape,
                                    modifier = Modifier.weight(1.1f)
                                ) {
                                    Icon(Icons.Rounded.AddShoppingCart, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("รวมลงโพยตลาด", fontWeight = FontWeight.Bold)
                                }
                            }
                            if (snapshot.mealPlans.isNotEmpty()) {
                                TextButton(onClick = onClearMealPlans, modifier = Modifier.align(Alignment.End)) {
                                    Text("ล้างตารางทั้งหมด")
                                }
                            }
                        }
                    }
                }

                val todayIso = KruaFormat.todayIsoDayOfWeek()
                items((1..7).toList(), key = { "day_$it" }) { day ->
                    val dayEntries = snapshot.mealPlans.filter { it.dayOfWeek == day }
                    val isToday = day == todayIso
                    Card(
                        shape = KruaCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = if (isToday) androidx.compose.foundation.BorderStroke(1.5.dp, KruaTerracotta) else kruaBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "วัน${KruaFormat.dayOfWeekThai(day)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    if (isToday) {
                                        Surface(shape = KruaPillShape, color = KruaTerracotta) {
                                            Text(
                                                "วันนี้",
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text("${dayEntries.size} มื้อ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            MealSlot.entries.forEach { slot ->
                                val entry = dayEntries.find { it.mealSlot == slot }
                                Surface(
                                    shape = KruaChipShape,
                                    color = if (entry != null) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (entry != null) onOpenRecipe(entry.recipeId)
                                            else pickingMealSlot = day to slot
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("${slot.emoji} ${slot.labelTh}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (entry != null) {
                                            Text(
                                                "${entry.recipeTitle} (${entry.servings} ที่)",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(
                                                onClick = { pickingMealSlot = day to slot },
                                                modifier = Modifier.size(26.dp)
                                            ) { Icon(Icons.Rounded.SwapHoriz, contentDescription = "เปลี่ยน", modifier = Modifier.size(16.dp)) }
                                            IconButton(
                                                onClick = { onRemoveMealPlan(entry.id) },
                                                modifier = Modifier.size(26.dp)
                                            ) { Icon(Icons.Rounded.Close, contentDescription = "ลบ", modifier = Modifier.size(16.dp)) }
                                        } else {
                                            Text(
                                                "+ เลือกเมนู",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                // ---- Sub-Tab 2: #4 Smart Fridge Expiry Tracker + Pantry Master Prices ----
                item {
                    Card(
                        shape = KruaBentoShape,
                        colors = CardDefaults.cardColors(
                            containerColor = if (expiringCount > 0) KruaSaffronBg else MaterialTheme.colorScheme.secondaryContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                if (expiringCount > 0) "⚠️ มีของในตู้เย็นใกล้หมดอายุ $expiringCount อย่าง!"
                                else "🧊 ติดตามของสดในตู้เย็น & วันหมดอายุ",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (expiringCount > 0) Color(0xFF78350F) else MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                "จดของสดที่ซื้อเข้าตู้เย็นพร้อมวันหมดอายุ เพื่อเตือนก่อนเน่าเสีย และกดให้ AI คิดเมนูเคลียร์ตู้เย็นได้ทันที",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (expiringCount > 0) Color(0xFF92400E) else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                            )
                            if (snapshot.fridgeItems.isNotEmpty()) {
                                Button(
                                    onClick = onCookExpiringFridge,
                                    shape = KruaChipShape,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("✨ ใช้ของใกล้หมดอายุคิดเมนูเลย!", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                if (snapshot.fridgeItems.isNotEmpty()) {
                    items(snapshot.fridgeItems, key = { it.id }) { fItem ->
                        val daysLeft = fItem.daysUntilExpiry()
                        val badgeColor = when {
                            daysLeft < 0 -> KruaChili
                            daysLeft <= 2 -> KruaSaffron
                            else -> KruaBasil
                        }
                        val badgeLabel = when {
                            daysLeft < 0 -> "หมดอายุแล้ว ${-daysLeft} วัน"
                            daysLeft == 0 -> "หมดอายุวันนี้!"
                            else -> "เหลืออีก $daysLeft วัน"
                        }
                        Card(
                            shape = KruaCardShape,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = kruaBorder(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(ingredientEmoji(fItem.name, fItem.marketZone.emoji), style = MaterialTheme.typography.titleLarge)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${fItem.name} • ${KruaFormat.formatQty(fItem.quantity, fItem.unit)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "หมดอายุ ${KruaFormat.formatDateBe(fItem.expiresAt)}" +
                                            (if (fItem.notes.isNotBlank()) " • ${fItem.notes}" else ""),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(shape = KruaPillShape, color = badgeColor.copy(alpha = 0.16f)) {
                                    Text(
                                        badgeLabel,
                                        color = badgeColor,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                                IconButton(onClick = { onDeleteFridgeItem(fItem.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "ลบ", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                // Pantry & Thai Market Master Prices section
                item {
                    Text(
                        "🏠 ของติดครัว & ราคากลางตลาดไทย (${snapshot.prices.size} รายการ)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                item {
                    OutlinedTextField(
                        value = pantrySearch,
                        onValueChange = { pantrySearch = it },
                        placeholder = { Text("ค้นหาวัตถุดิบเพื่อเช็กของติดครัว หรือแก้ราคาตลาด...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        shape = KruaCardShape,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                val filteredPrices = snapshot.prices.filter {
                    pantrySearch.isBlank() || it.name.contains(pantrySearch, ignoreCase = true)
                }

                items(filteredPrices, key = { it.name }) { item ->
                    Card(
                        shape = KruaCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = kruaBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(ingredientEmoji(item.name, item.marketZone.emoji), style = MaterialTheme.typography.titleLarge)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { editingMasterPrice = item }
                            ) {
                                Text(item.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "${KruaFormat.formatThb(item.refPriceThb)} / ${item.refUnit} • แตะแก้ราคา",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Switch(checked = item.inPantryNow, onCheckedChange = { onTogglePantry(item.name) })
                                Text(
                                    if (item.inPantryNow) "มีติดครัว" else "ต้องซื้อ",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (item.inPantryNow) KruaBasil else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Dialog: Pick Recipe for Meal Plan Slot ----
    pickingMealSlot?.let { (day, slot) ->
        var q by remember { mutableStateOf("") }
        var srv by remember { mutableIntStateOf(defaultPeople) }
        val filtered = snapshot.recipes.filter { q.isBlank() || it.title.contains(q, ignoreCase = true) }
        AlertDialog(
            onDismissRequest = { pickingMealSlot = null },
            title = { Text("เลือกเมนูวัน${KruaFormat.dayOfWeekThai(day)} (${slot.labelTh})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = q,
                            onValueChange = { q = it },
                            placeholder = { Text("ค้นหาเมนู...") },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f)
                        )
                        OutlinedTextField(
                            value = srv.toString(),
                            onValueChange = { srv = it.toIntOrNull()?.coerceIn(1, 20) ?: srv },
                            label = { Text("กี่ที่") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(0.6f)
                        )
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(filtered, key = { it.id }) { rec ->
                            Surface(
                                shape = KruaChipShape,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onAssignMealPlan(day, slot, rec, srv)
                                        pickingMealSlot = null
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(rec.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Text("${rec.cuisine.emoji} ${rec.totalMinutes}น.", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickingMealSlot = null }) { Text("ปิด") }
            }
        )
    }

    // ---- Dialog: AI Plan Whole Week ----
    if (showAiPlannerDialog) {
        var goal by remember { mutableStateOf("อร่อย หลากหลาย ทำง่าย คุ้มงบ") }
        val presets = listOf("เน้นโปรตีนสูง คลีน", "อาหารไทยล้วนประหยัดงบ", "ไม่เผ็ดกินได้ทั้งบ้าน", "ไทยสลับญี่ปุ่น-เกาหลี")
        AlertDialog(
            onDismissRequest = { showAiPlannerDialog = false },
            title = { Text("✨ ให้ AI จัดตารางอาหาร 7 วัน") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ระบุเป้าหมายการกินสัปดาห์นี้ (สำหรับ $defaultPeople คน):", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = goal,
                        onValueChange = { goal = it },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(presets) { p ->
                            AssistChip(onClick = { goal = p }, label = { Text(p) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showAiPlannerDialog = false
                    onAiPlanWholeWeek(goal)
                }) { Text("จัดตารางเลย!") }
            },
            dismissButton = {
                TextButton(onClick = { showAiPlannerDialog = false }) { Text("ยกเลิก") }
            }
        )
    }

    // ---- Dialog: Add Fridge Item ----
    if (showAddFridgeDialog) {
        var name by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("1") }
        var unit by remember { mutableStateOf("แพ็ค") }
        var days by remember { mutableStateOf("4") }
        var notes by remember { mutableStateOf("") }
        var zone by remember { mutableStateOf(MarketZone.VEG_HERB) }
        AlertDialog(
            onDismissRequest = { showAddFridgeDialog = false },
            title = { Text("🧊 เพิ่มของสดเข้าตู้เย็น") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("ชื่อของสด *") }, placeholder = { Text("เช่น อกไก่, ไข่ไก่, ผักกาดขาว") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("จำนวน") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("หน่วย") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = days, onValueChange = { days = it }, label = { Text("เก็บได้อีกกี่วัน (วันหมดอายุ)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2 to "2 วัน", 4 to "4 วัน", 7 to "1 สัปดาห์", 14 to "2 สัปดาห์").forEach { (d, lbl) ->
                            item { AssistChip(onClick = { days = d.toString() }, label = { Text(lbl) }) }
                        }
                    }
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("โน้ต (เช่น ช่องฟรีซ / ช่องผัก)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(MarketZone.entries) { z ->
                            FilterChip(selected = zone == z, onClick = { zone = z }, label = { Text(z.emoji) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        onAddFridgeItem(name, qty.toDoubleOrNull() ?: 1.0, unit, zone, days.toIntOrNull() ?: 4, notes)
                        showAddFridgeDialog = false
                    }
                }) { Text("เก็บเข้าตู้เย็น") }
            },
            dismissButton = {
                TextButton(onClick = { showAddFridgeDialog = false }) { Text("ยกเลิก") }
            }
        )
    }

    // Add manual shopping item dialog
    if (showAddShoppingDialog) {
        var name by remember { mutableStateOf("") }
        var amt by remember { mutableStateOf("1") }
        var unit by remember { mutableStateOf("แพ็ค") }
        var price by remember { mutableStateOf("50") }
        var zone by remember { mutableStateOf(MarketZone.VEG_HERB) }

        AlertDialog(
            onDismissRequest = { showAddShoppingDialog = false },
            title = { Text("เพิ่มของลงโพยจ่ายตลาด") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("ชื่อของที่ต้องซื้อ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = amt, onValueChange = { amt = it }, label = { Text("จำนวน") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("หน่วย") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("ราคาโดยประมาณ (฿)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(MarketZone.entries) { z ->
                            FilterChip(selected = zone == z, onClick = { zone = z }, label = { Text("${z.emoji} ${z.labelTh.substringBefore(" ")}") })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        onAddManualShopping(name, amt.toDoubleOrNull() ?: 1.0, unit, zone, price.toDoubleOrNull() ?: 0.0)
                        showAddShoppingDialog = false
                    }
                }) { Text("เพิ่มรายการ") }
            },
            dismissButton = { TextButton(onClick = { showAddShoppingDialog = false }) { Text("ยกเลิก") } }
        )
    }

    editingShoppingPrice?.let { item ->
        var priceText by remember(item.id) { mutableStateOf((item.actualPriceThb ?: item.estimatedPriceThb).toInt().toString()) }
        AlertDialog(
            onDismissRequest = { editingShoppingPrice = null },
            title = { Text("บันทึกราคาจ่ายจริง") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${item.name} (${KruaFormat.formatQty(item.neededAmount, item.unit)})")
                    OutlinedTextField(value = priceText, onValueChange = { priceText = it }, label = { Text("ราคาที่จ่ายจริง (บาท)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateActualPrice(item.id, priceText.toDoubleOrNull())
                    editingShoppingPrice = null
                }) { Text("บันทึก & ติ๊กซื้อแล้ว") }
            },
            dismissButton = { TextButton(onClick = { editingShoppingPrice = null }) { Text("ยกเลิก") } }
        )
    }

    editingMasterPrice?.let { item ->
        var priceText by remember(item.name) { mutableStateOf(item.refPriceThb.toInt().toString()) }
        AlertDialog(
            onDismissRequest = { editingMasterPrice = null },
            title = { Text("แก้ราคากลางตลาดไทย") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${item.name} (ต่อ 1 ${item.refUnit})")
                    OutlinedTextField(value = priceText, onValueChange = { priceText = it }, label = { Text("ราคา (บาท / ${item.refUnit})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    priceText.toDoubleOrNull()?.let { onUpdateMasterPrice(item, it) }
                    editingMasterPrice = null
                }) { Text("อัปเดตราคา") }
            },
            dismissButton = { TextButton(onClick = { editingMasterPrice = null }) { Text("ยกเลิก") } }
        )
    }
}

@Composable
private fun ShoppingItemRow(
    item: ShoppingItem,
    onToggle: () -> Unit,
    onEditPrice: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = KruaCardShape,
        colors = CardDefaults.cardColors(
            containerColor = if (item.isChecked) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.surface
        ),
        border = kruaBorder(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Checkbox(checked = item.isChecked, onCheckedChange = { onToggle() })
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "${item.name} • ${KruaFormat.formatQty(item.neededAmount, item.unit)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    textDecoration = if (item.isChecked) TextDecoration.LineThrough else TextDecoration.None
                )
                if (item.sourceRecipes.isNotBlank()) {
                    Text(item.sourceRecipes, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            Surface(
                shape = KruaPillShape,
                color = if (item.actualPriceThb != null) KruaBasilBg else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.clickable(onClick = onEditPrice)
            ) {
                val p = item.actualPriceThb ?: item.estimatedPriceThb
                Text(
                    if (item.actualPriceThb != null) KruaFormat.formatThb(p) else "~${KruaFormat.formatThb(p)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (item.actualPriceThb != null) Color(0xFF14532D) else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "ลบ", modifier = Modifier.size(16.dp))
            }
        }
    }
}
