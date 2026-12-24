package com.flashtimer.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class LimitMode { COUNT, TOTAL_TIME, INFINITE }
enum class DisplayMode { COUNTDOWN, STOPWATCH }
enum class Phase { IDLE, ACTIVE, REST, COMPLETED }
enum class SoundOption { NONE, BEEP, BELL, MUSIC }

data class TimerConfig(
    val activeMinutes: Int = 0,
    val activeSeconds: Int = 36,
    val restMinutes: Int = 0,
    val restSeconds: Int = 0,
    val limitMode: LimitMode = LimitMode.TOTAL_TIME,
    val targetCount: Int = 10,
    val targetTotalMinutes: Int = 25,
    val displayMode: DisplayMode = DisplayMode.COUNTDOWN,
    val soundOption: SoundOption = SoundOption.BEEP,
    val musicUri: String? = null,
    val musicClipSeconds: Int = 2,
    val vibrateEnabled: Boolean = true,
    val flashEnabled: Boolean = true,
    val boostBrightness: Boolean = true,
    val activeFlashColor: Long = 0xFFFF1744,
    val restFlashColor: Long = 0xFF00E676,
    val flashDurationMs: Long = 700L,
    val backFlashEnabled: Boolean = false,
    val backFlashDurationMs: Long = 350L
) {
    val activeDurationMs: Long get() = ((activeMinutes * 60L) + activeSeconds) * 1000L
    val restDurationMs: Long get() = ((restMinutes * 60L) + restSeconds) * 1000L
    val totalLimitMs: Long get() = targetTotalMinutes * 60_000L
}

data class SavedPreset(
    val id: String,
    val name: String,
    val config: TimerConfig
)

// In-memory only: cleared on Reset or new session, never persisted
data class PaceSummary(
    val completedActiveCycles: Int = 0,
    val earlySkips: Int = 0,
    val bangs: Int = 0,
    val totalActiveMs: Long = 0L,
    val fastestCycleMs: Long? = null,
    val lastCycleMs: Long? = null
) {
    val avgCycleMs: Long
        get() = if (completedActiveCycles > 0) totalActiveMs / completedActiveCycles else 0L

    fun record(cycleMs: Long, wasEarlySkip: Boolean): PaceSummary {
        val safeMs = cycleMs.coerceAtLeast(100L)
        val fastest = fastestCycleMs?.let { minOf(it, safeMs) } ?: safeMs
        return PaceSummary(
            completedActiveCycles = completedActiveCycles + 1,
            earlySkips = earlySkips + if (wasEarlySkip) 1 else 0,
            bangs = bangs + if (wasEarlySkip) 0 else 1,
            totalActiveMs = totalActiveMs + safeMs,
            fastestCycleMs = fastest,
            lastCycleMs = safeMs
        )
    }
}

data class TimerUiState(
    val config: TimerConfig = TimerConfig(),
    val phase: Phase = Phase.IDLE,
    val isRunning: Boolean = false,
    val currentCycle: Int = 1,
    val phaseElapsedMs: Long = 0L,
    val phaseDurationMs: Long = 36_000L,
    val totalElapsedMs: Long = 0L,
    val paceSummary: PaceSummary = PaceSummary(),
    val flashEventId: Long = 0L,
    val flashColor: Long = 0xFFFF1744,
    val flashDurationMs: Long = 700L,
    val flashBoostBrightness: Boolean = true
)

object TimerRepository {
    private const val PREFS = "cbtpace_prefs"
    private const val KEY_PRESETS = "saved_presets_json"

    private val _state = MutableStateFlow(TimerUiState())
    val state: StateFlow<TimerUiState> = _state.asStateFlow()

    private val _presets = MutableStateFlow<List<SavedPreset>>(emptyList())
    val presets: StateFlow<List<SavedPreset>> = _presets.asStateFlow()

    private var loaded = false

    fun loadAll(context: Context) {
        if (loaded) return
        loaded = true
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cfg = TimerConfig(
            activeMinutes = p.getInt("activeMin", 0),
            activeSeconds = p.getInt("activeSec", 36),
            restMinutes = p.getInt("restMin", 0),
            restSeconds = p.getInt("restSec", 0),
            limitMode = LimitMode.entries.getOrElse(p.getInt("limitMode", 1)) { LimitMode.TOTAL_TIME },
            targetCount = p.getInt("targetCount", 10),
            targetTotalMinutes = p.getInt("targetTotalMin", 25),
            displayMode = DisplayMode.entries.getOrElse(p.getInt("displayMode", 0)) { DisplayMode.COUNTDOWN },
            soundOption = SoundOption.entries.getOrElse(p.getInt("soundOption", 1)) { SoundOption.BEEP },
            musicUri = p.getString("musicUri", null),
            musicClipSeconds = p.getInt("musicClipSec", 2),
            vibrateEnabled = p.getBoolean("vibrate", true),
            flashEnabled = p.getBoolean("flash", true),
            boostBrightness = p.getBoolean("boost", true),
            activeFlashColor = p.getLong("activeColor", 0xFFFF1744),
            restFlashColor = p.getLong("restColor", 0xFF00E676),
            flashDurationMs = p.getLong("flashMs", 700L),
            backFlashEnabled = p.getBoolean("backFlash", false),
            backFlashDurationMs = p.getLong("backFlashMs", 350L)
        )
        _state.update { it.copy(config = cfg, phaseDurationMs = cfg.activeDurationMs) }
        loadPresets(p)
    }

    private fun loadPresets(p: android.content.SharedPreferences) {
        val raw = p.getString(KEY_PRESETS, null)
        if (raw == null) {
            val defaults = listOf(
                SavedPreset(
                    "def1", "Exam 36s • 25m",
                    TimerConfig(activeMinutes = 0, activeSeconds = 36, limitMode = LimitMode.TOTAL_TIME, targetTotalMinutes = 25, displayMode = DisplayMode.COUNTDOWN)
                ),
                SavedPreset(
                    "def2", "Mock 2m Bang (Stopwatch)",
                    TimerConfig(activeMinutes = 2, activeSeconds = 0, limitMode = LimitMode.INFINITE, displayMode = DisplayMode.STOPWATCH)
                ),
                SavedPreset(
                    "def3", "Gym 5m Set + 2m Rest",
                    TimerConfig(activeMinutes = 5, activeSeconds = 0, restMinutes = 2, restSeconds = 0, limitMode = LimitMode.COUNT, targetCount = 5, displayMode = DisplayMode.COUNTDOWN)
                ),
                SavedPreset(
                    "def4", "Pure Stopwatch",
                    TimerConfig(activeMinutes = 0, activeSeconds = 0, limitMode = LimitMode.INFINITE, displayMode = DisplayMode.STOPWATCH)
                )
            )
            _presets.value = defaults
            savePresetsToPrefs(p, defaults)
            return
        }
        try {
            val arr = JSONArray(raw)
            val list = mutableListOf<SavedPreset>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    SavedPreset(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        config = jsonToConfig(obj.getJSONObject("config"))
                    )
                )
            }
            _presets.value = list
        } catch (_: Exception) {
            _presets.value = emptyList()
        }
    }

    fun addPreset(context: Context, name: String, config: TimerConfig) {
        val cleanName = name.trim().ifEmpty { "Custom Preset" }
        val updated = _presets.value + SavedPreset(UUID.randomUUID().toString(), cleanName, config)
        _presets.value = updated
        savePresetsToPrefs(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), updated)
    }

    fun deletePreset(context: Context, id: String) {
        val updated = _presets.value.filterNot { it.id == id }
        _presets.value = updated
        savePresetsToPrefs(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), updated)
    }

    private fun savePresetsToPrefs(p: android.content.SharedPreferences, list: List<SavedPreset>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("name", item.name)
                put("config", configToJson(item.config))
            })
        }
        p.edit().putString(KEY_PRESETS, arr.toString()).apply()
    }

    private fun configToJson(c: TimerConfig): JSONObject = JSONObject().apply {
        put("activeMin", c.activeMinutes)
        put("activeSec", c.activeSeconds)
        put("restMin", c.restMinutes)
        put("restSec", c.restSeconds)
        put("limitMode", c.limitMode.ordinal)
        put("targetCount", c.targetCount)
        put("targetTotalMin", c.targetTotalMinutes)
        put("displayMode", c.displayMode.ordinal)
        put("soundOption", c.soundOption.ordinal)
        put("musicUri", c.musicUri ?: "")
        put("musicClipSec", c.musicClipSeconds)
        put("vibrate", c.vibrateEnabled)
        put("flash", c.flashEnabled)
        put("boost", c.boostBrightness)
        put("activeColor", c.activeFlashColor)
        put("restColor", c.restFlashColor)
        put("flashMs", c.flashDurationMs)
        put("backFlash", c.backFlashEnabled)
        put("backFlashMs", c.backFlashDurationMs)
    }

    private fun jsonToConfig(o: JSONObject): TimerConfig = TimerConfig(
        activeMinutes = o.optInt("activeMin", 0),
        activeSeconds = o.optInt("activeSec", 36),
        restMinutes = o.optInt("restMin", 0),
        restSeconds = o.optInt("restSec", 0),
        limitMode = LimitMode.entries.getOrElse(o.optInt("limitMode", 1)) { LimitMode.TOTAL_TIME },
        targetCount = o.optInt("targetCount", 10),
        targetTotalMinutes = o.optInt("targetTotalMin", 25),
        displayMode = DisplayMode.entries.getOrElse(o.optInt("displayMode", 0)) { DisplayMode.COUNTDOWN },
        soundOption = SoundOption.entries.getOrElse(o.optInt("soundOption", 1)) { SoundOption.BEEP },
        musicUri = o.optString("musicUri", "").ifBlank { null },
        musicClipSeconds = o.optInt("musicClipSec", 2),
        vibrateEnabled = o.optBoolean("vibrate", true),
        flashEnabled = o.optBoolean("flash", true),
        boostBrightness = o.optBoolean("boost", true),
        activeFlashColor = o.optLong("activeColor", 0xFFFF1744),
        restFlashColor = o.optLong("restColor", 0xFF00E676),
        flashDurationMs = o.optLong("flashMs", 700L),
        backFlashEnabled = o.optBoolean("backFlash", false),
        backFlashDurationMs = o.optLong("backFlashMs", 350L)
    )

    fun updateConfig(context: Context, cfg: TimerConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("activeMin", cfg.activeMinutes)
            .putInt("activeSec", cfg.activeSeconds)
            .putInt("restMin", cfg.restMinutes)
            .putInt("restSec", cfg.restSeconds)
            .putInt("limitMode", cfg.limitMode.ordinal)
            .putInt("targetCount", cfg.targetCount)
            .putInt("targetTotalMin", cfg.targetTotalMinutes)
            .putInt("displayMode", cfg.displayMode.ordinal)
            .putInt("soundOption", cfg.soundOption.ordinal)
            .putString("musicUri", cfg.musicUri)
            .putInt("musicClipSec", cfg.musicClipSeconds)
            .putBoolean("vibrate", cfg.vibrateEnabled)
            .putBoolean("flash", cfg.flashEnabled)
            .putBoolean("boost", cfg.boostBrightness)
            .putLong("activeColor", cfg.activeFlashColor)
            .putLong("restColor", cfg.restFlashColor)
            .putLong("flashMs", cfg.flashDurationMs)
            .putBoolean("backFlash", cfg.backFlashEnabled)
            .putLong("backFlashMs", cfg.backFlashDurationMs)
            .apply()

        _state.update { cur ->
            if (cur.phase == Phase.IDLE || cur.phase == Phase.COMPLETED) {
                cur.copy(
                    config = cfg,
                    phase = Phase.IDLE,
                    phaseElapsedMs = 0L,
                    phaseDurationMs = cfg.activeDurationMs,
                    totalElapsedMs = 0L,
                    currentCycle = 1,
                    paceSummary = PaceSummary()
                )
            } else {
                cur.copy(config = cfg)
            }
        }
    }

    fun updateState(transform: (TimerUiState) -> TimerUiState) {
        _state.update(transform)
    }
}

class TimerService : Service() {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var tickerJob: Job? = null
    private var mediaStopJob: Job? = null
    private var torchJob: Job? = null
    private var toneGenerator: ToneGenerator? = null
    private var mediaPlayer: MediaPlayer? = null
    private var cachedFlashCamId: String? = null

    private var lastTickElapsed = 0L
    private var accumulatedTotalMs = 0L
    private var accumulatedPhaseMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        TimerRepository.loadAll(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_OR_RESUME -> startOrResume()
            ACTION_PAUSE -> pause()
            ACTION_RESET -> reset()
            ACTION_SKIP -> skipPhase()
            ACTION_TEST_ALERT -> triggerAlert(isRestEnd = false)
        }
        return START_NOT_STICKY
    }

    private fun startOrResume() {
        val current = TimerRepository.state.value
        val cfg = current.config

        if (current.phase == Phase.IDLE || current.phase == Phase.COMPLETED) {
            accumulatedTotalMs = 0L
            accumulatedPhaseMs = 0L
            TimerRepository.updateState {
                it.copy(
                    phase = Phase.ACTIVE,
                    isRunning = true,
                    currentCycle = 1,
                    phaseElapsedMs = 0L,
                    phaseDurationMs = cfg.activeDurationMs,
                    totalElapsedMs = 0L,
                    paceSummary = PaceSummary()
                )
            }
        } else {
            accumulatedTotalMs = current.totalElapsedMs
            accumulatedPhaseMs = current.phaseElapsedMs
            TimerRepository.updateState { it.copy(isRunning = true) }
        }

        startForeground(NOTIF_ID, buildNotification("Running..."))
        lastTickElapsed = SystemClock.elapsedRealtime()
        startTicker()
    }

    private fun pause() {
        tickerJob?.cancel()
        TimerRepository.updateState { it.copy(isRunning = false) }
        updateNotification("Paused")
    }

    private fun reset() {
        tickerJob?.cancel()
        stopAudio()
        turnOffTorchSafe()
        accumulatedTotalMs = 0L
        accumulatedPhaseMs = 0L
        val cfg = TimerRepository.state.value.config
        TimerRepository.updateState {
            it.copy(
                phase = Phase.IDLE,
                isRunning = false,
                currentCycle = 1,
                phaseElapsedMs = 0L,
                phaseDurationMs = cfg.activeDurationMs,
                totalElapsedMs = 0L,
                paceSummary = PaceSummary()
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun skipPhase() {
        val st = TimerRepository.state.value
        if (st.phase == Phase.IDLE || st.phase == Phase.COMPLETED) return
        val cfg = st.config
        if (cfg.activeDurationMs <= 0L) return

        val elapsedInPhase = accumulatedPhaseMs
        accumulatedPhaseMs = 0L

        if (st.phase == Phase.ACTIVE) {
            val updatedPace = st.paceSummary.record(elapsedInPhase, wasEarlySkip = true)
            if (cfg.limitMode == LimitMode.COUNT && st.currentCycle >= cfg.targetCount) {
                TimerRepository.updateState { it.copy(paceSummary = updatedPace) }
                finishSession()
                return
            }
            if (cfg.restDurationMs > 0L) {
                TimerRepository.updateState {
                    it.copy(
                        phase = Phase.REST,
                        phaseElapsedMs = 0L,
                        phaseDurationMs = cfg.restDurationMs,
                        paceSummary = updatedPace
                    )
                }
            } else {
                TimerRepository.updateState {
                    it.copy(
                        phase = Phase.ACTIVE,
                        currentCycle = it.currentCycle + 1,
                        phaseElapsedMs = 0L,
                        phaseDurationMs = cfg.activeDurationMs,
                        paceSummary = updatedPace
                    )
                }
            }
        } else {
            TimerRepository.updateState {
                it.copy(
                    phase = Phase.ACTIVE,
                    currentCycle = it.currentCycle + 1,
                    phaseElapsedMs = 0L,
                    phaseDurationMs = cfg.activeDurationMs
                )
            }
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var lastNotifSec = -1L
            while (isActive) {
                delay(50L)
                val now = SystemClock.elapsedRealtime()
                val delta = (now - lastTickElapsed).coerceAtLeast(0L)
                lastTickElapsed = now

                val st = TimerRepository.state.value
                if (!st.isRunning) break

                val cfg = st.config
                accumulatedTotalMs += delta
                accumulatedPhaseMs += delta

                if (cfg.limitMode == LimitMode.TOTAL_TIME &&
                    cfg.totalLimitMs > 0L &&
                    accumulatedTotalMs >= cfg.totalLimitMs
                ) {
                    accumulatedTotalMs = cfg.totalLimitMs
                    finishSession()
                    break
                }

                if (cfg.activeDurationMs <= 0L) {
                    TimerRepository.updateState {
                        it.copy(totalElapsedMs = accumulatedTotalMs, phaseElapsedMs = accumulatedTotalMs)
                    }
                } else {
                    var phase = st.phase
                    var cycle = st.currentCycle
                    var phaseDur = if (phase == Phase.REST) cfg.restDurationMs else cfg.activeDurationMs
                    var pace = st.paceSummary
                    var completed = false

                    while (phaseDur > 0L && accumulatedPhaseMs >= phaseDur) {
                        accumulatedPhaseMs -= phaseDur
                        if (phase == Phase.ACTIVE) {
                            pace = pace.record(cfg.activeDurationMs, wasEarlySkip = false)
                            if (cfg.limitMode == LimitMode.COUNT && cycle >= cfg.targetCount) {
                                completed = true
                                break
                            }
                            triggerAlert(isRestEnd = false)
                            if (cfg.restDurationMs > 0L) {
                                phase = Phase.REST
                                phaseDur = cfg.restDurationMs
                            } else {
                                cycle += 1
                                phase = Phase.ACTIVE
                                phaseDur = cfg.activeDurationMs
                            }
                        } else {
                            triggerAlert(isRestEnd = true)
                            cycle += 1
                            phase = Phase.ACTIVE
                            phaseDur = cfg.activeDurationMs
                        }
                    }

                    TimerRepository.updateState {
                        it.copy(
                            phase = phase,
                            currentCycle = cycle,
                            phaseElapsedMs = accumulatedPhaseMs,
                            phaseDurationMs = phaseDur,
                            totalElapsedMs = accumulatedTotalMs,
                            paceSummary = pace
                        )
                    }

                    if (completed) {
                        finishSession()
                        break
                    }
                }

                val sec = accumulatedTotalMs / 1000L
                if (sec != lastNotifSec) {
                    lastNotifSec = sec
                    val cur = TimerRepository.state.value
                    val label = if (cur.phase == Phase.REST) "REST" else "ACTIVE"
                    updateNotification("$label • Cycle ${cur.currentCycle} • ${formatMs(cur.totalElapsedMs)}")
                }
            }
        }
    }

    private fun finishSession() {
        tickerJob?.cancel()
        triggerAlert(isRestEnd = true, isSessionEnd = true)
        TimerRepository.updateState {
            it.copy(
                phase = Phase.COMPLETED,
                isRunning = false,
                phaseElapsedMs = 0L,
                totalElapsedMs = accumulatedTotalMs
            )
        }
        updateNotification("Session Complete!")
        stopForeground(STOP_FOREGROUND_DETACH)
    }

    private fun triggerAlert(isRestEnd: Boolean, isSessionEnd: Boolean = false) {
        val cfg = TimerRepository.state.value.config

        if (cfg.flashEnabled) {
            val color = if (isRestEnd) cfg.restFlashColor else cfg.activeFlashColor
            TimerRepository.updateState {
                it.copy(
                    flashEventId = it.flashEventId + 1L,
                    flashColor = color,
                    flashDurationMs = cfg.flashDurationMs,
                    flashBoostBrightness = cfg.boostBrightness
                )
            }
        }

        if (cfg.backFlashEnabled) {
            triggerBackFlash(cfg.backFlashDurationMs, isRestEnd = isRestEnd)
        }

        if (cfg.vibrateEnabled) {
            vibrate(isRestEnd = isRestEnd, isSessionEnd = isSessionEnd)
        }

        playSound(cfg, isRestEnd = isRestEnd, isSessionEnd = isSessionEnd)
    }

    private fun getFlashCameraId(): String? {
        cachedFlashCamId?.let { return it }
        return try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
            val back = cm.cameraIdList.firstOrNull { id ->
                val ch = cm.getCameraCharacteristics(id)
                ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }
            val any = back ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            cachedFlashCamId = any
            any
        } catch (_: Exception) {
            null
        }
    }

    private fun triggerBackFlash(durationMs: Long, isRestEnd: Boolean) {
        val camId = getFlashCameraId() ?: return
        val cm = getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        torchJob?.cancel()
        torchJob = scope.launch {
            try {
                if (isRestEnd) {
                    cm.setTorchMode(camId, true)
                    delay(140L)
                    cm.setTorchMode(camId, false)
                    delay(90L)
                    cm.setTorchMode(camId, true)
                    delay(durationMs)
                } else {
                    cm.setTorchMode(camId, true)
                    delay(durationMs)
                }
            } catch (_: Exception) {
            } finally {
                try {
                    cm.setTorchMode(camId, false)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun turnOffTorchSafe() {
        torchJob?.cancel()
        val camId = cachedFlashCamId ?: return
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            cm?.setTorchMode(camId, false)
        } catch (_: Exception) {
        }
    }

    private fun vibrate(isRestEnd: Boolean, isSessionEnd: Boolean) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            val pattern = when {
                isSessionEnd -> longArrayOf(0, 300, 100, 300, 100, 450)
                isRestEnd -> longArrayOf(0, 180, 90, 180)
                else -> longArrayOf(0, 350)
            }
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } catch (_: Exception) {
        }
    }

    private fun playSound(cfg: TimerConfig, isRestEnd: Boolean, isSessionEnd: Boolean) {
        when (cfg.soundOption) {
            SoundOption.NONE -> Unit
            SoundOption.BEEP -> playTone(
                if (isSessionEnd) ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD
                else if (isRestEnd) ToneGenerator.TONE_PROP_BEEP2
                else ToneGenerator.TONE_PROP_BEEP,
                durationMs = if (isSessionEnd) 700 else 300
            )
            SoundOption.BELL -> playTone(
                if (isRestEnd) ToneGenerator.TONE_SUP_PIP else ToneGenerator.TONE_CDMA_HIGH_L,
                durationMs = if (isSessionEnd) 800 else 450
            )
            SoundOption.MUSIC -> {
                val uriStr = cfg.musicUri
                if (uriStr.isNullOrBlank()) {
                    playTone(ToneGenerator.TONE_PROP_BEEP, 350)
                } else {
                    playCustomMusic(Uri.parse(uriStr), cfg.musicClipSeconds)
                }
            }
        }
    }

    private fun playTone(toneType: Int, durationMs: Int) {
        try {
            if (toneGenerator == null) {
                toneGenerator = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            }
            toneGenerator?.startTone(toneType, durationMs)
        } catch (_: Exception) {
        }
    }

    private fun playCustomMusic(uri: Uri, clipSeconds: Int) {
        try {
            mediaStopJob?.cancel()
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(this@TimerService, uri)
                prepare()
                start()
            }
            mediaStopJob = scope.launch {
                delay(clipSeconds * 1000L)
                stopAudio()
            }
        } catch (_: Exception) {
            playTone(ToneGenerator.TONE_PROP_BEEP, 350)
        }
    }

    private fun stopAudio() {
        mediaStopJob?.cancel()
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(
            CHANNEL_ID,
            "CBTpace Running",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("CBTpace")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        stopAudio()
        turnOffTorchSafe()
        toneGenerator?.release()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "cbtpace_channel"
        private const val NOTIF_ID = 101
        const val ACTION_START_OR_RESUME = "START_OR_RESUME"
        const val ACTION_PAUSE = "PAUSE"
        const val ACTION_RESET = "RESET"
        const val ACTION_SKIP = "SKIP"
        const val ACTION_TEST_ALERT = "TEST_ALERT"

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, TimerService::class.java).apply { this.action = action }
            if (action == ACTION_START_OR_RESUME) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }

        fun formatMs(ms: Long): String {
            val totalSec = (ms.coerceAtLeast(0L) + 500L) / 1000L
            val h = totalSec / 3600
            val m = (totalSec % 3600) / 60
            val s = totalSec % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
        }

        fun formatSecDecimal(ms: Long): String {
            val sec = ms.coerceAtLeast(0L) / 1000.0
            return "%.1fs".format(sec)
        }
    }
}
