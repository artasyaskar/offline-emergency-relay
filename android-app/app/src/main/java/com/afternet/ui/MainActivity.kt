package com.afternet.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.afternet.AfternetApplication
import com.afternet.BuildConfig
import com.afternet.R
import com.afternet.location.LastKnownLocation
import com.afternet.protocol.EmergencyBody
import com.afternet.service.RelayService
import com.afternet.storage.ThemePreference
import com.afternet.transport.BleCapabilityDetector
import com.afternet.transport.TransportKind
import com.afternet.ui.components.RescueBeaconDialog
import com.afternet.ui.theme.AFTERNETTheme
import com.afternet.ui.theme.AfternetTheme
import com.afternet.util.IncomingAlertKind
import com.afternet.util.IncomingAlertPolicy
import com.afternet.util.IncomingSosAlertNotifier
import com.afternet.util.PowerHealth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val pendingOpenReportId = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNotificationIntent(intent)
        val app = application as AfternetApplication
        setContent {
            val themePref by app.preferences.themePreference.collectAsStateWithLifecycle()
            val darkTheme = when (themePref) {
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }
            AFTERNETTheme(darkTheme = darkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AfternetAppShell(
                        app = app,
                        pendingOpenReportId = pendingOpenReportId,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val reportId = intent?.getStringExtra(IncomingSosAlertNotifier.EXTRA_OPEN_REPORT_ID)
        if (!reportId.isNullOrBlank()) {
            pendingOpenReportId.value = reportId
        }
    }
}

enum class TopTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    HOME(R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
    REPORTS(R.string.nav_reports, Icons.Filled.Description, Icons.Outlined.Description),
    NEARBY(R.string.nav_nearby, Icons.Filled.BluetoothConnected, Icons.Outlined.BluetoothConnected),
    SETTINGS(R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings),
}

private enum class ModalScreen { NONE, CREATE_SOS, DETAIL, DIAGNOSTICS }

@Composable
private fun rememberNowMs(): Long = produceState(initialValue = System.currentTimeMillis()) {
    while (true) {
        value = System.currentTimeMillis()
        delay(30_000L)
    }
}.value

@Composable
private fun AfternetAppShell(
    app: AfternetApplication,
    pendingOpenReportId: MutableStateFlow<String?>,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val onboardingDone by app.preferences.onboardingCompleted.collectAsStateWithLifecycle()
    val themePref by app.preferences.themePreference.collectAsStateWithLifecycle()
    val retentionHours by app.preferences.retentionHours.collectAsStateWithLifecycle()
    val gatewayUrl by app.preferences.gatewayUrl.collectAsStateWithLifecycle()
    val medicalProfile by app.preferences.medicalProfile.collectAsStateWithLifecycle()
    val cachedAdvisories by app.preferences.cachedAdvisories.collectAsStateWithLifecycle()
    val autoRelayEnabled by app.preferences.autoRelayEnabled.collectAsStateWithLifecycle()
    val incomingAlertSoundEnabled by app.preferences.incomingAlertSoundEnabled.collectAsStateWithLifecycle()
    val requestedOpenReportId by pendingOpenReportId.collectAsStateWithLifecycle()
    val rows by app.reports.reports.collectAsStateWithLifecycle(initialValue = emptyList())
    val bleStatus by app.transports.statuses.getValue(TransportKind.BLE_GATT).collectAsStateWithLifecycle()
    val bleLinks by app.transports.linkStates.getValue(TransportKind.BLE_GATT).collectAsStateWithLifecycle()
    val backgroundRelayRunning by RelayService.isRunning.collectAsStateWithLifecycle()
    val nowMs = rememberNowMs()

    var capabilities by remember { mutableStateOf(BleCapabilityDetector.detect(context)) }
    var powerHealth by remember { mutableStateOf(PowerHealth.read(context)) }
    var showBeaconDialog by remember { mutableStateOf(false) }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        if (!RelayService.start(context)) {
            app.transports.start()
        }
    }
    val autoPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        capabilities = BleCapabilityDetector.detect(context)
        if (autoRelayEnabled && capabilities.permissionsGranted && capabilities.bluetoothEnabled) {
            if (!RelayService.start(context)) {
                app.transports.start()
            }
        }
    }
    var promptedPermissionsOnce by rememberSaveable { mutableStateOf(false) }
    var activeAlertBanner by remember { mutableStateOf<EmergencyBody?>(null) }

    LaunchedEffect(Unit) {
        app.alertNotifier.inAppAlerts.collect { incoming ->
            activeAlertBanner = incoming
        }
    }
    LaunchedEffect(activeAlertBanner?.messageId) {
        if (activeAlertBanner != null) {
            delay(10_000L)
            activeAlertBanner = null
        }
    }

    val startRelay: () -> Unit = {
        app.preferences.setAutoRelayEnabled(true)
        capabilities = BleCapabilityDetector.detect(context)
        if (capabilities.permissionsGranted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (!RelayService.start(context)) {
                app.transports.start()
            }
        } else {
            app.transports.start()
        }
    }
    val stopRelay: () -> Unit = {
        app.preferences.setAutoRelayEnabled(false)
        RelayService.stop(context)
        app.transports.stop()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                capabilities = BleCapabilityDetector.detect(context)
                powerHealth = PowerHealth.read(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(onboardingDone, autoRelayEnabled, capabilities.permissionsGranted) {
        if (onboardingDone && autoRelayEnabled && !promptedPermissionsOnce && !capabilities.permissionsGranted) {
            promptedPermissionsOnce = true
            val perms = buildList {
                addAll(capabilities.missingPermissions)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.distinct()
            if (perms.isNotEmpty()) {
                autoPermissionLauncher.launch(perms.toTypedArray())
            }
        }
    }

    LaunchedEffect(
        onboardingDone,
        autoRelayEnabled,
        capabilities.permissionsGranted,
        capabilities.bluetoothEnabled,
        bleStatus.bluetoothEnabled,
    ) {
        val latestCaps = BleCapabilityDetector.detect(context)
        capabilities = latestCaps
        if (onboardingDone &&
            autoRelayEnabled &&
            latestCaps.permissionsGranted &&
            latestCaps.bluetoothEnabled &&
            !bleStatus.available &&
            !backgroundRelayRunning
        ) {
            if (!RelayService.start(context)) {
                app.transports.start()
            }
        }
    }

    var activeTab by rememberSaveable { mutableStateOf(TopTab.HOME) }
    var modal by rememberSaveable { mutableStateOf(ModalScreen.NONE) }
    var selectedReportId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailJustSaved by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(requestedOpenReportId, onboardingDone) {
        val targetId = requestedOpenReportId
        if (!targetId.isNullOrBlank() && onboardingDone) {
            selectedReportId = targetId
            detailJustSaved = false
            modal = ModalScreen.DETAIL
            pendingOpenReportId.value = null
        }
    }

    if (!onboardingDone) {
        OnboardingScreen(
            onContinue = { app.preferences.setOnboardingCompleted(true) },
        )
        return
    }

    BackHandler(enabled = modal != ModalScreen.NONE || activeTab != TopTab.HOME) {
        if (modal != ModalScreen.NONE) {
            modal = ModalScreen.NONE
            detailJustSaved = false
        } else {
            activeTab = TopTab.HOME
        }
    }

    val openReport: (String, Boolean) -> Unit = { id, justSaved ->
        selectedReportId = id
        detailJustSaved = justSaved
        modal = ModalScreen.DETAIL
    }

    when (modal) {
        ModalScreen.CREATE_SOS -> {
            CreateSosScreen(
                repository = app.reports,
                onSaved = { id -> openReport(id, true) },
                onBack = { modal = ModalScreen.NONE },
                onAfterCommit = {
                    // Auto-wake nearby BLE relay when sending an emergency report, then update peer inventory.
                    val latestCaps = BleCapabilityDetector.detect(context)
                    if (latestCaps.permissionsGranted && latestCaps.bluetoothEnabled && !bleStatus.available) {
                        app.preferences.setAutoRelayEnabled(true)
                        if (!RelayService.start(context)) {
                            app.transports.start()
                        }
                    }
                    app.delivery.onLocalInventoryChanged()
                },
                defaultTtlHours = retentionHours,
                medicalSummary = medicalProfile.toSosAttachment(),
                freshLocationReader = { LastKnownLocation.readFreshOrLastKnown(context) },
            )
            return
        }
        ModalScreen.DETAIL -> {
            ReportDetailScreen(
                repository = app.reports,
                messageId = selectedReportId.orEmpty(),
                nowMs = nowMs,
                justSaved = detailJustSaved,
                onBack = {
                    modal = ModalScreen.NONE
                    detailJustSaved = false
                },
            )
            return
        }
        ModalScreen.DIAGNOSTICS -> {
            if (BuildConfig.DEBUG) {
                DiagnosticsScreen(
                    localDeviceId = app.localDeviceId,
                    transports = app.transports,
                    devTest = app.devTest,
                    onBack = { modal = ModalScreen.NONE },
                )
                return
            } else {
                modal = ModalScreen.NONE
            }
        }
        ModalScreen.NONE -> Unit
    }

    val colors = AfternetTheme.colors
    val metrics = remember(rows, bleLinks, nowMs) {
        DashboardMetrics.compute(rows, bleLinks, nowMs)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        val tabContent: @Composable (Modifier) -> Unit = { contentModifier ->
            Box(modifier = contentModifier) {
                when (activeTab) {
                    TopTab.HOME -> HomeScreen(
                        rows = rows,
                        capabilities = capabilities,
                        bleStatus = bleStatus,
                        bleLinks = bleLinks,
                        nowMs = nowMs,
                        onCreateSos = { modal = ModalScreen.CREATE_SOS },
                        onOpenReport = { id -> openReport(id, false) },
                        onOpenAllReports = { activeTab = TopTab.REPORTS },
                        onOpenNearby = { activeTab = TopTab.NEARBY },
                        onToggleRelay = { if (bleStatus.available) stopRelay() else startRelay() },
                        backgroundRelayRunning = backgroundRelayRunning,
                        onOpenBeacon = { showBeaconDialog = true },
                        advisories = cachedAdvisories,
                        powerHealth = powerHealth,
                    )
                    TopTab.REPORTS -> ReportsScreen(
                        rows = rows,
                        nowMs = nowMs,
                        onOpenReport = { id -> openReport(id, false) },
                        onCreateSos = { modal = ModalScreen.CREATE_SOS },
                    )
                    TopTab.NEARBY -> NearbyScreen(
                        capabilities = capabilities,
                        bleStatus = bleStatus,
                        bleLinks = bleLinks,
                        pendingOutgoingCount = metrics.pendingOutgoingCount,
                        onStartDiscovery = startRelay,
                        onStopDiscovery = stopRelay,
                        onRefreshCapabilities = {
                            capabilities = BleCapabilityDetector.detect(context)
                            powerHealth = PowerHealth.read(context)
                        },
                        gatewayUrl = gatewayUrl,
                        onGatewayUrlChange = { app.preferences.setGatewayUrl(it) },
                        onCheckGateway = { url -> app.gatewayClient.checkHealth(url) },
                        onSyncGateway = { url -> app.gatewayClient.syncPendingReports(url) },
                        backgroundRelayRunning = backgroundRelayRunning,
                        onDiscoverGateways = { app.gatewayClient.discoverLocalGateways() },
                        powerHealth = powerHealth,
                        advisories = cachedAdvisories,
                        onImportAirGapPacket = { raw -> app.airGapImporter.importPacket(raw) },
                    )
                    TopTab.SETTINGS -> SettingsScreen(
                        localDeviceId = app.localDeviceId,
                        capabilities = capabilities,
                        themePreference = themePref,
                        retentionHours = retentionHours,
                        onSelectTheme = { app.preferences.setThemePreference(it) },
                        onSelectRetentionHours = { app.preferences.setRetentionHours(it) },
                        onPurgeExpired = { app.reports.purgeExpiredReports() },
                        onReplayOnboarding = { app.preferences.setOnboardingCompleted(false) },
                        onOpenDiagnostics = if (BuildConfig.DEBUG) {
                            { modal = ModalScreen.DIAGNOSTICS }
                        } else {
                            null
                        },
                        signingKeyFingerprint = app.signingKey.keyFingerprint,
                        medicalProfile = medicalProfile,
                        onSaveMedicalProfile = { app.preferences.setMedicalProfile(it) },
                        autoRelayEnabled = autoRelayEnabled,
                        onSetAutoRelayEnabled = { enabled ->
                            if (enabled) startRelay() else stopRelay()
                        },
                        incomingAlertSoundEnabled = incomingAlertSoundEnabled,
                        onSetIncomingAlertSoundEnabled = { app.preferences.setIncomingAlertSoundEnabled(it) },
                    )
                }
            }
        }

        if (showBeaconDialog) {
            RescueBeaconDialog(onDismiss = { showBeaconDialog = false })
        }

        if (useRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    modifier = Modifier.fillMaxHeight(),
                    containerColor = colors.surfaceRaised,
                ) {
                    TopTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        NavigationRailItem(
                            selected = selected,
                            onClick = { activeTab = tab },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = stringResource(tab.labelRes),
                                )
                            },
                            label = { Text(stringResource(tab.labelRes)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = colors.info.accent,
                                selectedTextColor = colors.info.onContainer,
                                indicatorColor = colors.info.container,
                                unselectedIconColor = colors.textSecondary,
                                unselectedTextColor = colors.textSecondary,
                            ),
                        )
                    }
                }
                tabContent(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Scaffold(
                containerColor = colors.surfaceCanvas,
                bottomBar = {
                    NavigationBar(
                        containerColor = colors.surfaceRaised,
                        tonalElevation = 0.dp,
                    ) {
                        TopTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(tab.labelRes),
                                        maxLines = 1,
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = colors.info.accent,
                                    selectedTextColor = colors.info.onContainer,
                                    indicatorColor = colors.info.container,
                                    unselectedIconColor = colors.textSecondary,
                                    unselectedTextColor = colors.textSecondary,
                                ),
                            )
                        }
                    }
                },
            ) { innerPadding ->
                tabContent(Modifier.fillMaxSize().padding(innerPadding))
            }
        }

        activeAlertBanner?.let { incoming ->
            val kind = IncomingAlertPolicy.classify(incoming.category, incoming.priority)
            val bannerTone = if (kind == IncomingAlertKind.CRITICAL_SOS) colors.critical else colors.success
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                shape = RoundedCornerShape(16.dp),
                color = bannerTone.container,
                border = BorderStroke(1.5.dp, bannerTone.accent),
                shadowElevation = 6.dp,
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = bannerTone.accent,
                        )
                        Text(
                            text = IncomingAlertPolicy.notificationTitle(incoming.category, incoming.priority),
                            style = MaterialTheme.typography.titleSmall,
                            color = bannerTone.onContainer,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = incoming.content.trim().take(120),
                        style = MaterialTheme.typography.bodySmall,
                        color = bannerTone.onContainer,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { activeAlertBanner = null }) {
                            Text("Dismiss")
                        }
                        Button(
                            onClick = {
                                activeAlertBanner = null
                                openReport(incoming.messageId, false)
                            },
                        ) {
                            Text("Open")
                        }
                    }
                }
            }
        }
    }
}
