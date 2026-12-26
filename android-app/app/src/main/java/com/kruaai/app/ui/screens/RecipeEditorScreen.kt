package com.kruaai.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kruaai.app.data.model.*
import com.kruaai.app.ui.theme.*
import java.util.UUID

private data class DraftIngredient(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val amountText: String = "100",
    val unit: String = "กรัม",
    val zone: MarketZone = MarketZone.MEAT_SEAFOOD,
    val scaleMode: ScaleMode = ScaleMode.LINEAR
)

private data class DraftStep(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "",
    val timerMinText: String = "0"
)

/**
 * #3 Pro Feature: Full Create & Edit Custom Recipe Screen.
 * Lets users write family secret recipes or customize any built-in/AI recipe!
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeEditorScreen(
    existingRecipe: Recipe?,
    onBack: () -> Unit,
    onSave: (Recipe) -> Unit
) {
    var title by remember { mutableStateOf(existingRecipe?.title ?: "") }
    var subtitle by remember { mutableStateOf(existingRecipe?.subtitle ?: "") }
    var cuisine by remember { mutableStateOf(existingRecipe?.cuisine ?: CuisineType.THAI) }
    var category by remember { mutableStateOf(existingRecipe?.category ?: DishCategory.STIR_FRY) }
    var servingsText by remember { mutableStateOf((existingRecipe?.baseServings ?: 2).toString()) }
    var prepText by remember { mutableStateOf((existingRecipe?.prepMinutes ?: 10).toString()) }
    var cookText by remember { mutableStateOf((existingRecipe?.cookMinutes ?: 15).toString()) }
    var caloriesText by remember { mutableStateOf((existingRecipe?.caloriesPerServing ?: 450).toString()) }
    var spiceLevel by remember { mutableIntStateOf(existingRecipe?.spiceLevel ?: 1) }
    var chefTips by remember { mutableStateOf(existingRecipe?.chefTips ?: "") }

    val ingredients = remember {
        mutableStateListOf<DraftIngredient>().apply {
            if (existingRecipe != null && existingRecipe.ingredients.isNotEmpty()) {
                addAll(existingRecipe.ingredients.map {
                    DraftIngredient(
                        id = it.id,
                        name = it.name,
                        amountText = it.amount.toString().removeSuffix(".0"),
                        unit = it.unit,
                        zone = it.marketZone,
                        scaleMode = it.scaleMode
                    )
                })
            } else {
                add(DraftIngredient(name = "", amountText = "200", unit = "กรัม"))
                add(DraftIngredient(name = "", amountText = "1", unit = "ช้อนโต๊ะ", zone = MarketZone.SAUCE_SPICE, scaleMode = ScaleMode.SEASONING))
            }
        }
    }

    val steps = remember {
        mutableStateListOf<DraftStep>().apply {
            if (existingRecipe != null && existingRecipe.steps.isNotEmpty()) {
                addAll(existingRecipe.steps.map {
                    DraftStep(text = it.instruction, timerMinText = (it.timerSeconds / 60).toString())
                })
            } else {
                add(DraftStep(text = "", timerMinText = "0"))
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (existingRecipe == null) "✍️ จดสูตรอาหารใหม่" else "✏️ แก้ไขสูตรอาหาร",
                        fontWeight = FontWeight.ExtraBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "กลับ")
                    }
                },
                actions = {
                    Button(
                        onClick = {
                            val cleanTitle = title.trim()
                            if (cleanTitle.isBlank()) return@Button
                            val recipeId = existingRecipe?.id ?: "custom_${UUID.randomUUID().toString().take(8)}"
                            val defaultPhoto = existingRecipe?.photoKey ?: when (cuisine) {
                                CuisineType.JAPANESE -> "dish_japanese"
                                CuisineType.KOREAN -> "dish_korean"
                                CuisineType.WESTERN -> "dish_western"
                                else -> when (category) {
                                    DishCategory.SOUP_BOIL -> "dish_thai_soup"
                                    DishCategory.CURRY -> "dish_thai_curry"
                                    DishCategory.SALAD_ISAN -> "dish_thai_salad"
                                    DishCategory.NOODLE_RICE -> "dish_thai_noodle"
                                    else -> "dish_thai_stirfry"
                                }
                            }
                            val finalIngs = ingredients
                                .filter { it.name.isNotBlank() }
                                .mapIndexed { idx, d ->
                                    RecipeIngredient(
                                        id = "${recipeId}_i${idx + 1}",
                                        recipeId = recipeId,
                                        name = d.name.trim(),
                                        amount = d.amountText.toDoubleOrNull()?.coerceAtLeast(0.1) ?: 1.0,
                                        unit = d.unit.trim().ifBlank { "กรัม" },
                                        section = if (d.zone == MarketZone.SAUCE_SPICE) IngredientSection.SEASONING
                                        else if (d.zone == MarketZone.VEG_HERB) IngredientSection.VEG
                                        else IngredientSection.MAIN,
                                        marketZone = d.zone,
                                        scaleMode = d.scaleMode
                                    )
                                }
                            val finalSteps = steps
                                .filter { it.text.isNotBlank() }
                                .mapIndexed { idx, s ->
                                    RecipeStep(
                                        order = idx + 1,
                                        instruction = s.text.trim(),
                                        timerSeconds = ((s.timerMinText.toDoubleOrNull() ?: 0.0) * 60).toInt().coerceAtLeast(0)
                                    )
                                }
                            val saved = (existingRecipe ?: Recipe(id = recipeId, title = cleanTitle, source = RecipeSource.USER_CUSTOM)).copy(
                                title = cleanTitle,
                                subtitle = subtitle.trim().ifBlank { "สูตรประจำบ้านของฉัน" },
                                cuisine = cuisine,
                                category = category,
                                baseServings = servingsText.toIntOrNull()?.coerceIn(1, 30) ?: 2,
                                prepMinutes = prepText.toIntOrNull()?.coerceIn(1, 180) ?: 10,
                                cookMinutes = cookText.toIntOrNull()?.coerceIn(1, 300) ?: 15,
                                spiceLevel = spiceLevel,
                                caloriesPerServing = caloriesText.toIntOrNull()?.coerceIn(50, 2500) ?: 450,
                                photoKey = defaultPhoto,
                                chefTips = chefTips.trim(),
                                ingredients = finalIngs,
                                steps = finalSteps
                            )
                            onSave(saved)
                        },
                        enabled = title.isNotBlank(),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text("บันทึก", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    ) { pad ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("ชื่อเมนูอาหาร *") },
                    placeholder = { Text("เช่น กะเพราสูตรคุณแม่, ต้มจับฉ่าย") },
                    singleLine = true,
                    shape = KruaChipShape,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                OutlinedTextField(
                    value = subtitle,
                    onValueChange = { subtitle = it },
                    label = { Text("คำอธิบายสั้นๆ") },
                    singleLine = true,
                    shape = KruaChipShape,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Text("สัญชาติอาหาร", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(CuisineType.entries) { c ->
                        FilterChip(
                            selected = cuisine == c,
                            onClick = { cuisine = c },
                            label = { Text("${c.emoji} ${c.labelTh}") }
                        )
                    }
                }
            }

            item {
                Text("หมวดหมู่", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(DishCategory.entries) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text("${cat.emoji} ${cat.labelTh}") }
                        )
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = servingsText,
                        onValueChange = { servingsText = it },
                        label = { Text("สำหรับ (ที่)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = prepText,
                        onValueChange = { prepText = it },
                        label = { Text("เตรียม (น.)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cookText,
                        onValueChange = { cookText = it },
                        label = { Text("ปรุง (น.)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = caloriesText,
                        onValueChange = { caloriesText = it },
                        label = { Text("kcal") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("ระดับความเผ็ด: ${KruaFormat.spiceLabel(spiceLevel)}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (0..3).forEach { lvl ->
                            FilterChip(
                                selected = spiceLevel == lvl,
                                onClick = { spiceLevel = lvl },
                                label = { Text("$lvl") }
                            )
                        }
                    }
                }
            }

            // Ingredients section
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🧺 วัตถุดิบ (${ingredients.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                    FilledTonalButton(onClick = { ingredients.add(DraftIngredient()) }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("เพิ่มวัตถุดิบ")
                    }
                }
            }

            itemsIndexed(ingredients, key = { _, item -> item.id }) { idx, ing ->
                Card(
                    shape = KruaChipShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = kruaBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = ing.name,
                                onValueChange = { ingredients[idx] = ing.copy(name = it) },
                                label = { Text("ชื่อวัตถุดิบ") },
                                singleLine = true,
                                modifier = Modifier.weight(1.4f)
                            )
                            OutlinedTextField(
                                value = ing.amountText,
                                onValueChange = { ingredients[idx] = ing.copy(amountText = it) },
                                label = { Text("จำนวน") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(0.75f)
                            )
                            OutlinedTextField(
                                value = ing.unit,
                                onValueChange = { ingredients[idx] = ing.copy(unit = it) },
                                label = { Text("หน่วย") },
                                singleLine = true,
                                modifier = Modifier.weight(0.85f)
                            )
                            if (ingredients.size > 1) {
                                IconButton(onClick = { ingredients.removeAt(idx) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "ลบ")
                                }
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(MarketZone.entries) { z ->
                                FilterChip(
                                    selected = ing.zone == z,
                                    onClick = {
                                        val sm = if (z == MarketZone.SAUCE_SPICE) ScaleMode.SEASONING else ScaleMode.LINEAR
                                        ingredients[idx] = ing.copy(zone = z, scaleMode = sm)
                                    },
                                    label = { Text("${z.emoji} ${z.labelTh.substringBefore(" ")}") }
                                )
                            }
                        }
                    }
                }
            }

            // Steps section
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🔥 วิธีทำ (${steps.size} ขั้น)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                    FilledTonalButton(onClick = { steps.add(DraftStep()) }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("เพิ่มขั้นตอน")
                    }
                }
            }

            itemsIndexed(steps, key = { _, s -> s.id }) { idx, step ->
                Card(
                    shape = KruaChipShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = kruaBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("ขั้นตอนที่ ${idx + 1}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = step.timerMinText,
                                    onValueChange = { steps[idx] = step.copy(timerMinText = it) },
                                    label = { Text("จับเวลา (นาที)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.width(126.dp)
                                )
                                if (steps.size > 1) {
                                    IconButton(onClick = { steps.removeAt(idx) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "ลบ")
                                    }
                                }
                            }
                        }
                        OutlinedTextField(
                            value = step.text,
                            onValueChange = { steps[idx] = step.copy(text = it) },
                            placeholder = { Text("อธิบายวิธีทำขั้นตอนนี้...") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = chefTips,
                    onValueChange = { chefTips = it },
                    label = { Text("👨‍🍳 เคล็ดลับความอร่อย (ไม่บังคับ)") },
                    minLines = 2,
                    shape = KruaChipShape,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
