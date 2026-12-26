package com.kruaai.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.kruaai.app.BuildConfig
import com.kruaai.app.data.model.KruaSnapshot
import com.kruaai.app.ui.KruaUiState
import com.kruaai.app.ui.theme.*

@Composable
fun KruaSettingsScreen(
    ui: KruaUiState,
    snapshot: KruaSnapshot,
    onSaveApiKey: (String) -> Unit,
    onTestApiKey: (String) -> Unit,
    onSetThemeMode: (String) -> Unit,
    onSetDefaultPeople: (Int) -> Unit,
    onExportBackup: (Uri) -> Unit,
    onImportBackup: (Uri) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit
) {
    val context = LocalContext.current
    var apiKeyInput by remember(ui.geminiApiKey) { mutableStateOf(ui.geminiApiKey) }
    var showKey by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) onExportBackup(uri) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onImportBackup(uri) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                "ตั้งค่า KruaAI",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold
            )
        }

        // 1. Gemini AI Studio Free API Key Card
        item {
            Card(
                shape = KruaBentoShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = kruaBorder(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = KruaTerracotta)
                        Text(
                            "เชื่อมต่อ Gemini 3.5 Flash-Lite (ฟรี!)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Text(
                        "ใช้สำหรับให้ AI คิดสูตรเมนูใหม่ ปรับสูตรตามต้องการ และวิเคราะห์รูปของในตู้เย็น (API Key เก็บไว้เฉพาะในเครื่องคุณเท่านั้น)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("Google AI Studio API Key") },
                        placeholder = { Text("AQ... หรือ AIzaSy...") },
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "แสดง/ซ่อน"
                                )
                            }
                        },
                        singleLine = true,
                        shape = KruaChipShape,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onTestApiKey(apiKeyInput) },
                            enabled = !ui.aiBusy,
                            shape = KruaChipShape,
                            modifier = Modifier.weight(1.2f)
                        ) {
                            Text(if (ui.aiBusy) "กำลังทดสอบ..." else "บันทึก & ทดสอบ AI", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                                context.startActivity(intent)
                            },
                            shape = KruaChipShape,
                            modifier = Modifier.weight(0.9f)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("ขอ Key ฟรี")
                        }
                    }
                }
            }
        }

        // 2. Household Size & Theme Card
        item {
            Card(
                shape = KruaBentoShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = kruaBorder(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        "ครัวและการแสดงผล",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("จำนวนคนกินค่าเริ่มต้น", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text("ใช้คำนวณสัดส่วนและราคาอัตโนมัติ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalIconButton(
                                onClick = { if (ui.defaultPeople > 1) onSetDefaultPeople(ui.defaultPeople - 1) },
                                modifier = Modifier.size(34.dp)
                            ) { Icon(Icons.Rounded.Remove, contentDescription = "ลด") }
                            Text("${ui.defaultPeople} คน", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold)
                            FilledTonalIconButton(
                                onClick = { if (ui.defaultPeople < 20) onSetDefaultPeople(ui.defaultPeople + 1) },
                                modifier = Modifier.size(34.dp)
                            ) { Icon(Icons.Rounded.Add, contentDescription = "เพิ่ม") }
                        }
                    }

                    HorizontalDivider()

                    Text("โหมดสีหน้าจอ", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val modes = listOf("system" to "ตามระบบ", "light" to "สว่าง", "dark" to "มืด AMOLED")
                        modes.forEachIndexed { idx, (key, label) ->
                            SegmentedButton(
                                selected = ui.themeMode == key,
                                onClick = { onSetThemeMode(key) },
                                shape = SegmentedButtonDefaults.itemShape(idx, modes.size)
                            ) { Text(label) }
                        }
                    }
                }
            }
        }

        // 3. Token-Free Direct GitHub OTA Updater Card
        item {
            Card(
                shape = KruaBentoShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = kruaBorder(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "อัปเดตแอพโดยตรง (GitHub OTA)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                "เวอร์ชันปัจจุบัน: v${BuildConfig.VERSION_NAME} • ไม่ต้องใส่ Token",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = KruaBasil)
                    }

                    ui.updateStatusMessage?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }

                    ui.downloadProgress?.let { prog ->
                        LinearProgressIndicator(
                            progress = { prog },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCheckUpdates,
                            enabled = !ui.updateChecking && ui.downloadProgress == null,
                            shape = KruaChipShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (ui.updateChecking) "กำลังเช็ก..." else "ตรวจสอบอัปเดต")
                        }
                        if (ui.availableRelease != null) {
                            Button(
                                onClick = onDownloadUpdate,
                                enabled = ui.downloadProgress == null,
                                shape = KruaChipShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("ติดตั้ง v${ui.availableRelease.versionName}", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // 3.5 JSON Backup & Restore Card (#6 Pro Feature)
        item {
            Card(
                shape = KruaBentoShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = kruaBorder(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, tint = KruaSaffron)
                        Text("สำรอง & กู้คืนข้อมูล (JSON Backup)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                    }
                    Text(
                        "ส่งออกสูตรทั้งหมด บันทึกทำจริง ตารางอาหาร และรายการตู้เย็นเป็นไฟล์ JSON เพื่อเก็บสำรองหรือย้ายเครื่องได้ง่ายๆ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { exportLauncher.launch("KruaAI-Backup.json") },
                            shape = KruaChipShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("ส่งออกสำรอง", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            shape = KruaChipShape,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("กู้คืนไฟล์")
                        }
                    }
                }
            }
        }

        // 4. Local Database Summary Card
        item {
            Card(
                shape = KruaCardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("ข้อมูลในเครื่อง (Offline SQLite v2)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "• สูตรอาหารทั้งหมด: ${snapshot.recipes.size} เมนู\n• บันทึกการทำจริง & โน้ตปรับแก้: ${snapshot.cookLogs.size} ครั้ง\n• ตารางอาหารสัปดาห์นี้: ${snapshot.mealPlans.size} มื้อ\n• ของสดในตู้เย็น: ${snapshot.fridgeItems.size} รายการ\n• ฐานราคาตลาดไทย: ${snapshot.prices.size} รายการ\n• Repository: github.com/${BuildConfig.GITHUB_REPO}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
