package com.joybeat.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.joybeat.app.ui.JoybeatApp
import com.joybeat.app.ui.theme.JoybeatTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private lateinit var db: AudioLogDb
    private lateinit var prefs: JoybeatPreferences

    private var refreshTick by mutableIntStateOf(0)
    private var themeModeState by mutableStateOf(ThemeMode.DAY)
    private var autoSlideState by mutableStateOf(true)
    private var verticalDeckState by mutableStateOf(false)
    private var serviceRunningState by mutableStateOf(false)
    private var promptedBtOnOpen = false

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshTick++
        tryPromptEnableBluetooth()
        startMonitorService()
    }

    private val notificationsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshTick++
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshTick++
        startMonitorService()
    }

    private val overlaySettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshTick++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        db = AudioLogDb(this)
        prefs = JoybeatPreferences(this)
        themeModeState = prefs.getThemeMode()
        autoSlideState = prefs.isAutoSlideEnabled()
        verticalDeckState = prefs.isVerticalDeviceLayout()

        applySystemBarAppearance(themeModeState)
        db.finalizeOrphanedSessions(excludeDeviceKey = AudioForegroundService.activeDeviceKeyFlow.value)
        db.purgeExpiredSessions()
        startMonitorService()

        setContent {
            val dataVersion by AudioForegroundService.dataVersion.collectAsState()
            val activeDeviceKey by AudioForegroundService.activeDeviceKeyFlow.collectAsState()
            val overlayEvent by AudioForegroundService.overlayEventFlow.collectAsState()

            // Refresh live clock-driven solar arc and active session durations every 30s.
            LaunchedEffect(Unit) {
                while (true) {
                    delay(30_000L)
                    refreshTick++
                    serviceRunningState = AudioForegroundService.isServiceRunning
                }
            }

            LaunchedEffect(themeModeState) {
                applySystemBarAppearance(themeModeState)
            }

            val snapshot = remember(dataVersion, activeDeviceKey, refreshTick) {
                db.buildDashboardSnapshot(this@MainActivity, activeDeviceKey)
            }
            val permissions = remember(refreshTick) {
                AudioTelemetryEngine.readPermissionSnapshot(this@MainActivity)
            }
            val solarArc = remember(refreshTick) {
                AudioTelemetryEngine.computeSolarArc(this@MainActivity)
            }

            JoybeatTheme(themeMode = themeModeState) {
                JoybeatApp(
                    snapshot = snapshot,
                    permissions = permissions,
                    solarArc = solarArc,
                    themeMode = themeModeState,
                    autoSlideEnabled = autoSlideState,
                    verticalDeviceLayout = verticalDeckState,
                    serviceRunning = serviceRunningState,
                    activePopupEvent = overlayEvent,
                    onCycleTheme = { cycleThemeMode() },
                    onToggleAutoSlide = { toggleAutoSlide() },
                    onToggleDeviceLayout = { toggleDeviceLayout() },
                    onRequestBluetooth = { requestBluetoothPermissions() },
                    onRequestEnableBluetooth = { tryPromptEnableBluetooth(force = true) },
                    onRequestNotifications = { requestNotificationPermission() },
                    onRequestOverlay = { requestOverlayPermission() },
                    onToggleService = { toggleMonitorService() },
                    onDismissPopup = { AudioForegroundService.clearOverlayEvent() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        serviceRunningState = AudioForegroundService.isServiceRunning
        refreshTick++
        if (!promptedBtOnOpen) {
            promptedBtOnOpen = true
            tryPromptEnableBluetooth(force = false)
        }
    }

    private fun applySystemBarAppearance(mode: ThemeMode) {
        val style = if (mode == ThemeMode.DAY) {
            SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        } else {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    private fun cycleThemeMode() {
        val next = when (themeModeState) {
            ThemeMode.DAY -> ThemeMode.NIGHT
            ThemeMode.NIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.DAY
        }
        themeModeState = next
        prefs.setThemeMode(next)
    }

    private fun toggleAutoSlide() {
        val next = !autoSlideState
        autoSlideState = next
        prefs.setAutoSlideEnabled(next)
    }

    private fun toggleDeviceLayout() {
        val next = !verticalDeckState
        verticalDeckState = next
        prefs.setVerticalDeviceLayout(next)
    }

    private fun requestBluetoothPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            bluetoothPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN
                )
            )
        } else {
            tryPromptEnableBluetooth(force = true)
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationsPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun requestOverlayPermission() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            runCatching { overlaySettingsLauncher.launch(intent) }
        }
    }

    private fun tryPromptEnableBluetooth(force: Boolean = false) {
        val perms = AudioTelemetryEngine.readPermissionSnapshot(this)
        if (!perms.bluetoothGranted) return
        if (perms.bluetoothEnabled && !force) return
        if (!perms.bluetoothEnabled) {
            runCatching {
                enableBluetoothLauncher.launch(AudioTelemetryEngine.buildEnableBluetoothIntent())
            }
        }
    }

    private fun startMonitorService() {
        val intent = Intent(this, AudioForegroundService::class.java).apply {
            action = AudioForegroundService.ACTION_SYNC_STATE
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            serviceRunningState = true
        }
    }

    private fun toggleMonitorService() {
        if (AudioForegroundService.isServiceRunning) {
            val stopIntent = Intent(this, AudioForegroundService::class.java).apply {
                action = AudioForegroundService.ACTION_STOP_MONITOR
            }
            runCatching { startService(stopIntent) }
            serviceRunningState = false
        } else {
            startMonitorService()
        }
        refreshTick++
    }
}
