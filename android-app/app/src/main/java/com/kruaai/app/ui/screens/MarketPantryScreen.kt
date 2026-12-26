package com.kruaai.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.unit.dp
import com.kruaai.app.data.model.*
import com.kruaai.app.ui.components.ingredientEmoji
import com.kruaai.app.ui.theme.*

@Composable
fun MarketPantryScreen(
    snapshot: KruaSnapshot,
    onToggleChecked: (String) -> Unit,
    onUpdateActualPrice: (String, Double?) -> Unit,
    onDeleteShopping: (String) -> Unit,
    onAddManualShopping: (name: String, amount: Double, unit: String, zone: MarketZone, price: Double) -> Unit,
    onClearChecked: () -> Unit,
    onClearAll: () -> Unit,
    onTogglePantry: (String) -> Unit,
    onUpdateMasterPrice: (IngredientPriceItem, Double) -> Unit,
    buildShareText: () -> String
) {
    val context = LocalContext.current
    var subTab by remember { mutableIntStateOf(0) } // 0 = โพยจ่ายตลาด, 1 = คลังของติดครัว & ราคา
    var showAddDialog by remember { mutableStateOf(false) }
    var editingShoppingPrice by remember { mutableStateOf<ShoppingItem?>(null) }
    var editingMasterPrice by remember { mutableStateOf<IngredientPriceItem?>(null) }
    var pantrySearch by remember { mutableStateOf("") }

    val toBuyItems = remember(snapshot.shopping) { snapshot.shopping.filter { !it.isPantryAvailable } }
    val pantryMatchedItems = remember(snapshot.shopping) { snapshot.shopping.filter { it.isPantryAvailable } }
    val estTotal = remember(toBuyItems) { toBuyItems.sumOf { it.estimatedPriceThb } }
    val actualSpent = remember(toBuyItems) { toBuyItems.filter { it.isChecked }.sumOf { it.actualPriceThb ?: it.estimatedPriceThb } }
    val remainingCount = remember(toBuyItems) { toBuyItems.count { !it.isChecked } }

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
                    "จ่ายตลาด & ราคาของ",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold
                )
                if (subTab == 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalIconButton(onClick = { showAddDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = "เพิ่มรายการ")
                        }
                        FilledTonalIconButton(onClick = {
                            val shareText = buildShareText()
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            context.startActivity(Intent.createChooser(intent, "แชร์โพยจ่ายตลาด"))
                        }) {
                            Icon(Icons.Rounded.Share, contentDescription = "แชร์ส่ง LINE")
                        }
                    }
                }
            }
        }

        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = subTab == 0,
                    onClick = { subTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("🛒 โพยจ่ายตลาด (${toBuyItems.size})") }
                SegmentedButton(
                    selected = subTab == 1,
                    onClick = { subTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("🏠 ของติดครัว & ราคา") }
            }
        }

        if (subTab == 0) {
            // Budget Summary Card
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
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
                            Text(
                                "เหลือต้องซื้ออีก $remainingCount รายการ",
                                style = MaterialTheme.typography.labelMedium
                            )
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("🛒", style = MaterialTheme.typography.displaySmall)
                            Text("โพยจ่ายตลาดยังว่างอยู่", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "เลือกเมนูในคลังสูตรแล้วกด '+ ลงโพยตลาด' แอพจะรวมวัตถุดิบและแยกโซนตลาดสดให้เลย หรือกดปุ่ม + ด้านบนเพื่อจดเพิ่มเอง",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                // Grouped by Thai Market Zone!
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

                // Pantry staples already available at home
                if (pantryMatchedItems.isNotEmpty()) {
                    item {
                        Text(
                            "🏠 ของที่มีติดครัวแล้ว (ไม่รวมในงบซื้อ — เช็กก่อนไปตลาด)",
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
        } else {
            // Sub-tab 1: Pantry Staples & Master Market Prices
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
                            Switch(
                                checked = item.inPantryNow,
                                onCheckedChange = { onTogglePantry(item.name) }
                            )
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

    // Add manual shopping item dialog
    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var amt by remember { mutableStateOf("1") }
        var unit by remember { mutableStateOf("แพ็ค") }
        var price by remember { mutableStateOf("50") }
        var zone by remember { mutableStateOf(MarketZone.VEG_HERB) }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("เพิ่มของลงโพยจ่ายตลาด") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("ชื่อของที่ต้องซื้อ") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = amt,
                            onValueChange = { amt = it },
                            label = { Text("จำนวน") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = unit,
                            onValueChange = { unit = it },
                            label = { Text("หน่วย") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = price,
                        onValueChange = { price = it },
                        label = { Text("ราคาโดยประมาณ (฿)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("โซนตลาด:", style = MaterialTheme.typography.labelMedium)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MarketZone.entries.forEach { z ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { zone = z }
                            ) {
                                RadioButton(selected = zone == z, onClick = { zone = z })
                                Text("${z.emoji} ${z.labelTh}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        onAddManualShopping(name, amt.toDoubleOrNull() ?: 1.0, unit, zone, price.toDoubleOrNull() ?: 0.0)
                        showAddDialog = false
                    }
                }) { Text("เพิ่มรายการ") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("ยกเลิก") }
            }
        )
    }

    // Edit actual paid price on shopping item
    editingShoppingPrice?.let { item ->
        var priceText by remember(item.id) {
            mutableStateOf((item.actualPriceThb ?: item.estimatedPriceThb).toInt().toString())
        }
        AlertDialog(
            onDismissRequest = { editingShoppingPrice = null },
            title = { Text("บันทึกราคาจ่ายจริง") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${item.name} (${KruaFormat.formatQty(item.neededAmount, item.unit)})")
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = it },
                        label = { Text("ราคาที่จ่ายจริง (บาท)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateActualPrice(item.id, priceText.toDoubleOrNull())
                    editingShoppingPrice = null
                }) { Text("บันทึก & ติ๊กซื้อแล้ว") }
            },
            dismissButton = {
                TextButton(onClick = { editingShoppingPrice = null }) { Text("ยกเลิก") }
            }
        )
    }

    // Edit master market price
    editingMasterPrice?.let { item ->
        var priceText by remember(item.name) { mutableStateOf(item.refPriceThb.toInt().toString()) }
        AlertDialog(
            onDismissRequest = { editingMasterPrice = null },
            title = { Text("แก้ราคากลางตลาดไทย") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${item.name} (ต่อ 1 ${item.refUnit})")
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = it },
                        label = { Text("ราคา (บาท / ${item.refUnit})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    priceText.toDoubleOrNull()?.let { onUpdateMasterPrice(item, it) }
                    editingMasterPrice = null
                }) { Text("อัปเดตราคา") }
            },
            dismissButton = {
                TextButton(onClick = { editingMasterPrice = null }) { Text("ยกเลิก") }
            }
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
                    Text(
                        item.sourceRecipes,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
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
