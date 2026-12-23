package com.flashtimer.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TimerRepository.loadConfig(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                FlashTimerApp(
                    onKeepScreenOn = { keep ->
                        if (keep) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    },
                    onBrightnessBoost = { boost ->
                        val lp = window.attributes
                        lp.screenBrightness = if (boost) 1.0f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                        window.attributes = lp
                    }
                )
            }
        }
    }
}

@Composable
fun FlashTimerApp(
    onKeepScreenOn: (Boolean) -> Unit,
    onBrightnessBoost: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val state by TimerRepository.state.collectAsState()
    var showSettings by remember { mutableStateOf(false) }

    // Flash overlay state
    var isFlashing by remember { mutableStateOf(false) }
    var flashColor by remember { mutableStateOf(Color.Red) }

    // Request notification permission on Android 13+
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    DisposableEffect(state.isRunning) {
        onKeepScreenOn(state.isRunning)
        onDispose { onKeepScreenOn(false) }
    }

    LaunchedEffect(state.flashEventId) {
        if (state.flashEventId > 0L) {
            flashColor = Color(state.flashColor)
            isFlashing = true
            if (state.flashBoostBrightness) onBrightnessBoost(true)
            delay(state.flashDurationMs)
            isFlashing = false
            onBrightnessBoost(false)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (showSettings) {
            SettingsScreen(
                config = state.config,
                onSave = { newCfg ->
                    TimerRepository.updateConfig(context, newCfg)
                    showSettings = false
                },
                onCancel = { showSettings = false },
                onTestAlert = { newCfg ->
                    TimerRepository.updateConfig(context, newCfg)
                    TimerService.sendAction(context, TimerService.ACTION_TEST_ALERT)
                }
            )
        } else {
            PracticeScreen(
                state = state,
                onOpenSettings = { showSettings = true },
                onToggleDisplay = {
                    val next = if (state.config.displayMode == DisplayMode.COUNTDOWN)
                        DisplayMode.STOPWATCH else DisplayMode.COUNTDOWN
                    TimerRepository.updateConfig(context, state.config.copy(displayMode = next))
                },
                onApplyPreset = { preset ->
                    TimerRepository.updateConfig(context, preset)
                }
            )
        }

        // Fullscreen Flash Overlay
        AnimatedVisibility(
            visible = isFlashing,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(flashColor)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PracticeScreen(
    state: TimerUiState,
    onOpenSettings: () -> Unit,
    onToggleDisplay: () -> Unit,
    onApplyPreset: (TimerConfig) -> Unit
) {
    val context = LocalContext.current
    val cfg = state.config

    val isPureStopwatch = cfg.activeDurationMs <= 0L

    val mainTimeText = if (cfg.displayMode == DisplayMode.STOPWATCH || isPureStopwatch) {
        TimerService.formatMs(state.totalElapsedMs)
    } else {
        val rem = (state.phaseDurationMs - state.phaseElapsedMs).coerceAtLeast(0L)
        TimerService.formatMs(rem)
    }

    val phaseBadgeText = when (state.phase) {
        Phase.IDLE -> if (isPureStopwatch) "PURE STOPWATCH" else "READY"
        Phase.ACTIVE -> if (isPureStopwatch) "STOPWATCH" else "ACTIVE • CYCLE ${state.currentCycle}"
        Phase.REST -> "REST • CYCLE ${state.currentCycle}"
        Phase.COMPLETED -> "SESSION COMPLETE!"
    }

    val badgeColor = when (state.phase) {
        Phase.ACTIVE -> Color(0xFFEF5350)
        Phase.REST -> Color(0xFF66BB6A)
        Phase.COMPLETED -> Color(0xFF42A5F5)
        Phase.IDLE -> Color(0xFF9E9E9E)
    }

    val progress = if (isPureStopwatch || state.phaseDurationMs <= 0L) {
        0f
    } else {
        (state.phaseElapsedMs.toFloat() / state.phaseDurationMs.toFloat()).coerceIn(0f, 1f)
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "FlashTimer",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = cfg.displayMode == DisplayMode.STOPWATCH,
                        onClick = onToggleDisplay,
                        label = {
                            Text(
                                if (cfg.displayMode == DisplayMode.STOPWATCH) "↑ Count Up" else "↓ Count Down",
                                fontSize = 12.sp
                            )
                        }
                    )
                    Spacer(Modifier.width(6.dp))
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            }

            // Quick Presets (when idle)
            if (state.phase == Phase.IDLE || state.phase == Phase.COMPLETED) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PresetChip("Exam 36s / 25m") {
                        onApplyPreset(
                            cfg.copy(
                                activeMinutes = 0, activeSeconds = 36,
                                restMinutes = 0, restSeconds = 0,
                                limitMode = LimitMode.TOTAL_TIME, targetTotalMinutes = 25,
                                displayMode = DisplayMode.COUNTDOWN
                            )
                        )
                    }
                    PresetChip("Mock 2m ∞") {
                        onApplyPreset(
                            cfg.copy(
                                activeMinutes = 2, activeSeconds = 0,
                                restMinutes = 0, restSeconds = 0,
                                limitMode = LimitMode.INFINITE,
                                displayMode = DisplayMode.STOPWATCH
                            )
                        )
                    }
                    PresetChip("Gym 5m + 2m") {
                        onApplyPreset(
                            cfg.copy(
                                activeMinutes = 5, activeSeconds = 0,
                                restMinutes = 2, restSeconds = 0,
                                limitMode = LimitMode.COUNT, targetCount = 5,
                                displayMode = DisplayMode.COUNTDOWN
                            )
                        )
                    }
                    PresetChip("Stopwatch") {
                        onApplyPreset(
                            cfg.copy(
                                activeMinutes = 0, activeSeconds = 0,
                                restMinutes = 0, restSeconds = 0,
                                limitMode = LimitMode.INFINITE,
                                displayMode = DisplayMode.STOPWATCH
                            )
                        )
                    }
                }
            }

            // Center Clock Area
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    color = badgeColor.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(50),
                    border = androidx.compose.foundation.BorderStroke(1.dp, badgeColor)
                ) {
                    Text(
                        text = phaseBadgeText,
                        color = badgeColor,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Spacer(Modifier.height(16.dp))

                Text(
                    text = mainTimeText,
                    fontSize = 72.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = (-2).sp
                )

                if (!isPureStopwatch) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth(0.85f)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = badgeColor
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Sub-info line
                val nextBangMs = (state.phaseDurationMs - state.phaseElapsedMs).coerceAtLeast(0L)
                val limitText = when (cfg.limitMode) {
                    LimitMode.COUNT -> "Target: ${cfg.targetCount} cycles"
                    LimitMode.TOTAL_TIME -> "Total Limit: ${cfg.targetTotalMinutes}m (Elapsed ${TimerService.formatMs(state.totalElapsedMs)})"
                    LimitMode.INFINITE -> "Elapsed: ${TimerService.formatMs(state.totalElapsedMs)} • ∞"
                }

                if (!isPureStopwatch && cfg.displayMode == DisplayMode.STOPWATCH) {
                    Text(
                        text = "Next Bang in ${TimerService.formatMs(nextBangMs)} • Cycle #${state.currentCycle}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                }

                Text(
                    text = limitText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(6.dp))

                Text(
                    text = "Active ${cfg.activeMinutes}m ${cfg.activeSeconds}s  •  Rest ${cfg.restMinutes}m ${cfg.restSeconds}s",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Bottom Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { TimerService.sendAction(context, TimerService.ACTION_RESET) },
                    modifier = Modifier.height(56.dp),
                    enabled = state.phase != Phase.IDLE
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reset")
                    Spacer(Modifier.width(6.dp))
                    Text("Reset")
                }

                Button(
                    onClick = {
                        val action = if (state.isRunning) TimerService.ACTION_PAUSE
                        else TimerService.ACTION_START_OR_RESUME
                        TimerService.sendAction(context, action)
                    },
                    modifier = Modifier
                        .height(64.dp)
                        .width(140.dp),
                    shape = RoundedCornerShape(32.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.isRunning) Color(0xFFFFA726) else MaterialTheme.colorScheme.primary
                    )
                ) {
                    if (!state.isRunning) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = if (state.isRunning) "Pause" else if (state.phase == Phase.IDLE || state.phase == Phase.COMPLETED) "Start" else "Resume",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = { TimerService.sendAction(context, TimerService.ACTION_SKIP) },
                    modifier = Modifier.height(56.dp),
                    enabled = (state.phase == Phase.ACTIVE || state.phase == Phase.REST) && !isPureStopwatch
                ) {
                    Text("Skip ⏭")
                }
            }
        }
    }
}

@Composable
fun PresetChip(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
fun SettingsScreen(
    config: TimerConfig,
    onSave: (TimerConfig) -> Unit,
    onCancel: () -> Unit,
    onTestAlert: (TimerConfig) -> Unit
) {
    val context = LocalContext.current

    var activeMin by remember { mutableStateOf(config.activeMinutes.toString()) }
    var activeSec by remember { mutableStateOf(config.activeSeconds.toString()) }
    var restMin by remember { mutableStateOf(config.restMinutes.toString()) }
    var restSec by remember { mutableStateOf(config.restSeconds.toString()) }
    var limitMode by remember { mutableStateOf(config.limitMode) }
    var targetCount by remember { mutableStateOf(config.targetCount.toString()) }
    var targetTotalMin by remember { mutableStateOf(config.targetTotalMinutes.toString()) }
    var soundOption by remember { mutableStateOf(config.soundOption) }
    var musicUri by remember { mutableStateOf(config.musicUri) }
    var musicClipSec by remember { mutableStateOf(config.musicClipSeconds.toFloat()) }
    var vibrate by remember { mutableStateOf(config.vibrateEnabled) }
    var flash by remember { mutableStateOf(config.flashEnabled) }
    var boost by remember { mutableStateOf(config.boostBrightness) }
    var activeColor by remember { mutableStateOf(config.activeFlashColor) }
    var restColor by remember { mutableStateOf(config.restFlashColor) }
    var flashDuration by remember { mutableStateOf(config.flashDurationMs.toFloat()) }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            musicUri = uri.toString()
            soundOption = SoundOption.MUSIC
        }
    }

    fun buildConfig(): TimerConfig {
        return config.copy(
            activeMinutes = activeMin.toIntOrNull()?.coerceIn(0, 999) ?: 0,
            activeSeconds = activeSec.toIntOrNull()?.coerceIn(0, 59) ?: 0,
            restMinutes = restMin.toIntOrNull()?.coerceIn(0, 999) ?: 0,
            restSeconds = restSec.toIntOrNull()?.coerceIn(0, 59) ?: 0,
            limitMode = limitMode,
            targetCount = targetCount.toIntOrNull()?.coerceIn(1, 9999) ?: 10,
            targetTotalMinutes = targetTotalMin.toIntOrNull()?.coerceIn(1, 9999) ?: 25,
            soundOption = soundOption,
            musicUri = musicUri,
            musicClipSeconds = musicClipSec.toInt().coerceIn(1, 15),
            vibrateEnabled = vibrate,
            flashEnabled = flash,
            boostBrightness = boost,
            activeFlashColor = activeColor,
            restFlashColor = restColor,
            flashDurationMs = flashDuration.toLong()
        )
    }

    val colorChoices = listOf(
        0xFFFF1744L, // Red
        0xFFFFAB00L, // Amber
        0xFF00E676L, // Green
        0xFF00E5FFL, // Cyan
        0xFF2979FFL, // Blue
        0xFFD500F9L, // Purple
        0xFFFFFFFFL  // White
    )

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                Text("Timer Setup", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Button(onClick = { onSave(buildConfig()) }) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save")
                }
            }

            // Active & Rest Intervals
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1. Interval Durations (0m 0s = Pure Stopwatch)", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField("Active Min", activeMin, { activeMin = it }, Modifier.weight(1f))
                        NumberField("Active Sec", activeSec, { activeSec = it }, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberField("Rest Min", restMin, { restMin = it }, Modifier.weight(1f))
                        NumberField("Rest Sec", restSec, { restSec = it }, Modifier.weight(1f))
                    }
                }
            }

            // Session Limit
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("2. Session Stop Limit", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = limitMode == LimitMode.COUNT,
                            onClick = { limitMode = LimitMode.COUNT },
                            label = { Text("Cycles") }
                        )
                        FilterChip(
                            selected = limitMode == LimitMode.TOTAL_TIME,
                            onClick = { limitMode = LimitMode.TOTAL_TIME },
                            label = { Text("Total Mins") }
                        )
                        FilterChip(
                            selected = limitMode == LimitMode.INFINITE,
                            onClick = { limitMode = LimitMode.INFINITE },
                            label = { Text("Infinite ∞") }
                        )
                    }

                    if (limitMode == LimitMode.COUNT) {
                        NumberField("Total Cycles / Sets", targetCount, { targetCount = it }, Modifier.fillMaxWidth())
                    } else if (limitMode == LimitMode.TOTAL_TIME) {
                        NumberField("Total Practice Minutes (e.g. 25)", targetTotalMin, { targetTotalMin = it }, Modifier.fillMaxWidth())
                    }
                }
            }

            // Sound & Vibration
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("3. Sound & Vibration", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SoundOption.entries.forEach { opt ->
                            FilterChip(
                                selected = soundOption == opt,
                                onClick = { soundOption = opt },
                                label = { Text(opt.name.lowercase().replaceFirstChar { it.uppercase() }, fontSize = 12.sp) }
                            )
                        }
                    }

                    if (soundOption == SoundOption.MUSIC) {
                        OutlinedButton(
                            onClick = { audioPicker.launch(arrayOf("audio/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (musicUri == null) "Pick Music / Sound File" else "Change Music File (Selected ✓)")
                        }
                        Text("Music Clip Length: ${musicClipSec.toInt()} sec", fontSize = 13.sp)
                        Slider(
                            value = musicClipSec,
                            onValueChange = { musicClipSec = it },
                            valueRange = 1f..10f,
                            steps = 8
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Vibration Alert")
                        Switch(checked = vibrate, onCheckedChange = { vibrate = it })
                    }
                }
            }

            // Flash & Brightness
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("4. Screen Color Flash", fontWeight = FontWeight.SemiBold)
                        Switch(checked = flash, onCheckedChange = { flash = it })
                    }

                    if (flash) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Max Screen Brightness on Flash")
                            Switch(checked = boost, onCheckedChange = { boost = it })
                        }

                        Text("Active End Flash Color:", fontSize = 13.sp)
                        ColorRow(colorChoices, activeColor) { activeColor = it }

                        Text("Rest End Flash Color:", fontSize = 13.sp)
                        ColorRow(colorChoices, restColor) { restColor = it }

                        Text("Flash Duration: ${flashDuration.toInt()} ms", fontSize = 13.sp)
                        Slider(
                            value = flashDuration,
                            onValueChange = { flashDuration = it },
                            valueRange = 300f..2000f
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = { onTestAlert(buildConfig()) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("⚡ Test Flash + Sound + Vibration")
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun NumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { txt -> onChange(txt.filter { it.isDigit() }) },
        label = { Text(label, fontSize = 12.sp) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = modifier
    )
}

@Composable
fun ColorRow(colors: List<Long>, selected: Long, onSelect: (Long) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        colors.forEach { argb ->
            val isSel = argb == selected
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(
                        width = if (isSel) 3.dp else 1.dp,
                        color = if (isSel) Color.White else Color.Gray,
                        shape = CircleShape
                    )
                    .clickable { onSelect(argb) }
            )
        }
    }
}
