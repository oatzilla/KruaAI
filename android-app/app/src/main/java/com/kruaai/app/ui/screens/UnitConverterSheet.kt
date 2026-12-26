package com.kruaai.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kruaai.app.engine.ChefMathEngine
import com.kruaai.app.ui.theme.*

/**
 * #5 Pro Feature: Instant Thai <-> International Kitchen Unit Converter Sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnitConverterBottomSheet(onDismiss: () -> Unit) {
    var mode by remember { mutableIntStateOf(0) } // 0=ตวง/น้ำหนัก, 1=อุณหภูมิเตาอบ
    var inputText by remember { mutableStateOf("1") }
    val kitchenUnits = listOf("ช้อนโต๊ะ", "ช้อนชา", "ถ้วยตวง", "มล.", "กรัม", "ขีด", "กก.", "oz", "lb")
    var fromUnit by remember { mutableStateOf("ช้อนโต๊ะ") }
    var toUnit by remember { mutableStateOf("กรัม") }

    val value = inputText.toDoubleOrNull() ?: 0.0
    val converted = remember(value, fromUnit, toUnit, mode) {
        if (mode == 1) {
            ChefMathEngine.convertKitchenUnit(value, if (fromUnit == "°F") "°F" else "°C", if (fromUnit == "°F") "°C" else "°F")
        } else {
            ChefMathEngine.convertKitchenUnit(value, fromUnit, toUnit)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "⚖️ แปลงหน่วยครัวไทย ↔ สากล",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = mode == 0,
                    onClick = { mode = 0; fromUnit = "ช้อนโต๊ะ"; toUnit = "กรัม" },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("🥄 ตวง & น้ำหนัก") }
                SegmentedButton(
                    selected = mode == 1,
                    onClick = { mode = 1; inputText = "180"; fromUnit = "°C"; toUnit = "°F" },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("🔥 อุณหภูมิเตา/หม้อทอด") }
            }

            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                label = { Text("ใส่ค่าที่ต้องการแปลง") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = KruaChipShape,
                modifier = Modifier.fillMaxWidth()
            )

            if (mode == 0) {
                Text("จากหน่วย:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(kitchenUnits) { u ->
                        FilterChip(selected = fromUnit == u, onClick = { fromUnit = u }, label = { Text(u) })
                    }
                }
                Text("เป็นหน่วย:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(kitchenUnits) { u ->
                        FilterChip(selected = toUnit == u, onClick = { toUnit = u }, label = { Text(u) })
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = fromUnit == "°C",
                        onClick = { fromUnit = "°C"; toUnit = "°F" },
                        label = { Text("°C → °F") }
                    )
                    FilterChip(
                        selected = fromUnit == "°F",
                        onClick = { fromUnit = "°F"; toUnit = "°C" },
                        label = { Text("°F → °C") }
                    )
                }
            }

            Surface(
                shape = KruaCardShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "${inputText.ifBlank { "0" }} $fromUnit =",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        "${"%.2f".format(converted).trimEnd('0').trimEnd('.')} $toUnit",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Text(
                "📌 จำง่ายในครัว: 1 ช้อนชา = 5 มล. • 1 ช้อนโต๊ะ = 3 ช้อนชา (15 มล.) • 1 ถ้วยตวง = 16 ช้อนโต๊ะ (240 มล.) • 1 ขีด = 100 กรัม",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
