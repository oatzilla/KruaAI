package com.kruaai.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.kruaai.app.data.model.CookLog
import com.kruaai.app.data.model.Recipe
import com.kruaai.app.data.model.ScaledRecipeBreakdown
import com.kruaai.app.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.UUID

private data class ActiveKitchenTimer(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val totalSeconds: Int,
    val remainingSeconds: Int,
    val running: Boolean = true
)

/**
 * Hands-Free Pro Cooking Mode:
 * - Keeps screen awake (FLAG_KEEP_SCREEN_ON)
 * - Huge readable Thai instructions + Latest Refinement Note callout
 * - Thai Voice Commands ("ถัดไป", "ย้อนกลับ", "อ่านซ้ำ", "จับเวลา") via SpeechRecognizer
 * - Simultaneous Multi-Timer Manager (runs multiple pots/pans across steps!)
 * - Instant Kitchen Unit Converter Sheet + Thai TextToSpeech read-aloud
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
    var showConverterSheet by remember { mutableStateOf(false) }
    var showAddTimerDialog by remember { mutableStateOf(false) }
    var showFinishDialog by remember { mutableStateOf(false) }

    val steps = recipe.steps
    val currentStep = steps.getOrNull(stepIndex)

    // Simultaneous Multi-Timer state (persists across step navigation!)
    val activeTimers = remember { mutableStateListOf<ActiveKitchenTimer>() }

    // Voice control state
    var voiceListening by remember { mutableStateOf(false) }
    var voiceStatusHint by remember { mutableStateOf<String?>(null) }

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
            if (status == TextToSpeech.SUCCESS) ttsReady = true
        }
        tts = engine
        onDispose {
            engine.stop()
            engine.shutdown()
        }
    }

    fun speakThai(text: String) {
        val engine = tts ?: return
        if (!ttsReady) return
        engine.language = Locale.forLanguageTag("th-TH")
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "krua_step")
    }

    // Global 1-second ticker for ALL running timers simultaneously
    LaunchedEffect(activeTimers.size) {
        while (true) {
            delay(1000L)
            for (i in activeTimers.indices) {
                val t = activeTimers[i]
                if (t.running && t.remainingSeconds > 0) {
                    val nextRem = t.remainingSeconds - 1
                    activeTimers[i] = t.copy(remainingSeconds = nextRem, running = nextRem > 0)
                    if (nextRem == 0) {
                        vibrateAlert(context)
                        speakThai("หมดเวลา ${t.label} แล้วครับ!")
                    }
                }
            }
        }
    }

    fun startOrAddStepTimer() {
        val st = currentStep ?: return
        if (st.timerSeconds <= 0) return
        val label = "ขั้นที่ ${stepIndex + 1}"
        val existingIdx = activeTimers.indexOfFirst { it.label == label }
        if (existingIdx >= 0) {
            val prev = activeTimers[existingIdx]
            activeTimers[existingIdx] = prev.copy(
                remainingSeconds = if (prev.remainingSeconds == 0) prev.totalSeconds else prev.remainingSeconds,
                running = true
            )
        } else {
            activeTimers.add(ActiveKitchenTimer(label = label, totalSeconds = st.timerSeconds, remainingSeconds = st.timerSeconds, running = true))
        }
    }

    // SpeechRecognizer for Hands-Free Thai Voice Commands
    val recognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null
    }
    DisposableEffect(recognizer) {
        onDispose { recognizer?.destroy() }
    }

    fun launchVoiceListen() {
        val sr = recognizer ?: run {
            voiceStatusHint = "เครื่องนี้ยังไม่รองรับระบบสั่งงานด้วยเสียง"
            return
        }
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                voiceListening = true
                voiceStatusHint = "🎙️ กำลังฟัง... พูด 'ถัดไป' / 'ย้อนกลับ' / 'อ่านซ้ำ' / 'จับเวลา'"
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { voiceListening = false }
            override fun onError(error: Int) {
                voiceListening = false
                voiceStatusHint = "ไม่ได้ยินคำสั่ง กดปุ่มไมค์เพื่อพูดอีกครั้ง"
            }
            override fun onResults(results: Bundle?) {
                voiceListening = false
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().lowercase()
                voiceStatusHint = "ได้ยิน: \"$spoken\""
                when {
                    spoken.contains("ถัดไป") || spoken.contains("ต่อไป") || spoken.contains("next") -> {
                        if (stepIndex < steps.lastIndex) {
                            stepIndex++
                            steps.getOrNull(stepIndex)?.let { speakThai("ขั้นตอนที่ ${stepIndex + 1}. ${it.instruction}") }
                        } else {
                            speakThai("ถึงขั้นตอนสุดท้ายแล้วครับ")
                        }
                    }
                    spoken.contains("ย้อน") || spoken.contains("ก่อนหน้า") || spoken.contains("back") -> {
                        if (stepIndex > 0) {
                            stepIndex--
                            steps.getOrNull(stepIndex)?.let { speakThai("ขั้นตอนที่ ${stepIndex + 1}. ${it.instruction}") }
                        }
                    }
                    spoken.contains("อ่าน") || spoken.contains("repeat") -> {
                        steps.getOrNull(stepIndex)?.let { speakThai("ขั้นตอนที่ ${stepIndex + 1}. ${it.instruction}") }
                    }
                    spoken.contains("จับเวลา") || spoken.contains("เริ่ม") || spoken.contains("timer") -> {
                        startOrAddStepTimer()
                        speakThai("เริ่มจับเวลาแล้วครับ")
                    }
                    spoken.contains("หยุด") || spoken.contains("stop") -> {
                        for (i in activeTimers.indices) activeTimers[i] = activeTimers[i].copy(running = false)
                        speakThai("หยุดตัวจับเวลาชั่วคราวแล้วครับ")
                    }
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "th-TH")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        sr.startListening(intent)
    }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchVoiceListen() else voiceStatusHint = "กรุณาอนุญาตไมโครโฟนเพื่อใช้คำสั่งเสียง"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(recipe.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        Text(
                            "โหมดทำอาหาร (จอติดตลอด) • ${breakdown.totalServings.toInt()} ที่",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onExit) { Icon(Icons.Rounded.Close, contentDescription = "ออก") }
                },
                actions = {
                    IconButton(onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            launchVoiceListen()
                        } else {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }) {
                        Icon(
                            Icons.Rounded.Mic,
                            contentDescription = "สั่งงานด้วยเสียง",
                            tint = if (voiceListening) KruaChili else MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = { showConverterSheet = true }) {
                        Icon(Icons.Rounded.Scale, contentDescription = "แปลงหน่วย")
                    }
                    TextButton(onClick = { showIngredientsSheet = true }) { Text("ส่วนผสม") }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                LinearProgressIndicator(
                    progress = { if (steps.isEmpty()) 1f else (stepIndex + 1).toFloat() / steps.size.toFloat() },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )

                // Voice feedback pill
                voiceStatusHint?.let { hint ->
                    Surface(
                        shape = KruaPillShape,
                        color = if (voiceListening) KruaChiliBg else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            hint,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (voiceListening) KruaChili else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }

                // Multi-Timer Strip (Runs simultaneously across ALL pots/pans!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "⏱ ตัวจับเวลาพร้อมกัน (${activeTimers.size})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold
                    )
                    TextButton(onClick = { showAddTimerDialog = true }) {
                        Text("+ เพิ่มหม้อจับเวลา")
                    }
                }

                if (activeTimers.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(activeTimers, key = { it.id }) { t ->
                            val mm = t.remainingSeconds / 60
                            val ss = t.remainingSeconds % 60
                            val finished = t.remainingSeconds == 0
                            Surface(
                                shape = KruaCardShape,
                                color = if (finished) KruaBasilBg else MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column {
                                        Text(t.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            if (finished) "เสร็จแล้ว!" else "%02d:%02d".format(mm, ss),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (finished) KruaBasil else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val idx = activeTimers.indexOfFirst { it.id == t.id }
                                            if (idx >= 0) {
                                                val cur = activeTimers[idx]
                                                activeTimers[idx] = cur.copy(
                                                    remainingSeconds = if (cur.remainingSeconds == 0) cur.totalSeconds else cur.remainingSeconds,
                                                    running = !cur.running
                                                )
                                            }
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(if (t.running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "เล่น/หยุด")
                                    }
                                    IconButton(
                                        onClick = { activeTimers.removeAll { it.id == t.id } },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "ลบ", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // Latest Adjustment Note reminder
                if (latestAdjustment != null && latestAdjustment.adjustmentNotes.isNotBlank()) {
                    Surface(shape = KruaChipShape, color = KruaSaffronBg, modifier = Modifier.fillMaxWidth()) {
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
                                    onClick = { speakThai("ขั้นตอนที่ ${stepIndex + 1}. ${currentStep.instruction}") }
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "อ่านออกเสียง")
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

                            if (currentStep.timerSeconds > 0) {
                                val min = currentStep.timerSeconds / 60
                                val sec = currentStep.timerSeconds % 60
                                val lbl = if (min > 0 && sec > 0) "$min นาที $sec วินาที" else if (min > 0) "$min นาที" else "$sec วินาที"
                                Button(
                                    onClick = { startOrAddStepTimer() },
                                    shape = KruaCardShape,
                                    modifier = Modifier.fillMaxWidth().height(50.dp)
                                ) {
                                    Icon(Icons.Rounded.Timer, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("เริ่มจับเวลาขั้นตอนนี้ ($lbl)", fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Navigation Buttons
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { if (stepIndex > 0) stepIndex-- },
                    enabled = stepIndex > 0,
                    shape = KruaCardShape,
                    modifier = Modifier.weight(1f).height(56.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("ก่อนหน้า", fontWeight = FontWeight.Bold)
                }

                if (stepIndex < steps.lastIndex) {
                    Button(
                        onClick = { stepIndex++ },
                        shape = KruaCardShape,
                        modifier = Modifier.weight(1.4f).height(56.dp)
                    ) {
                        Text("ขั้นตอนถัดไป", fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
                    }
                } else {
                    Button(
                        onClick = { showFinishDialog = true },
                        shape = KruaCardShape,
                        colors = ButtonDefaults.buttonColors(containerColor = KruaBasil),
                        modifier = Modifier.weight(1.4f).height(56.dp)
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
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("🧺 ส่วนผสมที่ปรับแล้ว (${breakdown.totalServings.toInt()} ที่)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                breakdown.ingredients.forEach { si ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(si.original.name, style = MaterialTheme.typography.bodyMedium)
                        Text(si.formattedAmount, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }

    if (showConverterSheet) {
        UnitConverterBottomSheet(onDismiss = { showConverterSheet = false })
    }

    if (showAddTimerDialog) {
        var label by remember { mutableStateOf("หม้อที่ ${activeTimers.size + 1}") }
        var mins by remember { mutableStateOf("5") }
        AlertDialog(
            onDismissRequest = { showAddTimerDialog = false },
            title = { Text("⏱ เพิ่มตัวจับเวลาพร้อมกัน") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("ชื่อหม้อ / งาน") }, placeholder = { Text("เช่น ต้มเส้น, เคี่ยวซอส, หม้อทอด") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = mins, onValueChange = { mins = it }, label = { Text("เวลา (นาที)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    val sec = ((mins.toDoubleOrNull() ?: 5.0) * 60).toInt().coerceAtLeast(10)
                    activeTimers.add(ActiveKitchenTimer(label = label.ifBlank { "จับเวลา" }, totalSeconds = sec, remainingSeconds = sec, running = true))
                    showAddTimerDialog = false
                }) { Text("เริ่มจับเวลา") }
            },
            dismissButton = { TextButton(onClick = { showAddTimerDialog = false }) { Text("ยกเลิก") } }
        )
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
