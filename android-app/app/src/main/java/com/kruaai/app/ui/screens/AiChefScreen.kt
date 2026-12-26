package com.kruaai.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.kruaai.app.data.model.*
import com.kruaai.app.engine.ChefMathEngine
import com.kruaai.app.ui.KruaUiState
import com.kruaai.app.ui.components.DishHeroImage
import com.kruaai.app.ui.theme.*
import java.io.File

@Composable
fun AiChefScreen(
    ui: KruaUiState,
    snapshot: KruaSnapshot,
    onSetSubMode: (Int) -> Unit,
    onAskRecipe: (prompt: String, people: Int, meals: Int, budgetThb: Int?, dietary: String) -> Unit,
    onImportDraftChange: (String) -> Unit,
    onImportUrlOrText: (String) -> Unit,
    onScanRecipePhoto: (Uri) -> Unit,
    onSaveGeneratedRecipe: (openAfterSave: Boolean) -> Unit,
    onAddGeneratedToMarket: (ScaledRecipeBreakdown) -> Unit,
    onPickPantryPhoto: (Uri) -> Unit,
    onClearPantryPhoto: () -> Unit,
    onAnalyzePantry: (String) -> Unit,
    onGoToSettingsForKey: () -> Unit
) {
    val modeIndex = ui.aiChefSubMode
    var prompt by remember { mutableStateOf("") }
    var people by remember { mutableIntStateOf(ui.defaultPeople) }
    var meals by remember { mutableIntStateOf(1) }
    var budgetText by remember { mutableStateOf("") }
    var dietary by remember { mutableStateOf("") }

    var pantryText by remember(ui.pantryPromptPrefill) { mutableStateOf(ui.pantryPromptPrefill) }

    val fridgePhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onPickPantryPhoto(uri)
    }
    val cookbookPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) onScanRecipePhoto(uri)
    }

    val pricesMap = remember(snapshot.prices) { snapshot.prices.associateBy { it.name.lowercase() } }

    val quickPrompts = listOf(
        "ข้าวซอยไก่สูตรเชียงใหม่",
        "หมูกรอบคั่วพริกเกลือ",
        "สุกี้แห้งหมูนุ่มน้ำจิ้มแซ่บ",
        "แกงไตปลาปักษ์ใต้",
        "ต้มโคล้งปลากรอบ",
        "บิบิมบับเกาหลีคลีน"
    )
    val dietChips = listOf("ไม่เผ็ด", "คลีนโปรตีนสูง", "หม้อทอดไร้น้ำมัน", "งบประหยัด", "มังสวิรัติ")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "✨ AI เชฟ & นำเข้าสูตร",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    "ขับเคลื่อนด้วย Gemini 3.5 Flash-Lite — คิดสูตรใหม่, แกะสูตรจากลิงก์ YouTube/TikTok/เว็บ, สแกนหน้าหนังสือสูตร หรือถ่ายรูปของในตู้เย็น",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Missing API Key helper banner
        if (ui.geminiApiKey.isBlank()) {
            item {
                Card(
                    shape = KruaCardShape,
                    colors = CardDefaults.cardColors(containerColor = KruaSaffronBg),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = Color(0xFFB45309))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "ยังไม่เชื่อมต่อ Gemini API Key (ใช้ฟรี!)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF78350F)
                            )
                            Text(
                                "วาง Key ฟรีจาก Google AI Studio ในหน้าตั้งค่าเพื่อปลดล็อก AI เชฟเต็มรูปแบบ",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF92400E)
                            )
                        }
                        FilledTonalButton(onClick = onGoToSettingsForKey) { Text("ตั้งค่า") }
                    }
                }
            }
        }

        // 3-Mode Switcher
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = modeIndex == 0,
                    onClick = { onSetSubMode(0) },
                    shape = SegmentedButtonDefaults.itemShape(0, 3)
                ) { Text("✨ ขอสูตร") }
                SegmentedButton(
                    selected = modeIndex == 1,
                    onClick = { onSetSubMode(1) },
                    shape = SegmentedButtonDefaults.itemShape(1, 3)
                ) { Text("📥 ลิงก์/สแกน") }
                SegmentedButton(
                    selected = modeIndex == 2,
                    onClick = { onSetSubMode(2) },
                    shape = SegmentedButtonDefaults.itemShape(2, 3)
                ) { Text("🧊 ตู้เย็น") }
            }
        }

        when (modeIndex) {
            0 -> {
                item {
                    Card(
                        shape = KruaBentoShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = kruaBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = prompt,
                                onValueChange = { prompt = it },
                                label = { Text("อยากทำเมนูอะไร? (พิมพ์ได้ทุกเมนูในโลก)") },
                                placeholder = { Text("เช่น ข้าวซอยไก่, หมูสามชั้นทอดน้ำปลา, ราเมงทงคตสึ...") },
                                minLines = 2,
                                shape = KruaChipShape,
                                modifier = Modifier.fillMaxWidth()
                            )

                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(quickPrompts) { sample ->
                                    AssistChip(onClick = { prompt = sample }, label = { Text(sample) })
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = people.toString(),
                                    onValueChange = { people = it.toIntOrNull()?.coerceIn(1, 20) ?: people },
                                    label = { Text("จำนวนคน") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = meals.toString(),
                                    onValueChange = { meals = it.toIntOrNull()?.coerceIn(1, 14) ?: meals },
                                    label = { Text("จำนวนมื้อ") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = budgetText,
                                    onValueChange = { budgetText = it },
                                    label = { Text("งบ (฿)") },
                                    placeholder = { Text("ไม่จำกัด") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1.1f)
                                )
                            }

                            OutlinedTextField(
                                value = dietary,
                                onValueChange = { dietary = it },
                                label = { Text("เงื่อนไขพิเศษ (ไม่บังคับ)") },
                                placeholder = { Text("เช่น ไม่ใส่ผงชูรส, ลดโซเดียม, ใช้หม้อทอดไร้น้ำมัน") },
                                singleLine = true,
                                shape = KruaChipShape,
                                modifier = Modifier.fillMaxWidth()
                            )

                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(dietChips) { chip ->
                                    FilterChip(
                                        selected = dietary.contains(chip),
                                        onClick = {
                                            dietary = if (dietary.contains(chip)) {
                                                dietary.replace(chip, "").trim(' ', ',')
                                            } else {
                                                listOf(dietary, chip).filter { it.isNotBlank() }.joinToString(", ")
                                            }
                                        },
                                        label = { Text(chip) }
                                    )
                                }
                            }

                            Button(
                                onClick = { onAskRecipe(prompt, people, meals, budgetText.toIntOrNull(), dietary) },
                                enabled = !ui.aiBusy,
                                shape = KruaChipShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                            ) {
                                if (ui.aiBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                    Spacer(Modifier.width(10.dp))
                                    Text("เชฟ AI กำลังปรุงสูตร...", fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("คิดสูตร & คำนวณวัตถุดิบเลย!", fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                // Mode 1: #1 URL/Video Recipe Importer + #3 Cookbook Photo Scanner
                item {
                    Card(
                        shape = KruaBentoShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = kruaBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                "📥 นำเข้าสูตรจาก YouTube / TikTok / เว็บ / ข้อความ",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                "Tip: ขณะดูคลิปใน YouTube, TikTok หรือเว็บ Wongnai/Cookpad กดปุ่ม แชร์ → เลือก KruaAI ได้เลย แอพจะแกะสูตรให้ทันที!",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = ui.sharedImportDraft,
                                onValueChange = onImportDraftChange,
                                label = { Text("วางลิงก์ URL หรือ ก๊อปข้อความสูตรมาวาง") },
                                placeholder = { Text("https://www.youtube.com/watch?v=... หรือ วางข้อความสูตรอาหาร") },
                                minLines = 3,
                                shape = KruaChipShape,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { onImportUrlOrText(ui.sharedImportDraft) },
                                enabled = !ui.aiBusy && ui.sharedImportDraft.isNotBlank(),
                                shape = KruaChipShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                if (ui.aiBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                    Spacer(Modifier.width(8.dp))
                                    Text("กำลังถอดสูตร...", fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Rounded.Download, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("แกะสูตรอาหารจากลิงก์/ข้อความ", fontWeight = FontWeight.ExtraBold)
                                }
                            }

                            HorizontalDivider()

                            Text(
                                "📸 สแกนสูตรจากรูปภาพ / หน้าหนังสือ / กระดาษจดสูตร",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold
                            )
                            OutlinedButton(
                                onClick = { cookbookPhotoPicker.launch("image/*") },
                                enabled = !ui.aiBusy,
                                shape = KruaChipShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Rounded.DocumentScanner, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("เลือกรูปหน้าหนังสือสูตร / แคปจอสูตรอาหาร", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            else -> {
                // Mode 2: Fridge / Pantry ingredients + photo
                item {
                    Card(
                        shape = KruaBentoShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = kruaBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = pantryText,
                                onValueChange = { pantryText = it },
                                label = { Text("มีวัตถุดิบอะไรเหลือในตู้เย็นบ้าง?") },
                                placeholder = { Text("เช่น ไข่ไก่ 3 ฟอง, หมูสับ 150 กรัม, กะหล่ำปลี, วุ้นเส้น") },
                                minLines = 2,
                                shape = KruaChipShape,
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (ui.pantryPhotoPath != null && File(ui.pantryPhotoPath).exists()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(160.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                ) {
                                    AsyncImage(
                                        model = File(ui.pantryPhotoPath),
                                        contentDescription = "รูปวัตถุดิบในตู้เย็น",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    FilledTonalIconButton(
                                        onClick = onClearPantryPhoto,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(8.dp)
                                    ) { Icon(Icons.Rounded.Close, contentDescription = "ลบรูป") }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { fridgePhotoPicker.launch("image/*") },
                                    shape = KruaChipShape,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("แนบรูปตู้เย็น")
                                }
                                Button(
                                    onClick = { onAnalyzePantry(pantryText) },
                                    enabled = !ui.aiBusy,
                                    shape = KruaChipShape,
                                    modifier = Modifier.weight(1.2f)
                                ) {
                                    Icon(Icons.Rounded.Psychology, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("แนะนำเมนูให้หน่อย", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                ui.pantrySuggestion?.let { suggestion ->
                    item {
                        Card(
                            shape = KruaCardShape,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "🧊 ${suggestion.detectedSummary}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                    items(suggestion.ideas) { idea ->
                        Card(
                            shape = KruaCardShape,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = kruaBorder(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    prompt = "${idea.title} (ใช้วัตถุดิบที่มี: $pantryText)"
                                    onSetSubMode(0)
                                    if (ui.geminiApiKey.isNotBlank()) {
                                        onAskRecipe(prompt, people, meals, null, "")
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(idea.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold)
                                    Text(idea.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        "⏱ ${idea.cookMinutes} นาที • ${idea.missingItems}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = KruaBasil
                                    )
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                            }
                        }
                    }
                }
            }
        }

        // Status / Error / Source Fidelity banner
        ui.aiStatusText?.let { status ->
            item {
                var showRawPreview by remember(ui.aiExtractedPreview) { mutableStateOf(false) }
                val bgColor = if (ui.aiLowContentWarning) KruaSaffronBg else MaterialTheme.colorScheme.surfaceVariant
                val fgColor = if (ui.aiLowContentWarning) Color(0xFF78350F) else MaterialTheme.colorScheme.onSurfaceVariant
                Surface(
                    shape = KruaChipShape,
                    color = bgColor,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (ui.aiLowContentWarning) FontWeight.Bold else FontWeight.Medium,
                            color = fgColor
                        )
                        if (ui.aiExtractedPreview.isNotBlank()) {
                            Text(
                                if (showRawPreview) "ซ่อนข้อมูลต้นฉบับที่ดึงได้ ▲" else "🔍 ดูข้อมูลต้นฉบับที่ดึงได้จากลิงก์ ▼",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable { showRawPreview = !showRawPreview }
                            )
                            if (showRawPreview) {
                                Text(
                                    ui.aiExtractedPreview,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = fgColor.copy(alpha = 0.9f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Generated / Imported Recipe Preview Card
        ui.aiGeneratedRecipe?.let { gen ->
            item {
                val breakdown = remember(gen.id, pricesMap) {
                    ChefMathEngine.scaleRecipe(gen, gen.baseServings, 1, pricesMap)
                }
                val macros = gen.effectiveMacros()
                Card(
                    shape = KruaBentoShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = kruaBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Box(modifier = Modifier.fillMaxWidth().height(172.dp)) {
                            DishHeroImage(recipe = gen, modifier = Modifier.fillMaxSize())
                            Surface(
                                shape = KruaPillShape,
                                color = KruaBerry,
                                modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                            ) {
                                Text(
                                    if (gen.sourceUrl.isNotBlank()) "📥 สูตรนำเข้า • ${gen.baseServings} ที่"
                                    else "✨ สูตรใหม่จาก AI เชฟ • ${gen.baseServings} ที่",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Column(modifier = Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                                Text(gen.title, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                                Text(gen.subtitle, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                "งบ ~${KruaFormat.formatThb(breakdown.totalCostThb)} (${KruaFormat.formatThb(breakdown.costPerServingThb)}/จาน) • ⏱ ${gen.totalMinutes} น. • 🔥 ${macros.calories} kcal (P ${macros.proteinG}g / C ${macros.carbsG}g / F ${macros.fatG}g)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = KruaBasil
                            )

                            Text("วัตถุดิบ (${gen.ingredients.size} อย่าง):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            gen.ingredients.forEach { ing ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("• ${ing.name}", style = MaterialTheme.typography.bodySmall)
                                    Text(KruaFormat.formatQty(ing.amount, ing.unit), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                }
                            }

                            HorizontalDivider()
                            Text("วิธีทำ (${gen.steps.size} ขั้นตอน):", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            gen.steps.forEach { s ->
                                Text("${s.order}. ${s.instruction}", style = MaterialTheme.typography.bodySmall)
                            }

                            if (gen.chefTips.isNotBlank()) {
                                Surface(
                                    shape = KruaChipShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("👨‍🍳 ${gen.chefTips}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                                }
                            }

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { onSaveGeneratedRecipe(true) },
                                    shape = KruaChipShape,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("บันทึกลงคลังสูตร", fontWeight = FontWeight.Bold)
                                }
                                FilledTonalButton(
                                    onClick = { onAddGeneratedToMarket(breakdown) },
                                    shape = KruaChipShape,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.AddShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("+ โพยตลาด")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
