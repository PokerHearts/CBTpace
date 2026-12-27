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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

// CBTpace design tokens: light ice-white surfaces, deep navy text and
// sky-blue accents, matching the app logo palette.
private val IceBackground = Color(0xFFF7FCFF)
private val IceBackgroundDeep = Color(0xFFEAF6FF)
private val NavyText = Color(0xFF0C2D4D)
private val NavySoft = Color(0xFF0C4A6E)
private val SkyPrimary = Color(0xFF0284C7)
private val SkyBright = Color(0xFF38BDF8)
private val PaleTrack = Color(0xFFDCEFFB)
private val PaleContainer = Color(0xFFE3F2FD)
private val CardBorder = Color(0xFFD6EAF7)
private val MutedText = Color(0xFF5B7A94)
private val RestGreen = Color(0xFF15803D)
private val AlertRed = Color(0xFFDC2626)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TimerRepository.loadAll(this)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = SkyPrimary,
                    onPrimary = Color.White,
                    primaryContainer = SkyPrimary,
                    onPrimaryContainer = Color.White,
                    secondary = SkyBright,
                    onSecondary = Color.White,
                    secondaryContainer = PaleContainer,
                    onSecondaryContainer = NavySoft,
                    background = IceBackground,
                    onBackground = NavyText,
                    surface = Color.White,
                    onSurface = NavyText,
                    surfaceVariant = PaleContainer,
                    onSurfaceVariant = MutedText,
                    outline = CardBorder,
                    outlineVariant = CardBorder,
                    error = AlertRed
                )
            ) {
                CBTpaceApp(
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
fun CBTpaceApp(
    onKeepScreenOn: (Boolean) -> Unit,
    onBrightnessBoost: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val state by TimerRepository.state.collectAsState()
    val presets by TimerRepository.presets.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var isFlashing by remember { mutableStateOf(false) }
    var flashColor by remember { mutableStateOf(Color.Red) }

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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(IceBackground, IceBackgroundDeep)
                )
            )
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Column(modifier = Modifier.statusBarsPadding().background(Color.Transparent)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "CBT",
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = NavyText
                            )
                            Text(
                                text = "pace",
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = SkyPrimary
                            )
                            if (state.isRunning && selectedTab != 0) {
                                Spacer(Modifier.width(10.dp))
                                Surface(
                                    color = AlertRed.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = "LIVE • ${TimerService.formatMs(state.totalElapsedMs)}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AlertRed,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        Surface(
                            onClick = {
                                val next = if (state.config.displayMode == DisplayMode.COUNTDOWN)
                                    DisplayMode.STOPWATCH else DisplayMode.COUNTDOWN
                                TimerRepository.updateConfig(context, state.config.copy(displayMode = next))
                            },
                            color = Color.White,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, CardBorder),
                            shadowElevation = 1.dp
                        ) {
                            Text(
                                text = if (state.config.displayMode == DisplayMode.STOPWATCH) "↑ Count Up" else "↓ Count Down",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = NavySoft,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(PaleContainer)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("Timer", "Setup", "Presets").forEachIndexed { index, label ->
                            val isSelected = selectedTab == index
                            Surface(
                                onClick = { selectedTab = index },
                                color = if (isSelected) Color.White else Color.Transparent,
                                shape = RoundedCornerShape(50),
                                shadowElevation = if (isSelected) 2.dp else 0.dp,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = label,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = if (isSelected) NavyText else MutedText,
                                    modifier = Modifier.padding(vertical = 9.dp),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                when (selectedTab) {
                    0 -> PracticeTab(state = state)
                    1 -> SetupTab(
                        config = state.config,
                        onSave = { newCfg ->
                            TimerRepository.updateConfig(context, newCfg)
                        },
                        onSaveAndGo = { newCfg ->
                            TimerRepository.updateConfig(context, newCfg)
                            selectedTab = 0
                        },
                        onTestAlert = { newCfg ->
                            TimerRepository.updateConfig(context, newCfg)
                            TimerService.sendAction(context, TimerService.ACTION_TEST_ALERT)
                        },
                        onSavePreset = { name, cfg ->
                            TimerRepository.addPreset(context, name, cfg)
                        }
                    )
                    2 -> PresetsTab(
                        presets = presets,
                        currentConfig = state.config,
                        onSelectPreset = { preset ->
                            TimerRepository.updateConfig(context, preset.config)
                            selectedTab = 0
                        },
                        onSaveCurrentAsPreset = { name ->
                            TimerRepository.addPreset(context, name, state.config)
                        },
                        onDeletePreset = { id ->
                            TimerRepository.deletePreset(context, id)
                        }
                    )
                }
            }
        }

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

@Composable
fun PracticeTab(state: TimerUiState) {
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

    val phaseAccent = when (state.phase) {
        Phase.ACTIVE -> SkyPrimary
        Phase.REST -> RestGreen
        Phase.COMPLETED -> SkyPrimary
        Phase.IDLE -> MutedText
    }

    val progress = if (isPureStopwatch || state.phaseDurationMs <= 0L) {
        0f
    } else {
        (state.phaseElapsedMs.toFloat() / state.phaseDurationMs.toFloat()).coerceIn(0f, 1f)
    }

    val alertTags = buildList {
        if (cfg.flashEnabled) add("Screen Flash")
        if (cfg.backFlashEnabled) add("Back LED")
        if (cfg.soundOption != SoundOption.NONE) add(cfg.soundOption.name.lowercase().replaceFirstChar { it.uppercase() })
        if (cfg.vibrateEnabled) add("Vibrate")
    }.joinToString(" • ").ifEmpty { "Silent" }

    val nextBangMs = (state.phaseDurationMs - state.phaseElapsedMs).coerceAtLeast(0L)
    val limitText = when (cfg.limitMode) {
        LimitMode.COUNT -> "Target: ${cfg.targetCount} cycles"
        LimitMode.TOTAL_TIME -> "Total Limit: ${cfg.targetTotalMinutes}m (Elapsed ${TimerService.formatMs(state.totalElapsedMs)})"
        LimitMode.INFINITE -> "Elapsed: ${TimerService.formatMs(state.totalElapsedMs)} • ∞"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Quiet alert summary
        Text(
            text = "Alerts: $alertTags",
            style = MaterialTheme.typography.bodySmall,
            color = MutedText,
            textAlign = TextAlign.Center
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, CardBorder),
                shadowElevation = 1.dp
            ) {
                Text(
                    text = phaseBadgeText,
                    color = phaseAccent,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            Spacer(Modifier.height(16.dp))

            // Hero timer inside a circular progress ring
            Box(
                modifier = Modifier.size(272.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxSize(),
                    color = phaseAccent,
                    trackColor = PaleTrack,
                    strokeWidth = 14.dp,
                    strokeCap = StrokeCap.Round
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 34.dp)
                ) {
                    Text(
                        text = mainTimeText,
                        fontSize = if (mainTimeText.length > 5) 44.sp else 60.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = (-2).sp,
                        color = NavyText,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(6.dp))
                    if (!isPureStopwatch && cfg.displayMode == DisplayMode.STOPWATCH) {
                        Text(
                            text = "Next Bang in ${TimerService.formatMs(nextBangMs)} • Cycle #${state.currentCycle}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = SkyPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(3.dp))
                    }
                    Text(
                        text = limitText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedText,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Active / Rest soft cards with the real config values
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DurationCard(
                    label = "Active",
                    value = "${cfg.activeMinutes}:${cfg.activeSeconds.toString().padStart(2, '0')}",
                    modifier = Modifier.weight(1f)
                )
                DurationCard(
                    label = "Rest",
                    value = "${cfg.restMinutes}:${cfg.restSeconds.toString().padStart(2, '0')}",
                    modifier = Modifier.weight(1f)
                )
            }

            // In-memory Smart Pace Summary (shows when at least 1 active cycle completes/skips)
            val pace = state.paceSummary
            if (!isPureStopwatch && pace.completedActiveCycles > 0) {
                Spacer(Modifier.height(12.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, CardBorder),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (state.phase == Phase.COMPLETED) "Session Pace Summary" else "Live Pace Summary",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = NavySoft
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            PaceStat("Cycles", "${pace.completedActiveCycles}")
                            PaceStat("Avg Pace", TimerService.formatSecDecimal(pace.avgCycleMs))
                            PaceStat("Fastest", pace.fastestCycleMs?.let { TimerService.formatSecDecimal(it) } ?: "-")
                            PaceStat("Beat / Bang", "${pace.earlySkips} / ${pace.bangs}")
                        }
                    }
                }
            }
        }

        // Bottom Action Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = { TimerService.sendAction(context, TimerService.ACTION_RESET) },
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.White,
                    contentColor = NavySoft
                ),
                border = BorderStroke(1.dp, CardBorder),
                enabled = state.phase != Phase.IDLE
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Reset", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text("Reset", fontWeight = FontWeight.SemiBold)
            }

            Button(
                onClick = {
                    val action = if (state.isRunning) TimerService.ACTION_PAUSE
                    else TimerService.ACTION_START_OR_RESUME
                    TimerService.sendAction(context, action)
                },
                modifier = Modifier
                    .weight(1.35f)
                    .height(58.dp),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.isRunning) NavyText else SkyPrimary,
                    contentColor = Color.White
                ),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp)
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
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.White,
                    contentColor = NavySoft
                ),
                border = BorderStroke(1.dp, CardBorder),
                enabled = (state.phase == Phase.ACTIVE || state.phase == Phase.REST) && !isPureStopwatch
            ) {
                Text("Skip", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun DurationCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, CardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label.uppercase(),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                color = MutedText
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = NavyText
            )
        }
    }
}

@Composable
fun PaceStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = NavyText)
        Text(label, fontSize = 11.sp, color = MutedText)
    }
}

@Composable
fun SetupTab(
    config: TimerConfig,
    onSave: (TimerConfig) -> Unit,
    onSaveAndGo: (TimerConfig) -> Unit,
    onTestAlert: (TimerConfig) -> Unit,
    onSavePreset: (String, TimerConfig) -> Unit
) {
    val context = LocalContext.current

    var activeMin by remember(config) { mutableStateOf(config.activeMinutes.toString()) }
    var activeSec by remember(config) { mutableStateOf(config.activeSeconds.toString()) }
    var restMin by remember(config) { mutableStateOf(config.restMinutes.toString()) }
    var restSec by remember(config) { mutableStateOf(config.restSeconds.toString()) }
    var limitMode by remember(config) { mutableStateOf(config.limitMode) }
    var targetCount by remember(config) { mutableStateOf(config.targetCount.toString()) }
    var targetTotalMin by remember(config) { mutableStateOf(config.targetTotalMinutes.toString()) }
    var soundOption by remember(config) { mutableStateOf(config.soundOption) }
    var musicUri by remember(config) { mutableStateOf(config.musicUri) }
    var musicClipSec by remember(config) { mutableStateOf(config.musicClipSeconds.toFloat()) }
    var vibrate by remember(config) { mutableStateOf(config.vibrateEnabled) }
    var flash by remember(config) { mutableStateOf(config.flashEnabled) }
    var boost by remember(config) { mutableStateOf(config.boostBrightness) }
    var activeColor by remember(config) { mutableStateOf(config.activeFlashColor) }
    var restColor by remember(config) { mutableStateOf(config.restFlashColor) }
    var flashDuration by remember(config) { mutableStateOf(config.flashDurationMs.toFloat()) }
    var backFlash by remember(config) { mutableStateOf(config.backFlashEnabled) }
    var backFlashDur by remember(config) { mutableStateOf(config.backFlashDurationMs.toFloat()) }

    var showSaveDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }

    fun buildConfig(): TimerConfig = config.copy(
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
        flashDurationMs = flashDuration.toLong(),
        backFlashEnabled = backFlash,
        backFlashDurationMs = backFlashDur.toLong()
    )

    // Auto-save edits if user taps another top tab directly
    DisposableEffect(Unit) {
        onDispose { onSave(buildConfig()) }
    }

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

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        backFlash = granted
    }

    val colorChoices = listOf(
        0xFFFF1744L, 0xFFFFAB00L, 0xFF00E676L,
        0xFF00E5FFL, 0xFF2979FFL, 0xFFD500F9L, 0xFFFFFFFFL
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Durations
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, CardBorder),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("1. Interval Durations (0m 0s = Pure Stopwatch)", fontWeight = FontWeight.Bold, color = NavyText)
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

        // 2. Limit
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, CardBorder),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("2. Session Stop Limit", fontWeight = FontWeight.Bold, color = NavyText)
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

        // 3. Sound & Vibration
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, CardBorder),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("3. Sound & Vibration", fontWeight = FontWeight.Bold, color = NavyText)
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.White,
                            contentColor = NavySoft
                        ),
                        border = BorderStroke(1.dp, CardBorder)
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

        // 4. Screen Flash & Back Camera Flash
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, CardBorder),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("4. Screen Color Flash", fontWeight = FontWeight.Bold, color = NavyText)
                    Switch(checked = flash, onCheckedChange = { flash = it })
                }

                if (flash) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Max Brightness on Flash")
                        Switch(checked = boost, onCheckedChange = { boost = it })
                    }
                    Text("Active End Flash Color:", fontSize = 13.sp)
                    ColorRow(colorChoices, activeColor) { activeColor = it }
                    Text("Rest End Flash Color:", fontSize = 13.sp)
                    ColorRow(colorChoices, restColor) { restColor = it }
                    Text("Screen Flash Duration: ${flashDuration.toInt()} ms", fontSize = 13.sp)
                    Slider(
                        value = flashDuration,
                        onValueChange = { flashDuration = it },
                        valueRange = 300f..2000f
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("5. Back Camera LED Flash", fontWeight = FontWeight.Bold, color = NavyText)
                        Text("Blinks rear torch even if screen faces down", fontSize = 12.sp, color = MutedText)
                    }
                    Switch(
                        checked = backFlash,
                        onCheckedChange = { wantOn ->
                            if (wantOn) {
                                val granted = ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    backFlash = true
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            } else {
                                backFlash = false
                            }
                        }
                    )
                }

                if (backFlash) {
                    Text("Back LED Flash Duration: ${backFlashDur.toInt()} ms", fontSize = 13.sp)
                    Slider(
                        value = backFlashDur,
                        onValueChange = { backFlashDur = it },
                        valueRange = 150f..1000f
                    )
                }
            }
        }

        OutlinedButton(
            onClick = { onTestAlert(buildConfig()) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color.White,
                contentColor = NavySoft
            ),
            border = BorderStroke(1.dp, CardBorder)
        ) {
            Text("Test Flash + Back LED + Sound + Vibrate", fontWeight = FontWeight.SemiBold)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = {
                    presetName = ""
                    showSaveDialog = true
                },
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.White,
                    contentColor = NavySoft
                ),
                border = BorderStroke(1.dp, CardBorder)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save Preset")
            }

            Button(
                onClick = { onSaveAndGo(buildConfig()) },
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = SkyPrimary, contentColor = Color.White)
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Apply & Go")
            }
        }

        Spacer(Modifier.height(20.dp))
    }

    if (showSaveDialog) {
        SavePresetDialog(
            name = presetName,
            onNameChange = { presetName = it },
            onConfirm = {
                onSavePreset(presetName, buildConfig())
                showSaveDialog = false
            },
            onDismiss = { showSaveDialog = false }
        )
    }
}

@Composable
fun PresetsTab(
    presets: List<SavedPreset>,
    currentConfig: TimerConfig,
    onSelectPreset: (SavedPreset) -> Unit,
    onSaveCurrentAsPreset: (String) -> Unit,
    onDeletePreset: (String) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(
            onClick = {
                presetName = ""
                showDialog = true
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = SkyPrimary, contentColor = Color.White)
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Save Current Setup as Preset")
        }

        Text(
            text = "Tap any preset to load it and jump to Timer:",
            style = MaterialTheme.typography.bodySmall,
            color = MutedText
        )

        presets.forEach { item ->
            val c = item.config
            val summary = buildString {
                if (c.activeDurationMs <= 0L) {
                    append("Pure Stopwatch")
                } else {
                    append("Active ${c.activeMinutes}m ${c.activeSeconds}s")
                    if (c.restDurationMs > 0L) append(" • Rest ${c.restMinutes}m ${c.restSeconds}s")
                }
                append(" • ")
                append(
                    when (c.limitMode) {
                        LimitMode.COUNT -> "${c.targetCount} cycles"
                        LimitMode.TOTAL_TIME -> "${c.targetTotalMinutes}m total"
                        LimitMode.INFINITE -> "∞"
                    }
                )
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, CardBorder),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectPreset(item) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(PaleContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = SkyPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            color = NavyText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = summary,
                            fontSize = 12.sp,
                            color = MutedText
                        )
                    }
                    IconButton(onClick = { onDeletePreset(item.id) }) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete preset",
                            tint = AlertRed
                        )
                    }
                }
            }
        }
    }

    if (showDialog) {
        SavePresetDialog(
            name = presetName,
            onNameChange = { presetName = it },
            onConfirm = {
                onSaveCurrentAsPreset(presetName)
                showDialog = false
            },
            onDismiss = { showDialog = false }
        )
    }
}

@Composable
fun SavePresetDialog(
    name: String,
    onNameChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save Custom Preset") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                label = { Text("Preset Name (e.g. SSC Quant 36s)") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SkyPrimary,
                    unfocusedBorderColor = CardBorder,
                    focusedLabelColor = SkyPrimary,
                    unfocusedLabelColor = MutedText,
                    focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White,
                    focusedTextColor = NavyText,
                    unfocusedTextColor = NavyText
                ),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = SkyPrimary, contentColor = Color.White)
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun NumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { txt -> onChange(txt.filter { it.isDigit() }) },
        label = { Text(label, fontSize = 12.sp) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = SkyPrimary,
            unfocusedBorderColor = CardBorder,
            focusedLabelColor = SkyPrimary,
            unfocusedLabelColor = MutedText,
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
            focusedTextColor = NavyText,
            unfocusedTextColor = NavyText
        ),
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
                        color = if (isSel) NavyText else CardBorder,
                        shape = CircleShape
                    )
                    .clickable { onSelect(argb) }
            )
        }
    }
}
