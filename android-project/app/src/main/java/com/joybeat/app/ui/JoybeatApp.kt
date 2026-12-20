package com.joybeat.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NightlightRound
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.joybeat.app.AudioLogDb
import com.joybeat.app.DashboardSnapshot
import com.joybeat.app.DeviceAggregate
import com.joybeat.app.DeviceConfig
import com.joybeat.app.OverlayEvent
import com.joybeat.app.PermissionSnapshot
import com.joybeat.app.SessionLog
import com.joybeat.app.SignalAnalyzer
import com.joybeat.app.SolarArcState
import com.joybeat.app.ThemeMode
import com.joybeat.app.ui.components.Activity24hChart
import com.joybeat.app.ui.components.FloatingDeviceArtwork
import com.joybeat.app.ui.components.SolarArcCard
import com.joybeat.app.ui.components.UnknownRadarPulse
import com.joybeat.app.ui.theme.LocalJoybeatColors
import com.joybeat.app.ui.theme.deviceAccentFor
import com.joybeat.app.ui.theme.tabular
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SECTION_TABS = listOf("Devices", "Graphs", "Logs", "Diagnostics")
private val SheetSlideEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

@Composable
fun JoybeatApp(
    snapshot: DashboardSnapshot,
    permissions: PermissionSnapshot,
    solarArc: SolarArcState,
    themeMode: ThemeMode,
    autoSlideEnabled: Boolean,
    verticalDeviceLayout: Boolean,
    serviceRunning: Boolean,
    activePopupEvent: OverlayEvent?,
    onCycleTheme: () -> Unit,
    onToggleAutoSlide: () -> Unit,
    onToggleDeviceLayout: () -> Unit,
    onRequestBluetooth: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestOverlay: () -> Unit,
    onToggleService: () -> Unit,
    onDismissPopup: () -> Unit
) {
    val colors = LocalJoybeatColors.current
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { SECTION_TABS.size })
    val tabRowState = rememberLazyListState()
    val logsListState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var lastInteractionMs by remember { mutableLongStateOf(0L) }
    var isPopupOpen by remember { mutableStateOf(false) }

    LaunchedEffect(activePopupEvent) {
        isPopupOpen = activePopupEvent != null
        if (activePopupEvent != null) {
            delay(6000L)
            onDismissPopup()
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        tabRowState.animateScrollToItem(pagerState.currentPage)
    }

    LaunchedEffect(autoSlideEnabled, isPopupOpen, lastInteractionMs) {
        if (!autoSlideEnabled || isPopupOpen) return@LaunchedEffect
        delay(6500L)
        if (!pagerState.isScrollInProgress && !logsListState.isScrollInProgress && !isPopupOpen) {
            val next = (pagerState.currentPage + 1) % SECTION_TABS.size
            pagerState.animateScrollToPage(next)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    lastInteractionMs = System.currentTimeMillis()
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Joybeat",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = when {
                            snapshot.activeDeviceKey != null -> "Live audio session active"
                            serviceRunning -> "Monitoring connected devices"
                            else -> "Offline audio companion"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactHeaderChip(
                        icon = if (autoSlideEnabled) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        label = if (autoSlideEnabled) "Auto" else "Paused",
                        highlighted = autoSlideEnabled,
                        onClick = {
                            lastInteractionMs = System.currentTimeMillis()
                            onToggleAutoSlide()
                        }
                    )
                    CompactHeaderChip(
                        icon = when (themeMode) {
                            ThemeMode.DAY -> Icons.Rounded.LightMode
                            ThemeMode.NIGHT -> Icons.Rounded.NightlightRound
                            ThemeMode.DARK -> Icons.Rounded.DarkMode
                        },
                        label = themeMode.label,
                        highlighted = false,
                        onClick = {
                            lastInteractionMs = System.currentTimeMillis()
                            onCycleTheme()
                        }
                    )
                }
            }

            LazyRow(
                state = tabRowState,
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                items(SECTION_TABS.size) { index ->
                    val label = SECTION_TABS[index]
                    val selected = pagerState.currentPage == index
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) colors.textPrimary else colors.surface,
                        border = BorderStroke(1.dp, if (selected) colors.textPrimary else colors.border),
                        modifier = Modifier.clickable {
                            lastInteractionMs = System.currentTimeMillis()
                            scope.launch { pagerState.animateScrollToPage(index) }
                        }
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) colors.canvas else colors.textSecondary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                when (page) {
                    0 -> DevicesSection(
                        snapshot = snapshot,
                        verticalDeviceLayout = verticalDeviceLayout,
                        onToggleDeviceLayout = onToggleDeviceLayout
                    )

                    1 -> GraphsSection(
                        snapshot = snapshot,
                        solarArc = solarArc
                    )

                    2 -> LogsSection(
                        logs = snapshot.logs,
                        listState = logsListState
                    )

                    3 -> DiagnosticsSection(
                        permissions = permissions,
                        volumePct = snapshot.activeVolumePct,
                        serviceRunning = serviceRunning,
                        onRequestBluetooth = onRequestBluetooth,
                        onRequestEnableBluetooth = onRequestEnableBluetooth,
                        onRequestNotifications = onRequestNotifications,
                        onRequestOverlay = onRequestOverlay,
                        onToggleService = onToggleService
                    )
                }
            }
        }

        // Dim backdrop for bottom half-card flash popup
        AnimatedVisibility(
            visible = activePopupEvent != null,
            enter = fadeIn(animationSpec = tween(220)),
            exit = fadeOut(animationSpec = tween(180)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(onClick = onDismissPopup)
            )
        }

        // Compact bottom half-card sliding up smoothly from bottom edge on BOTH connect & disconnect
        AnimatedVisibility(
            visible = activePopupEvent != null,
            enter = slideInVertically(
                animationSpec = tween(durationMillis = 290, easing = SheetSlideEasing),
                initialOffsetY = { fullHeight -> fullHeight }
            ) + fadeIn(animationSpec = tween(200)),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 220, easing = SheetSlideEasing),
                targetOffsetY = { fullHeight -> fullHeight }
            ) + fadeOut(animationSpec = tween(160)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            activePopupEvent?.let { event ->
                InAppFlashPopup(
                    event = event,
                    onDismiss = onDismissPopup
                )
            }
        }
    }
}

@Composable
private fun CompactHeaderChip(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalJoybeatColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (highlighted) colors.accentSoft else colors.surface,
        border = BorderStroke(1.dp, if (highlighted) colors.accent.copy(alpha = 0.35f) else colors.border),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlighted) colors.accent else colors.textSecondary,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (highlighted) colors.accent else colors.textPrimary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun DevicesSection(
    snapshot: DashboardSnapshot,
    verticalDeviceLayout: Boolean,
    onToggleDeviceLayout: () -> Unit
) {
    val colors = LocalJoybeatColors.current
    val featuredDevice = remember(snapshot.devices, snapshot.activeDeviceKey, snapshot.mostUsedName) {
        snapshot.devices.firstOrNull { it.deviceKey == snapshot.activeDeviceKey }
            ?: snapshot.devices.firstOrNull { it.displayName == snapshot.mostUsedName }
            ?: snapshot.devices.firstOrNull()
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        featuredDevice?.let { device ->
            item {
                HeroFeaturedCard(
                    device = device,
                    isConnected = snapshot.activeDeviceKey == device.deviceKey,
                    volumePct = snapshot.activeVolumePct,
                    lastRssiDbm = snapshot.aggregates[device.deviceKey]?.lastRssiDbm
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SummaryStatTile(
                    label = "24h Listening",
                    value = AudioLogDb.formatDuration(snapshot.total24hDurationMs),
                    modifier = Modifier.weight(1f)
                )
                SummaryStatTile(
                    label = "Connects",
                    value = snapshot.totalConnects.toString(),
                    modifier = Modifier.weight(1f)
                )
                SummaryStatTile(
                    label = "Drops",
                    value = snapshot.totalDrops.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Your Audio Deck",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                    Text(
                        text = if (verticalDeviceLayout) "Vertical list" else "Swipe horizontally to compare",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted
                    )
                }
                IconButton(
                    onClick = onToggleDeviceLayout,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surface)
                ) {
                    Icon(
                        imageVector = if (verticalDeviceLayout) Icons.Rounded.GridView else Icons.Rounded.ViewAgenda,
                        contentDescription = "Switch device layout",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (verticalDeviceLayout) {
            items(snapshot.devices, key = { it.deviceKey }) { device ->
                DeviceDeckCard(
                    device = device,
                    aggregate = snapshot.aggregates[device.deviceKey],
                    isConnected = snapshot.activeDeviceKey == device.deviceKey,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else {
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(end = 16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(snapshot.devices, key = { it.deviceKey }) { device ->
                        DeviceDeckCard(
                            device = device,
                            aggregate = snapshot.aggregates[device.deviceKey],
                            isConnected = snapshot.activeDeviceKey == device.deviceKey,
                            modifier = Modifier.width(292.dp)
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun HeroFeaturedCard(
    device: DeviceConfig,
    isConnected: Boolean,
    volumePct: Int,
    lastRssiDbm: Int?
) {
    val colors = LocalJoybeatColors.current
    val devAccent = deviceAccentFor(device.deviceKey, colors.isDarkSurface)
    val isWired = device.connectionType == AudioLogDb.CONN_WIRED

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.surface,
        border = BorderStroke(
            width = if (isConnected) 1.5.dp else 1.dp,
            color = if (isConnected) devAccent.primary else devAccent.primary.copy(alpha = 0.28f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(116.dp)
                    .background(devAccent.softBg.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
            ) {
                FloatingDeviceArtwork(
                    device = device,
                    isActive = isConnected,
                    size = 104.dp
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isConnected) devAccent.primary else colors.textMuted)
                    )
                    Text(
                        text = if (isConnected) "Connected Now" else "Standby",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isConnected) devAccent.primary else colors.textMuted,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Text(
                    text = device.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = device.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MetricBadge(
                        text = when {
                            isWired -> "Wired"
                            device.lastBatteryPct != null -> "${device.lastBatteryPct}%"
                            else -> "Battery N/A"
                        }
                    )
                    MetricBadge(text = "Vol $volumePct%")
                    if (!isWired && lastRssiDbm != null) {
                        MetricBadge(text = SignalAnalyzer.bucketFromRssi(lastRssiDbm).label)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricBadge(text: String) {
    val colors = LocalJoybeatColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.tabular(),
        color = colors.textSecondary,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .background(colors.surfaceAlt, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

@Composable
private fun SummaryStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = LocalJoybeatColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.border),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.tabular(),
                color = colors.textPrimary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun DeviceDeckCard(
    device: DeviceConfig,
    aggregate: DeviceAggregate?,
    isConnected: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LocalJoybeatColors.current
    val devAccent = deviceAccentFor(device.deviceKey, colors.isDarkSurface)
    val isWired = device.connectionType == AudioLogDb.CONN_WIRED
    val connects = aggregate?.connectCount ?: 0
    val drops = aggregate?.dropCount ?: 0
    val sessions = aggregate?.sessionCount ?: 0
    val firstSessionMs = aggregate?.firstSessionDurationMs ?: 0L
    val total24hMs = aggregate?.last24hDurationMs ?: 0L

    val signalDisplay = if (isWired) {
        SignalAnalyzer.WIRED_LABEL
    } else {
        SignalAnalyzer.formatSignalLabel(aggregate?.lastRssiDbm, isWired = false)
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = colors.surface,
        border = BorderStroke(
            width = if (isConnected) 1.5.dp else 1.dp,
            color = if (isConnected) devAccent.primary else devAccent.primary.copy(alpha = 0.25f)
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FloatingDeviceArtwork(
                    device = device,
                    isActive = isConnected,
                    size = 70.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = device.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            isConnected -> "Active session"
                            isWired -> "Wired 3.5mm audio"
                            device.lastBatteryPct != null -> "Battery: ${device.lastBatteryPct}%"
                            else -> "Battery not available"
                        },
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = if (isConnected) devAccent.primary else colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.border)
            )

            DeviceMetricRow(label = "Connects", value = connects.toString())
            DeviceMetricRow(label = "Drops", value = drops.toString())
            DeviceMetricRow(label = "Sessions", value = sessions.toString())
            DeviceMetricRow(label = "Signal", value = signalDisplay)
            DeviceMetricRow(
                label = "First / 24h",
                value = "${AudioLogDb.formatDuration(firstSessionMs)} · ${AudioLogDb.formatDuration(total24hMs)}"
            )
        }
    }
}

@Composable
private fun DeviceMetricRow(label: String, value: String) {
    val colors = LocalJoybeatColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.tabular().copy(fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GraphsSection(
    snapshot: DashboardSnapshot,
    solarArc: SolarArcState
) {
    val colors = LocalJoybeatColors.current
    val plannerSlots = remember(snapshot.hourlyMinutes24h) {
        val morning = snapshot.hourlyMinutes24h.slice(5..11).sum()
        val afternoon = snapshot.hourlyMinutes24h.slice(12..16).sum()
        val evening = snapshot.hourlyMinutes24h.slice(17..20).sum()
        val night = snapshot.hourlyMinutes24h.slice(21..23).sum() +
            snapshot.hourlyMinutes24h.slice(0..4).sum()
        listOf(
            Triple("Morning", "5:00 AM – 12:00 PM", morning),
            Triple("Afternoon", "12:00 PM – 5:00 PM", afternoon),
            Triple("Evening", "5:00 PM – 9:00 PM", evening),
            Triple("Night", "9:00 PM – 5:00 AM", night)
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            SolarArcCard(solar = solarArc)
        }

        item {
            Activity24hChart(
                hourlyMinutes = snapshot.hourlyMinutes24h,
                hourlyByDevice = snapshot.hourlyByDevice24h,
                total24hLabel = AudioLogDb.formatDuration(snapshot.total24hDurationMs)
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border),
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
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = "Listening planner",
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Daily Listening Planner",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                    }

                    plannerSlots.forEach { (slot, window, mins) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.surfaceAlt, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = slot,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = window,
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = colors.textMuted
                                )
                            }
                            Text(
                                text = if (mins > 0) "$mins min" else "No sessions",
                                style = MaterialTheme.typography.labelLarge.tabular(),
                                color = if (mins > 0) colors.accent else colors.textMuted
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun LogsSection(
    logs: List<SessionLog>,
    listState: androidx.compose.foundation.lazy.LazyListState
) {
    val colors = LocalJoybeatColors.current

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent Sessions",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                Text(
                    text = "48h auto-delete",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                    modifier = Modifier
                        .background(colors.surfaceAlt, RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }

        if (logs.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "No listening sessions yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "Connect your Bluetooth headphones or plug in your Makpower earphone. Real sessions appear here automatically and clear after 48 hours.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textMuted
                        )
                    }
                }
            }
        } else {
            items(logs, key = { it.id }) { log ->
                EditorialLogCard(log = log)
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun EditorialLogCard(log: SessionLog) {
    val colors = LocalJoybeatColors.current
    val isActive = log.endMs == null
    val isUnknown = !log.isKnown || log.deviceKey == AudioLogDb.KEY_UNKNOWN
    val isWired = log.connectionType == AudioLogDb.CONN_WIRED
    val devAccent = deviceAccentFor(log.deviceKey, colors.isDarkSurface)

    val statusText = when {
        isUnknown -> "Unknown alert"
        isActive -> "Active"
        else -> SignalAnalyzer.formatDropReasonLabel(log.disconnectReasonProxy)
    }
    val statusBg = when {
        isUnknown -> devAccent.softBg
        isActive -> devAccent.primary
        else -> devAccent.softBg
    }
    val statusFg = when {
        isUnknown -> devAccent.primary
        isActive -> devAccent.onPrimary
        else -> devAccent.primary
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, if (isUnknown) colors.textPrimary.copy(alpha = 0.35f) else devAccent.primary.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(devAccent.primary)
                    )
                    Text(
                        text = if (isUnknown) "Srikn, this is not your device" else log.deviceName,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusFg,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .background(statusBg, RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = AudioLogDb.formatTimestamp(log.startMs),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.textMuted
                )
                Text(
                    text = "Duration: ${AudioLogDb.formatDuration(log.durationMs)}",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = colors.textSecondary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isWired) {
                        SignalAnalyzer.WIRED_LABEL
                    } else {
                        SignalAnalyzer.formatSignalLabel(log.lastRssiDbm, isWired = false)
                    },
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.textMuted
                )
                Text(
                    text = "Vol ${log.avgVolumePct}% · 48h auto-delete",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = colors.textMuted
                )
            }
        }
    }
}

@Composable
private fun DiagnosticsSection(
    permissions: PermissionSnapshot,
    volumePct: Int,
    serviceRunning: Boolean,
    onRequestBluetooth: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestOverlay: () -> Unit,
    onToggleService: () -> Unit
) {
    val colors = LocalJoybeatColors.current

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text(
                text = "Permissions & System Health",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
        }

        item {
            PermissionCard(
                icon = Icons.Rounded.Bluetooth,
                title = "Bluetooth Access & Scan",
                subtitle = "Detects your headphones, battery percentage, and signal strength without tracking your location.",
                granted = permissions.bluetoothGranted && permissions.bluetoothScanGranted,
                statusText = when {
                    !permissions.bluetoothGranted -> "Permission needed"
                    !permissions.bluetoothEnabled -> "Bluetooth is off"
                    else -> "Ready"
                },
                actionLabel = if (!permissions.bluetoothGranted || !permissions.bluetoothScanGranted) {
                    "Allow Bluetooth"
                } else if (!permissions.bluetoothEnabled) {
                    "Turn On Bluetooth"
                } else {
                    null
                },
                onAction = {
                    if (!permissions.bluetoothGranted || !permissions.bluetoothScanGranted) {
                        onRequestBluetooth()
                    } else {
                        onRequestEnableBluetooth()
                    }
                }
            )
        }

        item {
            PermissionCard(
                icon = Icons.Rounded.NotificationsActive,
                title = "Notifications",
                subtitle = "Keeps Joybeat active in the background and delivers connect/disconnect alerts when overlay is off.",
                granted = permissions.notificationsGranted,
                statusText = if (permissions.notificationsGranted) "Allowed" else "Needed",
                actionLabel = if (!permissions.notificationsGranted) "Allow Notifications" else null,
                onAction = onRequestNotifications
            )
        }

        item {
            PermissionCard(
                icon = Icons.Rounded.Layers,
                title = "Screen Pop-Up Overlay",
                subtitle = "Shows the animated headphone pop-up card over other apps when you connect or disconnect.",
                granted = permissions.overlayGranted,
                statusText = if (permissions.overlayGranted) "Allowed" else "Needed",
                actionLabel = if (!permissions.overlayGranted) "Allow Overlay" else null,
                onAction = onRequestOverlay
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.border),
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VolumeUp,
                                contentDescription = "Live volume",
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Current Media Volume",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary
                            )
                        }
                        Text(
                            text = "$volumePct%",
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            color = colors.accent
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = "Device recognition",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Smart Device Memory",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary
                            )
                        }
                        Text(
                            text = "Active",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accent
                        )
                    }
                    Text(
                        text = "Remembers your OnePlus Buds Pro 3, Zebronics Zeb-Thunder, and Makpower headset automatically—even if you rename them in phone settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted
                    )

                    OutlinedButton(
                        onClick = onToggleService,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (serviceRunning) "Stop Background Monitor" else "Start Background Monitor",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun PermissionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    statusText: String,
    actionLabel: String?,
    onAction: () -> Unit
) {
    val colors = LocalJoybeatColors.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, if (granted) colors.border else colors.warning.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .background(
                                if (granted) colors.accentSoft else colors.warningSoft,
                                RoundedCornerShape(12.dp)
                            )
                    ) {
                        Icon(
                            imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                            contentDescription = title,
                            tint = if (granted) colors.accent else colors.warning,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (granted) colors.accent else colors.warning,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .background(
                            if (granted) colors.accentSoft else colors.warningSoft,
                            RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted
            )

            if (actionLabel != null) {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.textPrimary,
                        contentColor = colors.canvas
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

/**
 * Compact bottom half-card flash popup in crisp Day/Night black-and-white palette.
 * Slides up smoothly from the bottom edge on BOTH connect and disconnect.
 */
@Composable
private fun InAppFlashPopup(
    event: OverlayEvent,
    onDismiss: () -> Unit
) {
    val colors = LocalJoybeatColors.current
    val isDark = colors.isDarkSurface
    val cardBg = if (isDark) Color(0xFF0B0B0D) else Color.White
    val inkPrimary = if (isDark) Color.White else Color.Black
    val inkSecondary = if (isDark) Color(0xFFB8B8C2) else Color(0xFF52525B)
    val baseDivider = if (isDark) Color(0xFF2A2A30) else Color(0xFFE5E5EA)
    val isWired = event.device.connectionType == AudioLogDb.CONN_WIRED
    val devAccent = deviceAccentFor(
        if (event.isUnknown) AudioLogDb.KEY_UNKNOWN else event.device.deviceKey,
        isDark
    )

    val borderCol = if (event.isUnknown) {
        baseDivider
    } else {
        devAccent.primary.copy(alpha = if (isDark) 0.45f else 0.38f)
    }
    val solidBadge = event.isUnknown || event.isConnected
    val badgeBg = if (solidBadge) devAccent.primary else devAccent.softBg
    val badgeFg = if (solidBadge) devAccent.onPrimary else devAccent.primary

    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = cardBg,
        shadowElevation = 18.dp,
        border = BorderStroke(1.2.dp, borderCol),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = false, onClick = {})
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(baseDivider)
            )

            Text(
                text = when {
                    event.isUnknown -> "Unknown Device"
                    event.isConnected -> "Connected"
                    else -> "Disconnected"
                },
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = badgeFg,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .background(badgeBg, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (event.isUnknown) {
                        "Srikn, this is not your device"
                    } else {
                        event.device.displayName
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = inkPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (event.isUnknown && event.device.displayName.isNotBlank()) {
                        event.device.displayName
                    } else {
                        event.device.subtitle
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (event.isUnknown) {
                UnknownRadarPulse(size = 112.dp)
            } else {
                FloatingDeviceArtwork(
                    device = event.device,
                    isActive = event.isConnected,
                    size = 122.dp
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(baseDivider)
            )

            if (event.isConnected) {
                val batterySummary = when {
                    isWired -> "Wired audio"
                    event.batteryPct != null -> "Battery ${event.batteryPct}%"
                    else -> "Battery not available"
                }
                Text(
                    text = "$batterySummary · Volume ${event.volumePct}%",
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    color = inkPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = SignalAnalyzer.formatSignalDetailed(
                        event.rssiDbm,
                        event.proximityTrend,
                        isWired = isWired
                    ),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = inkSecondary,
                    textAlign = TextAlign.Center
                )
            } else {
                Text(
                    text = "Session ${AudioLogDb.formatDuration(event.sessionDurationMs)} · ${SignalAnalyzer.formatDropReasonLabel(event.disconnectReason)}",
                    style = MaterialTheme.typography.labelLarge.tabular(),
                    color = inkPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = if (isWired) {
                        SignalAnalyzer.WIRED_LABEL
                    } else {
                        "Last signal: ${SignalAnalyzer.formatSignalLabel(event.rssiDbm, isWired = false)}"
                    },
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = inkSecondary,
                    textAlign = TextAlign.Center
                )
            }

            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = devAccent.primary,
                    contentColor = devAccent.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                Text(
                    text = "Done",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}
