package com.joybeat.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DeviceConfig(
    val deviceKey: String,
    val displayName: String,
    val subtitle: String,
    val macAddress: String,
    val connectionType: String,
    val drawableResId: Int,
    val drawableFileName: String,
    val lastBatteryPct: Int? = null,
    val lastHasMic: Boolean = false
)

data class DeviceMatchResult(
    val device: DeviceConfig,
    val isUnknown: Boolean,
    val autoBoundMac: Boolean,
    val macMaskedByAndroid: Boolean
)

data class SessionLog(
    val id: Long,
    val deviceKey: String,
    val deviceName: String,
    val deviceMac: String,
    val connectionType: String,
    val isKnown: Boolean,
    val startMs: Long,
    val endMs: Long?,
    val durationMs: Long,
    val disconnectCount: Int,
    val avgVolumePct: Int,
    val maxVolumePct: Int,
    val batteryPct: Int?,
    val hasMic: Boolean,
    val minRssiDbm: Int?,
    val avgRssiDbm: Int?,
    val maxRssiDbm: Int?,
    val lastRssiDbm: Int?,
    val weakSignalEvents: Int,
    val proximityTrend: String,
    val disconnectReasonProxy: String
)

data class DeviceAggregate(
    val deviceKey: String,
    val connectCount: Int,
    val dropCount: Int,
    val sessionCount: Int,
    val firstSessionDurationMs: Long,
    val last24hDurationMs: Long,
    val todayDurationMs: Long,
    val totalDurationMs: Long,
    val avgVolumePct: Int,
    val maxVolumePct: Int,
    val lastRssiDbm: Int?,
    val avgRssiDbm: Int?,
    val lastProximityTrend: String,
    val rangeDrops: Int,
    val suddenDrops: Int,
    val manualDisconnects: Int
)

data class DashboardSnapshot(
    val devices: List<DeviceConfig>,
    val aggregates: Map<String, DeviceAggregate>,
    val logs: List<SessionLog>,
    val hourlyMinutes24h: List<Int>,
    val hourlyByDevice24h: Map<String, List<Int>>,
    val total24hDurationMs: Long,
    val totalConnects: Int,
    val totalDrops: Int,
    val mostUsedName: String?,
    val mostUsedDurationMs: Long,
    val lastRssiDbm: Int?,
    val lastProximityTrend: String,
    val unknownAlertCount: Int,
    val activeDeviceKey: String?,
    val activeVolumePct: Int
)

class AudioLogDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_DEVICES (
                device_key TEXT PRIMARY KEY,
                display_name TEXT NOT NULL,
                mac_address TEXT NOT NULL DEFAULT '',
                connection_type TEXT NOT NULL,
                drawable_file TEXT NOT NULL,
                last_battery_pct INTEGER,
                last_has_mic INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE $TABLE_SESSIONS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                device_key TEXT NOT NULL,
                device_name TEXT NOT NULL,
                device_mac TEXT NOT NULL DEFAULT '',
                connection_type TEXT NOT NULL,
                is_known INTEGER NOT NULL DEFAULT 1,
                start_ms INTEGER NOT NULL,
                end_ms INTEGER,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                disconnect_count INTEGER NOT NULL DEFAULT 0,
                avg_volume_pct INTEGER NOT NULL DEFAULT 0,
                max_volume_pct INTEGER NOT NULL DEFAULT 0,
                volume_sum INTEGER NOT NULL DEFAULT 0,
                volume_samples INTEGER NOT NULL DEFAULT 0,
                battery_pct INTEGER,
                has_mic INTEGER NOT NULL DEFAULT 0,
                min_rssi_dbm INTEGER,
                avg_rssi_dbm INTEGER,
                max_rssi_dbm INTEGER,
                last_rssi_dbm INTEGER,
                rssi_sum INTEGER NOT NULL DEFAULT 0,
                rssi_samples INTEGER NOT NULL DEFAULT 0,
                weak_signal_events INTEGER NOT NULL DEFAULT 0,
                proximity_trend TEXT NOT NULL DEFAULT '${SignalAnalyzer.TREND_UNAVAILABLE}',
                disconnect_reason_proxy TEXT NOT NULL DEFAULT '${SignalAnalyzer.REASON_UNKNOWN}',
                day_key TEXT NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX idx_sessions_device_day ON $TABLE_SESSIONS(device_key, day_key)")
        db.execSQL("CREATE INDEX idx_sessions_end_ms ON $TABLE_SESSIONS(end_ms)")
        seedKnownDevices(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 4) {
            runCatching {
                db.execSQL("ALTER TABLE $TABLE_SESSIONS ADD COLUMN is_known INTEGER NOT NULL DEFAULT 1")
            }
            runCatching {
                db.execSQL(
                    "ALTER TABLE $TABLE_SESSIONS ADD COLUMN proximity_trend TEXT NOT NULL DEFAULT '${SignalAnalyzer.TREND_UNAVAILABLE}'"
                )
            }
            runCatching {
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_sessions_end_ms ON $TABLE_SESSIONS(end_ms)")
            }
            val cv = ContentValues().apply { put("drawable_file", "ic_device_makpower_premium.xml") }
            db.update(TABLE_DEVICES, cv, "device_key = ?", arrayOf(KEY_MAKPOWER))
        }
        if (oldVersion < 5) {
            val budsCv = ContentValues().apply { put("display_name", DISPLAY_NAME_ONEPLUS_BUDS) }
            db.update(TABLE_DEVICES, budsCv, "device_key = ?", arrayOf(KEY_NORD_BUDS))
        }
        seedKnownDevices(db)
    }

    private fun seedKnownDevices(db: SQLiteDatabase) {
        val entries = listOf(
            arrayOf(KEY_ZEB_THUNDER, DISPLAY_NAME_ZEB_THUNDER, CONN_BLUETOOTH, "ic_device_zeb_thunder.png"),
            arrayOf(KEY_NORD_BUDS, DISPLAY_NAME_ONEPLUS_BUDS, CONN_BLUETOOTH, "ic_device_nord_buds.png"),
            arrayOf(KEY_MAKPOWER, DISPLAY_NAME_MAKPOWER, CONN_WIRED, "ic_device_makpower_premium.xml")
        )
        for (e in entries) {
            val cv = ContentValues().apply {
                put("device_key", e[0])
                put("display_name", e[1])
                put("mac_address", "")
                put("connection_type", e[2])
                put("drawable_file", e[3])
                putNull("last_battery_pct")
                put("last_has_mic", 0)
            }
            db.insertWithOnConflict(TABLE_DEVICES, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    fun purgeExpiredSessions(nowMs: Long = System.currentTimeMillis()): Int {
        val cutoffMs = nowMs - RETENTION_WINDOW_MS
        return writableDatabase.delete(
            TABLE_SESSIONS,
            "end_ms IS NOT NULL AND end_ms < ?",
            arrayOf(cutoffMs.toString())
        )
    }

    fun finalizeOrphanedSessions(excludeDeviceKey: String? = null): Int {
        val db = writableDatabase
        val query = if (excludeDeviceKey != null) {
            "SELECT id, start_ms FROM $TABLE_SESSIONS WHERE end_ms IS NULL AND device_key != ?"
        } else {
            "SELECT id, start_ms FROM $TABLE_SESSIONS WHERE end_ms IS NULL"
        }
        val args = if (excludeDeviceKey != null) arrayOf(excludeDeviceKey) else null
        var closedCount = 0

        db.rawQuery(query, args).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val startMs = c.getLong(1)
                val cv = ContentValues().apply {
                    put("end_ms", startMs)
                    put("duration_ms", 0L)
                    put("disconnect_count", 0)
                    put("disconnect_reason_proxy", SignalAnalyzer.REASON_INTERRUPTED)
                }
                closedCount += db.update(TABLE_SESSIONS, cv, "id = ?", arrayOf(id.toString()))
            }
        }
        return closedCount
    }

    fun getKnownDevices(): List<DeviceConfig> {
        val result = mutableListOf<DeviceConfig>()
        readableDatabase.rawQuery(
            """
            SELECT device_key, display_name, mac_address,
                   connection_type, drawable_file, last_battery_pct, last_has_mic
            FROM $TABLE_DEVICES
            ORDER BY rowid ASC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0)
                val battery = if (c.isNull(5)) null else c.getInt(5).takeIf { it in 0..100 }
                result.add(
                    DeviceConfig(
                        deviceKey = key,
                        displayName = c.getString(1),
                        subtitle = subtitleForKey(key),
                        macAddress = c.getString(2),
                        connectionType = c.getString(3),
                        drawableResId = drawableForKey(key),
                        drawableFileName = c.getString(4),
                        lastBatteryPct = battery,
                        lastHasMic = c.getInt(6) == 1
                    )
                )
            }
        }
        return result
    }

    fun getDeviceByKey(deviceKey: String): DeviceConfig? {
        return getKnownDevices().firstOrNull { it.deviceKey == deviceKey }
    }

    /**
     * Internal-only device recognition (MAC/IDs are never exposed in UI):
     * 1) If a valid non-masked MAC/ID is provided and matches a previously saved MAC, resolve immediately
     *    so renamed devices continue to be recognized on subsequent connect/disconnect events.
     * 2) Otherwise match by current device name/alias ("Buds 3 Pro" -> OnePlus Buds Pro 3,
     *    "Zeb-Thunder" -> Zebronics Zeb-Thunder) and persist valid non-masked MAC/IDs internally.
     */
    fun matchBluetoothDevice(
        deviceName: String?,
        macAddress: String?,
        autoBindMac: Boolean = true
    ): DeviceMatchResult {
        val knownBt = getKnownDevices().filter { it.connectionType == CONN_BLUETOOTH }
        val rawName = deviceName?.trim().orEmpty()
        val normalizedName = rawName.lowercase(Locale.US)
        val macMasked = AudioTelemetryEngine.isMaskedMacAddress(macAddress)
        val normalizedMac = if (macMasked) "" else macAddress?.trim()?.uppercase(Locale.US).orEmpty()

        // Step 1: Saved valid MAC/ID lookup (survives device renaming)
        var matched: DeviceConfig? = if (normalizedMac.isNotEmpty()) {
            knownBt.firstOrNull {
                val savedMac = it.macAddress.trim().uppercase(Locale.US)
                savedMac.isNotEmpty() &&
                    !AudioTelemetryEngine.isMaskedMacAddress(savedMac) &&
                    savedMac == normalizedMac
            }
        } else {
            null
        }

        // Step 2: Current name/alias lookup (initial bind or when Android masks MAC)
        if (matched == null && normalizedName.isNotEmpty()) {
            matched = matchByAlias(knownBt, normalizedName)
        }

        // Persist valid non-masked MAC/ID internally when matched by name and not yet bound
        var didAutoBind = false
        if (matched != null && autoBindMac && normalizedMac.isNotEmpty()) {
            val existingMac = matched.macAddress.trim().uppercase(Locale.US)
            if (existingMac.isEmpty() || AudioTelemetryEngine.isMaskedMacAddress(existingMac)) {
                val cv = ContentValues().apply { put("mac_address", normalizedMac) }
                writableDatabase.update(TABLE_DEVICES, cv, "device_key = ?", arrayOf(matched.deviceKey))
                matched = matched.copy(macAddress = normalizedMac)
                didAutoBind = true
            }
        }

        if (matched != null) {
            return DeviceMatchResult(
                device = matched,
                isUnknown = false,
                autoBoundMac = didAutoBind,
                macMaskedByAndroid = macMasked
            )
        }

        val unknownConfig = DeviceConfig(
            deviceKey = KEY_UNKNOWN,
            displayName = rawName.ifEmpty { "Unknown Bluetooth device" },
            subtitle = "Unrecognized audio accessory",
            macAddress = normalizedMac,
            connectionType = CONN_BLUETOOTH,
            drawableResId = R.drawable.ic_device_unknown_animated,
            drawableFileName = "ic_device_unknown_animated.xml",
            lastBatteryPct = null,
            lastHasMic = false
        )
        return DeviceMatchResult(
            device = unknownConfig,
            isUnknown = true,
            autoBoundMac = false,
            macMaskedByAndroid = macMasked
        )
    }

    private fun matchByAlias(
        knownBt: List<DeviceConfig>,
        normalizedName: String
    ): DeviceConfig? {
        return when {
            normalizedName.contains("buds 3 pro") ||
                normalizedName.contains("buds pro 3") ||
                normalizedName.contains("nord buds 3r") ||
                normalizedName.contains("nord buds") ||
                normalizedName.contains("oneplus") ->
                knownBt.firstOrNull { it.deviceKey == KEY_NORD_BUDS }

            normalizedName.contains("zeb-thunder") ||
                normalizedName.contains("zeb thunder") ||
                normalizedName.contains("zebronics") ||
                normalizedName.contains("thunder") ->
                knownBt.firstOrNull { it.deviceKey == KEY_ZEB_THUNDER }

            else ->
                knownBt.firstOrNull { normalizedName.contains(it.displayName.lowercase(Locale.US)) }
        }
    }

    fun updateBattery(deviceKey: String, batteryPct: Int?) {
        if (deviceKey == KEY_UNKNOWN) return
        val cv = ContentValues().apply {
            if (batteryPct != null && batteryPct in 0..100) {
                put("last_battery_pct", batteryPct)
            } else {
                putNull("last_battery_pct")
            }
        }
        writableDatabase.update(TABLE_DEVICES, cv, "device_key = ?", arrayOf(deviceKey))
    }

    fun startRealSession(
        deviceKey: String,
        deviceName: String,
        deviceMac: String,
        connectionType: String,
        isKnown: Boolean,
        initialVolumePct: Int,
        batteryPct: Int?,
        hasMic: Boolean,
        initialRssiDbm: Int?
    ): Long {
        val nowMs = System.currentTimeMillis()
        closeOpenSessions(deviceKey, deviceMac, nowMs, null, manualTrigger = false)

        val safeMac = if (AudioTelemetryEngine.isMaskedMacAddress(deviceMac)) {
            ""
        } else {
            deviceMac.uppercase(Locale.US)
        }
        val weakEvent =
            if (initialRssiDbm != null && initialRssiDbm <= SignalAnalyzer.WEAK_MAX_DBM) 1 else 0
        val initTrend = when {
            connectionType == CONN_WIRED -> SignalAnalyzer.WIRED_LABEL
            initialRssiDbm != null -> SignalAnalyzer.TREND_STEADY
            else -> SignalAnalyzer.TREND_UNAVAILABLE
        }

        val cv = ContentValues().apply {
            put("device_key", deviceKey)
            put("device_name", deviceName)
            put("device_mac", safeMac)
            put("connection_type", connectionType)
            put("is_known", if (isKnown) 1 else 0)
            put("start_ms", nowMs)
            putNull("end_ms")
            put("duration_ms", 0L)
            put("disconnect_count", 0)
            put("avg_volume_pct", initialVolumePct)
            put("max_volume_pct", initialVolumePct)
            put("volume_sum", initialVolumePct.toLong())
            put("volume_samples", 1L)
            if (batteryPct != null && batteryPct in 0..100) {
                put("battery_pct", batteryPct)
            } else {
                putNull("battery_pct")
            }
            put("has_mic", if (hasMic) 1 else 0)
            if (initialRssiDbm != null) {
                put("min_rssi_dbm", initialRssiDbm)
                put("avg_rssi_dbm", initialRssiDbm)
                put("max_rssi_dbm", initialRssiDbm)
                put("last_rssi_dbm", initialRssiDbm)
                put("rssi_sum", initialRssiDbm.toLong())
                put("rssi_samples", 1L)
            } else {
                putNull("min_rssi_dbm")
                putNull("avg_rssi_dbm")
                putNull("max_rssi_dbm")
                putNull("last_rssi_dbm")
                put("rssi_sum", 0L)
                put("rssi_samples", 0L)
            }
            put("weak_signal_events", weakEvent)
            put("proximity_trend", initTrend)
            put("disconnect_reason_proxy", SignalAnalyzer.REASON_UNKNOWN)
            put("day_key", dayKeyFor(nowMs))
        }

        if (isKnown && deviceKey != KEY_UNKNOWN) {
            val devCv = ContentValues().apply {
                if (batteryPct != null && batteryPct in 0..100) {
                    put("last_battery_pct", batteryPct)
                }
                put("last_has_mic", if (hasMic) 1 else 0)
            }
            writableDatabase.update(TABLE_DEVICES, devCv, "device_key = ?", arrayOf(deviceKey))
        }

        return writableDatabase.insert(TABLE_SESSIONS, null, cv)
    }

    fun recordVolumeSnapshot(deviceKey: String, volumePct: Int) {
        val db = writableDatabase
        db.rawQuery(
            """
            SELECT id, volume_sum, volume_samples, max_volume_pct
            FROM $TABLE_SESSIONS
            WHERE device_key = ? AND end_ms IS NULL
            ORDER BY id DESC LIMIT 1
            """.trimIndent(),
            arrayOf(deviceKey)
        ).use { c ->
            if (c.moveToFirst()) {
                val id = c.getLong(0)
                val newSum = c.getLong(1) + volumePct
                val newSamples = c.getLong(2) + 1L
                val newAvg = (newSum / newSamples).toInt()
                val newMax = maxOf(c.getInt(3), volumePct)
                val cv = ContentValues().apply {
                    put("volume_sum", newSum)
                    put("volume_samples", newSamples)
                    put("avg_volume_pct", newAvg)
                    put("max_volume_pct", newMax)
                }
                db.update(TABLE_SESSIONS, cv, "id = ?", arrayOf(id.toString()))
            }
        }
    }

    fun recordRssiSample(deviceKey: String, rssiDbm: Int, proximityTrend: String) {
        val db = writableDatabase
        db.rawQuery(
            """
            SELECT id, min_rssi_dbm, max_rssi_dbm, rssi_sum, rssi_samples, weak_signal_events
            FROM $TABLE_SESSIONS
            WHERE device_key = ? AND end_ms IS NULL
            ORDER BY id DESC LIMIT 1
            """.trimIndent(),
            arrayOf(deviceKey)
        ).use { c ->
            if (c.moveToFirst()) {
                val id = c.getLong(0)
                val prevSamples = c.getLong(4)
                val prevMin = if (c.isNull(1) || prevSamples == 0L) rssiDbm else c.getInt(1)
                val prevMax = if (c.isNull(2) || prevSamples == 0L) rssiDbm else c.getInt(2)
                val newSum = c.getLong(3) + rssiDbm
                val newSamples = prevSamples + 1L
                val newAvg = (newSum / newSamples).toInt()
                val newWeak = c.getInt(5) + if (rssiDbm <= SignalAnalyzer.WEAK_MAX_DBM) 1 else 0

                val cv = ContentValues().apply {
                    put("min_rssi_dbm", minOf(prevMin, rssiDbm))
                    put("avg_rssi_dbm", newAvg)
                    put("max_rssi_dbm", maxOf(prevMax, rssiDbm))
                    put("last_rssi_dbm", rssiDbm)
                    put("rssi_sum", newSum)
                    put("rssi_samples", newSamples)
                    put("weak_signal_events", newWeak)
                    put("proximity_trend", proximityTrend)
                }
                db.update(TABLE_SESSIONS, cv, "id = ?", arrayOf(id.toString()))
            }
        }
    }

    fun endRealSession(
        deviceKey: String,
        deviceMac: String,
        finalRssiDbm: Int?,
        manualTrigger: Boolean = false
    ): SessionLog? {
        val nowMs = System.currentTimeMillis()
        closeOpenSessions(deviceKey, deviceMac, nowMs, finalRssiDbm, manualTrigger)
        val latest = getRecentLogs(10).firstOrNull {
            it.deviceKey == deviceKey &&
                (deviceMac.isEmpty() ||
                    AudioTelemetryEngine.isMaskedMacAddress(deviceMac) ||
                    it.deviceMac.equals(deviceMac, ignoreCase = true))
        }
        purgeExpiredSessions(nowMs)
        return latest
    }

    private fun closeOpenSessions(
        deviceKey: String,
        deviceMac: String,
        nowMs: Long,
        finalRssiDbm: Int?,
        manualTrigger: Boolean
    ) {
        val db = writableDatabase
        val safeMac = if (AudioTelemetryEngine.isMaskedMacAddress(deviceMac)) {
            ""
        } else {
            deviceMac.uppercase(Locale.US)
        }
        val query = if (deviceKey == KEY_UNKNOWN && safeMac.isNotEmpty()) {
            "SELECT id, start_ms, last_rssi_dbm, weak_signal_events FROM $TABLE_SESSIONS WHERE device_key = ? AND device_mac = ? AND end_ms IS NULL"
        } else {
            "SELECT id, start_ms, last_rssi_dbm, weak_signal_events FROM $TABLE_SESSIONS WHERE device_key = ? AND end_ms IS NULL"
        }
        val args = if (deviceKey == KEY_UNKNOWN && safeMac.isNotEmpty()) {
            arrayOf(deviceKey, safeMac)
        } else {
            arrayOf(deviceKey)
        }

        db.rawQuery(query, args).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val startMs = c.getLong(1)
                val lastRssi = finalRssiDbm ?: if (c.isNull(2)) null else c.getInt(2)
                val weakEvents = c.getInt(3)
                val reason = SignalAnalyzer.classifyDisconnectReason(
                    lastRssiDbm = lastRssi,
                    weakSignalEvents = weakEvents,
                    manualTrigger = manualTrigger
                )
                val durationMs = (nowMs - startMs).coerceAtLeast(0L)

                val cv = ContentValues().apply {
                    put("end_ms", nowMs)
                    put("duration_ms", durationMs)
                    put("disconnect_count", 1)
                    if (lastRssi != null) put("last_rssi_dbm", lastRssi)
                    put("disconnect_reason_proxy", reason)
                }
                db.update(TABLE_SESSIONS, cv, "id = ?", arrayOf(id.toString()))
            }
        }
    }

    fun getDeviceAggregate(deviceKey: String, nowMs: Long = System.currentTimeMillis()): DeviceAggregate {
        val today = dayKeyFor(nowMs)
        val cutoff24h = nowMs - DAY_MS
        var connects = 0
        var drops = 0
        var sessions = 0
        var firstSessionMs = 0L
        var last24hMs = 0L
        var todayMs = 0L
        var totalMs = 0L
        var volSum = 0L
        var volCount = 0L
        var maxVol = 0
        var lastRssi: Int? = null
        var lastTrend = SignalAnalyzer.TREND_UNAVAILABLE
        var rssiSum = 0L
        var rssiCount = 0L
        var rangeDrops = 0
        var suddenDrops = 0
        var manualDisconnects = 0

        readableDatabase.rawQuery(
            """
            SELECT start_ms, end_ms, duration_ms, disconnect_count, avg_volume_pct, max_volume_pct,
                   last_rssi_dbm, avg_rssi_dbm, proximity_trend, disconnect_reason_proxy, day_key
            FROM $TABLE_SESSIONS
            WHERE device_key = ?
            ORDER BY start_ms DESC
            """.trimIndent(),
            arrayOf(deviceKey)
        ).use { c ->
            while (c.moveToNext()) {
                val startMs = c.getLong(0)
                val endMs = if (c.isNull(1)) null else c.getLong(1)
                val duration = if (endMs == null) (nowMs - startMs).coerceAtLeast(0L) else c.getLong(2)

                connects++
                sessions++
                firstSessionMs = duration
                totalMs += duration
                if (startMs >= cutoff24h || (endMs ?: nowMs) >= cutoff24h) {
                    last24hMs += duration
                }
                if (c.getString(10) == today) todayMs += duration

                val disc = c.getInt(3)
                drops += disc
                val avgV = c.getInt(4)
                val maxV = c.getInt(5)
                if (avgV > 0) {
                    volSum += avgV
                    volCount++
                }
                if (maxV > maxVol) maxVol = maxV
                if (lastRssi == null && !c.isNull(6)) {
                    lastRssi = c.getInt(6)
                    lastTrend = c.getString(8) ?: SignalAnalyzer.TREND_UNAVAILABLE
                }
                if (!c.isNull(7)) {
                    rssiSum += c.getInt(7)
                    rssiCount++
                }
                when (c.getString(9)) {
                    SignalAnalyzer.REASON_RANGE_DROP -> rangeDrops++
                    SignalAnalyzer.REASON_SUDDEN_DROP -> suddenDrops++
                    SignalAnalyzer.REASON_MANUAL_DISCONNECT -> manualDisconnects++
                }
            }
        }

        return DeviceAggregate(
            deviceKey = deviceKey,
            connectCount = connects,
            dropCount = drops,
            sessionCount = sessions,
            firstSessionDurationMs = firstSessionMs,
            last24hDurationMs = last24hMs,
            todayDurationMs = todayMs,
            totalDurationMs = totalMs,
            avgVolumePct = if (volCount > 0) (volSum / volCount).toInt() else 0,
            maxVolumePct = maxVol,
            lastRssiDbm = lastRssi,
            avgRssiDbm = if (rssiCount > 0) (rssiSum / rssiCount).toInt() else null,
            lastProximityTrend = lastTrend,
            rangeDrops = rangeDrops,
            suddenDrops = suddenDrops,
            manualDisconnects = manualDisconnects
        )
    }

    fun buildDashboardSnapshot(
        context: Context,
        activeDeviceKey: String?,
        nowMs: Long = System.currentTimeMillis()
    ): DashboardSnapshot {
        val devices = getKnownDevices()
        val aggregates = devices.associate { it.deviceKey to getDeviceAggregate(it.deviceKey, nowMs) }
        val logs = getRecentLogs(60)
        val cutoff24h = nowMs - DAY_MS
        val hourly = IntArray(24)
        val hourlyByDevice = mapOf(
            KEY_ZEB_THUNDER to IntArray(24),
            KEY_NORD_BUDS to IntArray(24),
            KEY_MAKPOWER to IntArray(24)
        )

        var total24h = 0L
        var totalConnects = 0
        var totalDrops = 0
        var unknownAlerts = 0
        var lastRssi: Int? = null
        var lastTrend = SignalAnalyzer.TREND_UNAVAILABLE

        val cal = Calendar.getInstance()
        for (log in logs) {
            if (!log.isKnown || log.deviceKey == KEY_UNKNOWN) {
                unknownAlerts++
                continue
            }
            totalConnects++
            totalDrops += log.disconnectCount
            if (lastRssi == null && log.lastRssiDbm != null) {
                lastRssi = log.lastRssiDbm
                lastTrend = log.proximityTrend
            }
            if (log.startMs >= cutoff24h || (log.endMs ?: nowMs) >= cutoff24h) {
                total24h += log.durationMs
                cal.timeInMillis = log.startMs
                val hourIdx = cal.get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)
                val minutes = ((log.durationMs / 60000L).toInt()).coerceAtLeast(if (log.durationMs > 0L) 1 else 0)
                hourly[hourIdx] = (hourly[hourIdx] + minutes).coerceAtMost(60)
                hourlyByDevice[log.deviceKey]?.let { arr ->
                    arr[hourIdx] = (arr[hourIdx] + minutes).coerceAtMost(60)
                }
            }
        }

        val mostUsed = devices
            .mapNotNull { d ->
                val total = aggregates[d.deviceKey]?.totalDurationMs ?: 0L
                if (total > 0L) Pair(d.displayName, total) else null
            }
            .maxByOrNull { it.second }

        return DashboardSnapshot(
            devices = devices,
            aggregates = aggregates,
            logs = logs,
            hourlyMinutes24h = hourly.toList(),
            hourlyByDevice24h = hourlyByDevice.mapValues { it.value.toList() },
            total24hDurationMs = total24h,
            totalConnects = totalConnects,
            totalDrops = totalDrops,
            mostUsedName = mostUsed?.first,
            mostUsedDurationMs = mostUsed?.second ?: 0L,
            lastRssiDbm = lastRssi,
            lastProximityTrend = lastTrend,
            unknownAlertCount = unknownAlerts,
            activeDeviceKey = activeDeviceKey,
            activeVolumePct = AudioTelemetryEngine.getRealMusicVolumePct(context)
        )
    }

    fun getRecentLogs(limit: Int = 60): List<SessionLog> {
        val nowMs = System.currentTimeMillis()
        val list = mutableListOf<SessionLog>()
        val sql = """
            SELECT s.id, s.device_key, COALESCE(d.display_name, s.device_name), s.device_mac,
                   s.connection_type, s.is_known, s.start_ms, s.end_ms, s.duration_ms, s.disconnect_count,
                   s.avg_volume_pct, s.max_volume_pct, s.battery_pct, s.has_mic,
                   s.min_rssi_dbm, s.avg_rssi_dbm, s.max_rssi_dbm, s.last_rssi_dbm,
                   s.weak_signal_events, s.proximity_trend, s.disconnect_reason_proxy
            FROM $TABLE_SESSIONS s
            LEFT JOIN $TABLE_DEVICES d ON d.device_key = s.device_key
            ORDER BY s.start_ms DESC
            LIMIT ?
        """.trimIndent()

        readableDatabase.rawQuery(sql, arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                val startMs = c.getLong(6)
                val endMs = if (c.isNull(7)) null else c.getLong(7)
                val durationMs = if (endMs == null) (nowMs - startMs).coerceAtLeast(0L) else c.getLong(8)
                list.add(
                    SessionLog(
                        id = c.getLong(0),
                        deviceKey = c.getString(1),
                        deviceName = c.getString(2),
                        deviceMac = c.getString(3),
                        connectionType = c.getString(4),
                        isKnown = c.getInt(5) == 1,
                        startMs = startMs,
                        endMs = endMs,
                        durationMs = durationMs,
                        disconnectCount = c.getInt(9),
                        avgVolumePct = c.getInt(10),
                        maxVolumePct = c.getInt(11),
                        batteryPct = if (c.isNull(12)) null else c.getInt(12).takeIf { it in 0..100 },
                        hasMic = c.getInt(13) == 1,
                        minRssiDbm = if (c.isNull(14)) null else c.getInt(14),
                        avgRssiDbm = if (c.isNull(15)) null else c.getInt(15),
                        maxRssiDbm = if (c.isNull(16)) null else c.getInt(16),
                        lastRssiDbm = if (c.isNull(17)) null else c.getInt(17),
                        weakSignalEvents = c.getInt(18),
                        proximityTrend = c.getString(19) ?: SignalAnalyzer.TREND_UNAVAILABLE,
                        disconnectReasonProxy = c.getString(20) ?: SignalAnalyzer.REASON_UNKNOWN
                    )
                )
            }
        }
        return list
    }

    private fun dayKeyFor(timestampMs: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timestampMs))
    }

    companion object {
        const val DB_NAME = "joybeat_audio_logs.db"
        const val DB_VERSION = 5
        const val DAY_MS = 24L * 60L * 60L * 1000L
        const val RETENTION_WINDOW_MS = 48L * 60L * 60L * 1000L

        const val TABLE_DEVICES = "devices"
        const val TABLE_SESSIONS = "audio_sessions"

        const val KEY_ZEB_THUNDER = "zeb_thunder"
        const val KEY_NORD_BUDS = "nord_buds_3r"
        const val KEY_MAKPOWER = "makpower"
        const val KEY_UNKNOWN = "unknown"

        const val DISPLAY_NAME_ZEB_THUNDER = "Zebronics Zeb-Thunder"
        const val DISPLAY_NAME_ONEPLUS_BUDS = "OnePlus Buds Pro 3"
        const val DISPLAY_NAME_MAKPOWER = "Makpower"

        const val CONN_BLUETOOTH = "BLUETOOTH"
        const val CONN_WIRED = "WIRED"

        fun drawableForKey(deviceKey: String): Int {
            return when (deviceKey) {
                KEY_ZEB_THUNDER -> R.drawable.ic_device_zeb_thunder
                KEY_NORD_BUDS -> R.drawable.ic_device_nord_buds
                KEY_MAKPOWER -> R.drawable.ic_device_makpower_premium
                else -> R.drawable.ic_device_unknown_animated
            }
        }

        fun subtitleForKey(deviceKey: String): String {
            return when (deviceKey) {
                KEY_ZEB_THUNDER -> "Over-ear Bluetooth headphones"
                KEY_NORD_BUDS -> "Wireless TWS earbuds"
                KEY_MAKPOWER -> "Wired 3.5mm earphone"
                else -> "Unrecognized audio accessory"
            }
        }

        fun formatDuration(durationMs: Long): String {
            val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            return when {
                h > 0L -> String.format(Locale.US, "%dh %02dm", h, m)
                m > 0L -> String.format(Locale.US, "%dm %02ds", m, s)
                else -> "$s sec"
            }
        }

        fun formatTimestamp(ms: Long): String {
            return SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(ms))
        }
    }
}
