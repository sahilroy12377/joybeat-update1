package com.joybeat.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AudioForegroundService : Service() {

    private lateinit var db: AudioLogDb
    private lateinit var overlayController: OverlayController
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager

    private val handler = Handler(Looper.getMainLooper())
    private var activeDeviceKey: String? = null
    private var activeDeviceName: String = ""
    private var activeDeviceMac: String = ""
    private var activeConnectionType: String = AudioLogDb.CONN_BLUETOOTH
    private var activeIsUnknown: Boolean = false
    private var activeMacMasked: Boolean = false
    private var activeBatteryPct: Int? = null
    private var activeSessionStartMs: Long = 0L
    private var activeRssiDbm: Int? = null
    private var activeTrend: String = SignalAnalyzer.TREND_UNAVAILABLE
    private val rssiWindow = ArrayDeque<Int>()

    private var wiredReceiverRegistered = false
    private var volumeObserverRegistered = false
    private var btAdapterReceiverRegistered = false
    private var lastObservedVolumePct: Int = -1

    private val rssiPollRunnable = object : Runnable {
        override fun run() {
            val key = activeDeviceKey
            if (key != null && activeConnectionType == AudioLogDb.CONN_BLUETOOTH) {
                pollConnectedBluetoothRssi(key)
                handler.postDelayed(this, RSSI_POLL_INTERVAL_MS)
            }
        }
    }

    private val wiredReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_HEADSET_PLUG) return
            val state = intent.getIntExtra("state", -1)
            val hasMic = intent.getIntExtra("microphone", 0) == 1
            when (state) {
                1 -> handleWiredConnected(hasMic)
                0 -> handleWiredDisconnected()
            }
        }
    }

    private val btStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            if (state == BluetoothAdapter.STATE_OFF &&
                activeDeviceKey != null &&
                activeConnectionType == AudioLogDb.CONN_BLUETOOTH
            ) {
                handleBluetoothDisconnected(
                    deviceName = activeDeviceName,
                    deviceMac = activeDeviceMac,
                    rssiDbm = activeRssiDbm,
                    macMasked = activeMacMasked
                )
            }
        }
    }

    private val volumeObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            val key = activeDeviceKey ?: return
            val currentVol = AudioTelemetryEngine.getRealMusicVolumePct(this@AudioForegroundService)
            if (currentVol != lastObservedVolumePct) {
                lastObservedVolumePct = currentVol
                db.recordVolumeSnapshot(key, currentVol)
                broadcastDataUpdated()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        db = AudioLogDb(this)
        overlayController = OverlayController(this)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        createNotificationChannels()
        startForegroundSafely(buildForegroundNotification(getString(R.string.notif_idle)))

        db.finalizeOrphanedSessions(excludeDeviceKey = null)
        db.purgeExpiredSessions()

        registerWiredReceiver()
        registerBtStateReceiver()
        registerVolumeObserver()
        syncCurrentlyConnectedAudio()
        isServiceRunning = true
        broadcastDataUpdated()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundSafely(buildForegroundNotification(currentStatusText()))

        when (intent?.action) {
            ACTION_BT_CONNECTED -> {
                val name = intent.getStringExtra(EXTRA_DEVICE_NAME).orEmpty()
                val mac = intent.getStringExtra(EXTRA_DEVICE_MAC).orEmpty()
                val macMasked = intent.getBooleanExtra(EXTRA_MAC_MASKED, false)
                val battery = if (intent.hasExtra(EXTRA_BATTERY_PCT)) {
                    intent.getIntExtra(EXTRA_BATTERY_PCT, -1).takeIf { it in 0..100 }
                } else {
                    null
                }
                val rssi = if (intent.hasExtra(EXTRA_RSSI_DBM)) {
                    intent.getIntExtra(EXTRA_RSSI_DBM, Int.MIN_VALUE).takeIf { it in -120..10 }
                } else {
                    null
                }
                handleBluetoothConnected(name, mac, battery, rssi, macMasked)
            }

            ACTION_BT_DISCONNECTED -> {
                val name = intent.getStringExtra(EXTRA_DEVICE_NAME).orEmpty()
                val mac = intent.getStringExtra(EXTRA_DEVICE_MAC).orEmpty()
                val macMasked = intent.getBooleanExtra(EXTRA_MAC_MASKED, false)
                val rssi = if (intent.hasExtra(EXTRA_RSSI_DBM)) {
                    intent.getIntExtra(EXTRA_RSSI_DBM, Int.MIN_VALUE).takeIf { it in -120..10 }
                } else {
                    null
                }
                handleBluetoothDisconnected(name, mac, rssi, macMasked)
            }

            ACTION_BATTERY_UPDATED -> {
                val name = intent.getStringExtra(EXTRA_DEVICE_NAME).orEmpty()
                val mac = intent.getStringExtra(EXTRA_DEVICE_MAC).orEmpty()
                val battery = intent.getIntExtra(EXTRA_BATTERY_PCT, -1).takeIf { it in 0..100 }
                if (battery != null) {
                    val match = db.matchBluetoothDevice(name, mac, autoBindMac = true)
                    if (!match.isUnknown) {
                        db.updateBattery(match.device.deviceKey, battery)
                        if (activeDeviceKey == match.device.deviceKey) {
                            activeBatteryPct = battery
                            updateForegroundNotification("${match.device.displayName} · Battery $battery%")
                        }
                        broadcastDataUpdated()
                    }
                }
            }

            ACTION_SYNC_STATE -> syncCurrentlyConnectedAudio()

            ACTION_STOP_MONITOR -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        return START_STICKY
    }

    private fun handleBluetoothConnected(
        deviceName: String,
        deviceMac: String,
        batteryPct: Int?,
        rssiDbm: Int?,
        macMasked: Boolean
    ) {
        val match = db.matchBluetoothDevice(deviceName, deviceMac, autoBindMac = true)
        val device = match.device
        val volumePct = AudioTelemetryEngine.getRealMusicVolumePct(this)

        activeDeviceKey = device.deviceKey
        activeDeviceName = device.displayName
        activeDeviceMac = device.macAddress
        activeConnectionType = AudioLogDb.CONN_BLUETOOTH
        activeIsUnknown = match.isUnknown
        activeMacMasked = macMasked || match.macMaskedByAndroid
        activeBatteryPct = batteryPct ?: device.lastBatteryPct
        activeSessionStartMs = System.currentTimeMillis()
        activeRssiDbm = rssiDbm
        rssiWindow.clear()
        if (rssiDbm != null) {
            rssiWindow.addLast(rssiDbm)
            activeTrend = SignalAnalyzer.TREND_STEADY
        } else {
            activeTrend = SignalAnalyzer.TREND_UNAVAILABLE
        }
        lastObservedVolumePct = volumePct

        db.startRealSession(
            deviceKey = device.deviceKey,
            deviceName = device.displayName,
            deviceMac = device.macAddress,
            connectionType = AudioLogDb.CONN_BLUETOOTH,
            isKnown = !match.isUnknown,
            initialVolumePct = volumePct,
            batteryPct = activeBatteryPct,
            hasMic = false,
            initialRssiDbm = rssiDbm
        )

        startRssiPolling()
        val statusText = if (match.isUnknown) {
            getString(R.string.unknown_device_message)
        } else {
            "${device.displayName} connected"
        }
        updateForegroundNotification(statusText)

        val event = OverlayEvent(
            device = device,
            isConnected = true,
            isUnknown = match.isUnknown,
            batteryPct = activeBatteryPct,
            volumePct = volumePct,
            sessionDurationMs = 0L,
            rssiDbm = rssiDbm,
            proximityTrend = activeTrend,
            disconnectReason = null,
            macMaskedByAndroid = activeMacMasked
        )
        presentConnectionEvent(event)
        broadcastDataUpdated()
    }

    private fun handleBluetoothDisconnected(
        deviceName: String,
        deviceMac: String,
        rssiDbm: Int?,
        macMasked: Boolean
    ) {
        stopRssiPolling()
        val match = db.matchBluetoothDevice(deviceName, deviceMac, autoBindMac = false)
        val device = match.device
        val finalRssi = rssiDbm ?: activeRssiDbm
        val closed = db.endRealSession(
            deviceKey = device.deviceKey,
            deviceMac = device.macAddress,
            finalRssiDbm = finalRssi,
            manualTrigger = false
        )
        val sessionMs = closed?.durationMs
            ?: if (activeSessionStartMs > 0L) {
                (System.currentTimeMillis() - activeSessionStartMs).coerceAtLeast(0L)
            } else {
                0L
            }
        val reason = closed?.disconnectReasonProxy
            ?: SignalAnalyzer.classifyDisconnectReason(finalRssi, 0, manualTrigger = false)

        if (activeDeviceKey == device.deviceKey) {
            activeDeviceKey = null
            activeDeviceName = ""
            activeDeviceMac = ""
            activeIsUnknown = false
            activeMacMasked = false
            activeBatteryPct = null
            activeSessionStartMs = 0L
            activeRssiDbm = null
            activeTrend = SignalAnalyzer.TREND_UNAVAILABLE
            rssiWindow.clear()
        }

        updateForegroundNotification(getString(R.string.notif_idle))

        val event = OverlayEvent(
            device = device,
            isConnected = false,
            isUnknown = match.isUnknown,
            batteryPct = device.lastBatteryPct,
            volumePct = AudioTelemetryEngine.getRealMusicVolumePct(this),
            sessionDurationMs = sessionMs,
            rssiDbm = finalRssi,
            proximityTrend = closed?.proximityTrend ?: SignalAnalyzer.TREND_UNAVAILABLE,
            disconnectReason = reason,
            macMaskedByAndroid = macMasked || match.macMaskedByAndroid
        )
        presentConnectionEvent(event)
        broadcastDataUpdated()
    }

    private fun handleWiredConnected(hasMic: Boolean) {
        val device = db.getDeviceByKey(AudioLogDb.KEY_MAKPOWER) ?: return
        val volumePct = AudioTelemetryEngine.getRealMusicVolumePct(this)
        stopRssiPolling()

        activeDeviceKey = device.deviceKey
        activeDeviceName = device.displayName
        activeDeviceMac = ""
        activeConnectionType = AudioLogDb.CONN_WIRED
        activeIsUnknown = false
        activeMacMasked = false
        activeBatteryPct = null
        activeSessionStartMs = System.currentTimeMillis()
        activeRssiDbm = null
        activeTrend = SignalAnalyzer.WIRED_LABEL
        lastObservedVolumePct = volumePct

        db.startRealSession(
            deviceKey = device.deviceKey,
            deviceName = device.displayName,
            deviceMac = "",
            connectionType = AudioLogDb.CONN_WIRED,
            isKnown = true,
            initialVolumePct = volumePct,
            batteryPct = null,
            hasMic = hasMic,
            initialRssiDbm = null
        )

        updateForegroundNotification("${device.displayName} plugged in")

        val event = OverlayEvent(
            device = device,
            isConnected = true,
            isUnknown = false,
            batteryPct = null,
            volumePct = volumePct,
            sessionDurationMs = 0L,
            rssiDbm = null,
            proximityTrend = SignalAnalyzer.WIRED_LABEL,
            disconnectReason = null
        )
        presentConnectionEvent(event)
        broadcastDataUpdated()
    }

    private fun handleWiredDisconnected() {
        val device = db.getDeviceByKey(AudioLogDb.KEY_MAKPOWER) ?: return
        val closed = db.endRealSession(
            deviceKey = device.deviceKey,
            deviceMac = "",
            finalRssiDbm = null,
            manualTrigger = true
        )
        val sessionMs = closed?.durationMs
            ?: if (activeSessionStartMs > 0L) {
                (System.currentTimeMillis() - activeSessionStartMs).coerceAtLeast(0L)
            } else {
                0L
            }

        if (activeDeviceKey == device.deviceKey) {
            activeDeviceKey = null
            activeDeviceName = ""
            activeSessionStartMs = 0L
        }

        updateForegroundNotification(getString(R.string.notif_idle))

        val event = OverlayEvent(
            device = device,
            isConnected = false,
            isUnknown = false,
            batteryPct = null,
            volumePct = AudioTelemetryEngine.getRealMusicVolumePct(this),
            sessionDurationMs = sessionMs,
            rssiDbm = null,
            proximityTrend = SignalAnalyzer.WIRED_LABEL,
            disconnectReason = SignalAnalyzer.REASON_MANUAL_DISCONNECT
        )
        presentConnectionEvent(event)
        broadcastDataUpdated()
    }

    private fun presentConnectionEvent(event: OverlayEvent) {
        _overlayEventFlow.value = event
        if (Settings.canDrawOverlays(this)) {
            overlayController.show(event)
        } else {
            postFallbackEventNotification(event)
        }
    }

    private fun postFallbackEventNotification(event: OverlayEvent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            EVENT_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when {
            event.isUnknown -> getString(R.string.unknown_device_message)
            event.isConnected -> "${event.device.displayName} connected"
            else -> "${event.device.displayName} disconnected"
        }
        val body = if (event.isConnected) {
            val batteryPart = when {
                event.device.connectionType == AudioLogDb.CONN_WIRED -> "Wired"
                event.batteryPct != null -> "Battery ${event.batteryPct}%"
                else -> "Battery N/A"
            }
            "$batteryPart · Volume ${event.volumePct}%"
        } else {
            "Session ${AudioLogDb.formatDuration(event.sessionDurationMs)} · ${SignalAnalyzer.formatDropReasonLabel(event.disconnectReason)}"
        }

        val notification = NotificationCompat.Builder(this, EVENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_audio)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching {
            notificationManager.notify(EVENT_NOTIFICATION_ID, notification)
        }
    }

    private fun startRssiPolling() {
        handler.removeCallbacks(rssiPollRunnable)
        handler.postDelayed(rssiPollRunnable, RSSI_POLL_INTERVAL_MS)
    }

    private fun stopRssiPolling() {
        handler.removeCallbacks(rssiPollRunnable)
    }

    private fun pollConnectedBluetoothRssi(deviceKey: String) {
        if (!hasBluetoothConnectPermission()) return
        val adapter = AudioTelemetryEngine.getBluetoothAdapter(this) ?: return
        val btDevice = findActiveBluetoothDevice(adapter) ?: return
        val rssi = SignalAnalyzer.tryReadDeviceRssi(btDevice) ?: return

        rssiWindow.addLast(rssi)
        while (rssiWindow.size > RSSI_TREND_WINDOW_SIZE) {
            rssiWindow.removeFirst()
        }
        val trend = SignalAnalyzer.computeProximityTrend(rssiWindow.toList())
        activeRssiDbm = rssi
        activeTrend = trend
        db.recordRssiSample(deviceKey, rssi, trend)
        broadcastDataUpdated()
    }

    private fun findActiveBluetoothDevice(adapter: BluetoothAdapter): BluetoothDevice? {
        return runCatching {
            val bonded = adapter.bondedDevices ?: return null
            bonded.firstOrNull { d ->
                val rawMac = runCatching { d.address.orEmpty() }.getOrDefault("")
                if (activeDeviceMac.isNotEmpty() && !AudioTelemetryEngine.isMaskedMacAddress(rawMac)) {
                    rawMac.equals(activeDeviceMac, ignoreCase = true)
                } else {
                    val name = runCatching { d.name.orEmpty() }.getOrDefault("")
                    name.isNotEmpty() && name.equals(activeDeviceName, ignoreCase = true)
                }
            }
        }.getOrNull()
    }

    private fun syncCurrentlyConnectedAudio() {
        val wiredOn = runCatching {
            @Suppress("DEPRECATION")
            audioManager.isWiredHeadsetOn
        }.getOrDefault(false)
        if (wiredOn && activeDeviceKey == null) {
            handleWiredConnected(hasMic = false)
            return
        }

        if (!hasBluetoothConnectPermission()) return
        val adapter = AudioTelemetryEngine.getBluetoothAdapter(this) ?: return
        runCatching {
            adapter.getProfileProxy(
                this,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                        val connected = runCatching { proxy.connectedDevices }.getOrNull().orEmpty()
                        if (connected.isNotEmpty() && activeDeviceKey == null) {
                            val d = connected.first()
                            val safeName = runCatching { d.name.orEmpty() }.getOrDefault("")
                            val safeMac = runCatching { d.address.orEmpty() }.getOrDefault("")
                            val battery = runCatching {
                                val m = d.javaClass.getMethod("getBatteryLevel")
                                (m.invoke(d) as? Int)?.takeIf { it in 0..100 }
                            }.getOrNull()
                            val rssi = SignalAnalyzer.tryReadDeviceRssi(d)
                            handleBluetoothConnected(
                                deviceName = safeName,
                                deviceMac = safeMac,
                                batteryPct = battery,
                                rssiDbm = rssi,
                                macMasked = AudioTelemetryEngine.isMaskedMacAddress(safeMac)
                            )
                        }
                        adapter.closeProfileProxy(profile, proxy)
                    }

                    override fun onServiceDisconnected(profile: Int) = Unit
                },
                BluetoothProfile.A2DP
            )
        }
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun registerWiredReceiver() {
        if (wiredReceiverRegistered) return
        val filter = IntentFilter(Intent.ACTION_HEADSET_PLUG)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(wiredReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(wiredReceiver, filter)
        }
        wiredReceiverRegistered = true
    }

    private fun registerBtStateReceiver() {
        if (btAdapterReceiverRegistered) return
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(btStateReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(btStateReceiver, filter)
        }
        btAdapterReceiverRegistered = true
    }

    private fun registerVolumeObserver() {
        if (volumeObserverRegistered) return
        contentResolver.registerContentObserver(
            Settings.System.CONTENT_URI,
            true,
            volumeObserver
        )
        volumeObserverRegistered = true
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val monitorChannel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_description)
                setShowBadge(false)
            }
            val eventChannel = NotificationChannel(
                EVENT_CHANNEL_ID,
                "Connection Pop-Ups",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Instant connect and disconnect alerts when screen overlay is turned off."
            }
            notificationManager.createNotificationChannel(monitorChannel)
            notificationManager.createNotificationChannel(eventChannel)
        }
    }

    private fun startForegroundSafely(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildForegroundNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_audio)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateForegroundNotification(contentText: String) {
        runCatching {
            notificationManager.notify(NOTIFICATION_ID, buildForegroundNotification(contentText))
        }
    }

    private fun currentStatusText(): String {
        val name = activeDeviceName
        return if (name.isNotBlank()) "$name connected" else getString(R.string.notif_idle)
    }

    private fun broadcastDataUpdated() {
        _dataVersion.value = _dataVersion.value + 1L
        _activeDeviceKeyFlow.value = activeDeviceKey
    }

    override fun onDestroy() {
        stopRssiPolling()
        overlayController.dismiss()
        if (wiredReceiverRegistered) {
            runCatching { unregisterReceiver(wiredReceiver) }
            wiredReceiverRegistered = false
        }
        if (btAdapterReceiverRegistered) {
            runCatching { unregisterReceiver(btStateReceiver) }
            btAdapterReceiverRegistered = false
        }
        if (volumeObserverRegistered) {
            runCatching { contentResolver.unregisterContentObserver(volumeObserver) }
            volumeObserverRegistered = false
        }
        isServiceRunning = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "joybeat_monitor_channel"
        const val EVENT_CHANNEL_ID = "joybeat_event_channel"
        const val NOTIFICATION_ID = 4101
        const val EVENT_NOTIFICATION_ID = 4102

        const val RSSI_POLL_INTERVAL_MS = 8000L
        const val RSSI_TREND_WINDOW_SIZE = 4

        const val ACTION_BT_CONNECTED = "com.joybeat.app.ACTION_BT_CONNECTED"
        const val ACTION_BT_DISCONNECTED = "com.joybeat.app.ACTION_BT_DISCONNECTED"
        const val ACTION_BATTERY_UPDATED = "com.joybeat.app.ACTION_BATTERY_UPDATED"
        const val ACTION_SYNC_STATE = "com.joybeat.app.ACTION_SYNC_STATE"
        const val ACTION_STOP_MONITOR = "com.joybeat.app.ACTION_STOP_MONITOR"

        const val EXTRA_DEVICE_NAME = "extra_device_name"
        const val EXTRA_DEVICE_MAC = "extra_device_mac"
        const val EXTRA_MAC_MASKED = "extra_mac_masked"
        const val EXTRA_BATTERY_PCT = "extra_battery_pct"
        const val EXTRA_RSSI_DBM = "extra_rssi_dbm"

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        private val _overlayEventFlow = MutableStateFlow<OverlayEvent?>(null)
        val overlayEventFlow: StateFlow<OverlayEvent?> = _overlayEventFlow.asStateFlow()

        private val _dataVersion = MutableStateFlow(0L)
        val dataVersion: StateFlow<Long> = _dataVersion.asStateFlow()

        private val _activeDeviceKeyFlow = MutableStateFlow<String?>(null)
        val activeDeviceKeyFlow: StateFlow<String?> = _activeDeviceKeyFlow.asStateFlow()

        fun clearOverlayEvent() {
            _overlayEventFlow.value = null
        }
    }
}
