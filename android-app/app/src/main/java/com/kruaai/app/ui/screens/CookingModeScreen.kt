package com.kruaai.app.ui.screens

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kruaai.app.data.model.CookLog
import com.kruaai.app.data.model.Recipe
import com.kruaai.app.data.model.ScaledRecipeBreakdown
import com.kruaai.app.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Hands-Free Cooking Mode:
 * - Keeps screen awake (FLAG_KEEP_SCREEN_ON)
 * - Huge readable Thai instructions
 * - Surfaces latest refinement note reminder so you never repeat a mistake
 * - Inline countdown timer per step with vibration alert
 * - Thai Android TextToSpeech read-aloud
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CookingModeScreen(
    recipe: Recipe,
    breakdown: ScaledRecipeBreakdown,
    latestAdjustment: CookLog?,
    onExit: () -> Unit,
    onFinishAndLog: (servings: Int, rating: Int, cost: Double?, photoUri: Uri?, taste: String, adjust: String, setCover: Boolean) -> Unit
) {
    val context = LocalContext.current
    var stepIndex by remember { mutableIntStateOf(0) }
    var showIngredientsSheet by remember { mutableStateOf(false) }
    var showFinishDialog by remember { mutableStateOf(false) }

    val steps = recipe.steps
    val currentStep = steps.getOrNull(stepIndex)

    // Countdown timer state for current step
    var remainingSec by remember(stepIndex) { mutableIntStateOf(currentStep?.timerSeconds ?: 0) }
    var timerRunning by remember(stepIndex) { mutableStateOf(false) }

    // Keep screen ON while cooking
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Thai TextToSpeech
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var ttsReady by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
            }
        }
        tts = engine
        onDispose {
            engine.stop()
            engine.shutdown()
        }
    }

    fun speakStep(text: String) {
        val engine = tts ?: return
        if (!ttsReady) return
        engine.language = Locale("th", "TH")
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "krua_step")
    }

    LaunchedEffect(timerRunning, remainingSec) {
        if (timerRunning && remainingSec > 0) {
            delay(1000L)
            remainingSec -= 1
            if (remainingSec == 0) {
                timerRunning = false
                vibrateAlert(context)
                speakStep("หมดเวลาแล้วครับ เตรียมขั้นตอนถัดไปได้เลย")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            recipe.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                        Text(
                            "โหมดทำอาหาร (หน้าจอติดตลอด) • ${breakdown.totalServings.toInt()} ที่",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onExit) {
                        Icon(Icons.Rounded.Close, contentDescription = "ออก")
                    }
                },
                actions = {
                    TextButton(onClick = { showIngredientsSheet = true }) {
                        Text("ดูส่วนผสม")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Progress bar
                LinearProgressIndicator(
                    progress = { if (steps.isEmpty()) 1f else (stepIndex + 1).toFloat() / steps.size.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )

                // Reminder banner for latest adjustment notes
                if (latestAdjustment != null && latestAdjustment.adjustmentNotes.isNotBlank()) {
                    Surface(
                        shape = KruaChipShape,
                        color = KruaSaffronBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "📌 เตือนความจำรอบนี้: ${latestAdjustment.adjustmentNotes}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF78350F),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                // Current Step Card
                if (currentStep != null) {
                    Card(
                        shape = KruaBentoShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = kruaBorder(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(shape = KruaPillShape, color = MaterialTheme.colorScheme.primary) {
                                    Text(
                                        "ขั้นตอนที่ ${stepIndex + 1} / ${steps.size}",
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                    )
                                }
                                FilledTonalIconButton(
                                    onClick = { speakStep("ขั้นตอนที่ ${stepIndex + 1}. ${currentStep.instruction}") }
                                ) {
                                    Icon(Icons.Rounded.VolumeUp, contentDescription = "อ่านออกเสียง")
                                }
                            }

                            Text(
                                currentStep.instruction,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 34.sp
                            )

                            if (currentStep.tip.isNotBlank()) {
                                Surface(
                                    shape = KruaChipShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "💡 ทริคเชฟ: ${currentStep.tip}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }

                            // Inline Countdown Timer if this step has timerSeconds
                            if (currentStep.timerSeconds > 0) {
                                val min = remainingSec / 60
                                val sec = remainingSec % 60
                                Surface(
                                    shape = KruaCardShape,
                                    color = if (remainingSec == 0) KruaBasilBg else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text(
                                                if (remainingSec == 0) "หมดเวลาแล้ว!" else "ตัวจับเวลาขั้นตอนนี้",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                            Text(
                                                "%02d:%02d".format(min, sec),
                                                style = MaterialTheme.typography.displaySmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (remainingSec == 0) KruaBasil else MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            FilledIconButton(
                                                onClick = {
                                                    if (remainingSec == 0) remainingSec = currentStep.timerSeconds
                                                    timerRunning = !timerRunning
                                                },
                                                shape = CircleShape,
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(
                                                    if (timerRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                    contentDescription = "เริ่ม/หยุด"
                                                )
                                            }
                                            FilledTonalIconButton(
                                                onClick = {
                                                    timerRunning = false
                                                    remainingSec = currentStep.timerSeconds
                                                },
                                                shape = CircleShape,
                                                modifier = Modifier.size(48.dp)
                                            ) {
                                                Icon(Icons.Rounded.Refresh, contentDescription = "รีเซ็ต")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Navigation Buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { if (stepIndex > 0) stepIndex-- },
                    enabled = stepIndex > 0,
                    shape = KruaCardShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                ) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("ก่อนหน้า", fontWeight = FontWeight.Bold)
                }

                if (stepIndex < steps.lastIndex) {
                    Button(
                        onClick = { stepIndex++ },
                        shape = KruaCardShape,
                        modifier = Modifier
                            .weight(1.4f)
                            .height(56.dp)
                    ) {
                        Text("ขั้นตอนถัดไป", fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Rounded.ArrowForward, contentDescription = null)
                    }
                } else {
                    Button(
                        onClick = { showFinishDialog = true },
                        shape = KruaCardShape,
                        colors = ButtonDefaults.buttonColors(containerColor = KruaBasil),
                        modifier = Modifier
                            .weight(1.4f)
                            .height(56.dp)
                    ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("ทำเสร็จ! บันทึกผล", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }

    if (showIngredientsSheet) {
        ModalBottomSheet(onDismissRequest = { showIngredientsSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "🧺 ส่วนผสมที่ปรับแล้ว (${breakdown.totalServings.toInt()} ที่)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold
                )
                breakdown.ingredients.forEach { si ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(si.original.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            si.formattedAmount,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }

    if (showFinishDialog) {
        CookLogEditorDialog(
            recipeTitle = recipe.title,
            defaultServings = breakdown.totalServings.toInt().coerceAtLeast(1),
            estimatedCost = breakdown.totalCostThb,
            onDismiss = { showFinishDialog = false },
            onSave = { servings, rating, cost, uri, taste, adjust, setCover ->
                showFinishDialog = false
                onFinishAndLog(servings, rating, cost, uri, taste, adjust, setCover)
            }
        )
    }
}

private fun vibrateAlert(context: Context) {
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator.vibrate(VibrationEffect.createOneShot(600, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(VibrationEffect.createOneShot(600, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }
}
