package com.motorolatweaks.app

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.NetworkCell
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.motorolatweaks.app.compass.CompassManager
import com.motorolatweaks.app.compass.CompassSettings
import com.motorolatweaks.app.compass.CompassSmoothing
import com.motorolatweaks.app.shizuku.ShizukuManager
import com.motorolatweaks.app.tiles.AutoBrightnessTileService
import com.motorolatweaks.app.tiles.CompassTileService
import com.motorolatweaks.app.tiles.MobileDataTileService
import com.motorolatweaks.app.tiles.NetworkModeTileService
import com.motorolatweaks.app.tweaks.AutoBrightnessManager
import com.motorolatweaks.app.tweaks.AutoBrightnessStatus
import com.motorolatweaks.app.tweaks.MobileDataManager
import com.motorolatweaks.app.tweaks.MobileDataStatus
import com.motorolatweaks.app.tweaks.NetworkMode
import com.motorolatweaks.app.tweaks.NetworkModeManager
import com.motorolatweaks.app.tweaks.NetworkStatus
import com.motorolatweaks.app.tweaks.SimSlotPreference
import com.motorolatweaks.app.ui.theme.MotorolaTweaksTheme
import com.motorolatweaks.app.update.OtaUpdateManager
import com.motorolatweaks.app.update.UpdateCheckResult
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MotorolaTweaksTheme {
                TweaksHomeScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TweaksHomeScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var shizukuRunning by remember { mutableStateOf(ShizukuManager.isShizukuRunning()) }
    var shizukuAuthorized by remember { mutableStateOf(ShizukuManager.hasPermission()) }
    var simPreference by remember { mutableStateOf(NetworkModeManager.getSimSlotPreference(context)) }
    var tileEnabled by remember { mutableStateOf(NetworkModeManager.isTileEnabled(context)) }
    var networkStatus by remember { mutableStateOf<NetworkStatus?>(null) }
    var dataTileEnabled by remember { mutableStateOf(MobileDataManager.isTileEnabled(context)) }
    var mobileDataStatus by remember { mutableStateOf(MobileDataManager.getMobileDataStatus(context)) }
    var systemCellTilePresent by remember { mutableStateOf<Boolean?>(null) }
    var autoBrightnessTileEnabled by remember { mutableStateOf(AutoBrightnessManager.isTileEnabled(context)) }
    var autoBrightnessStatus by remember { mutableStateOf(AutoBrightnessManager.getStatus(context)) }
    var compassSettings by remember { mutableStateOf(CompassManager.getSettings(context)) }
    var isBusy by remember { mutableStateOf(false) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        compassSettings = CompassManager.getSettings(context)
        CompassManager.notifyTileAndWidget(context)
    }

    var updateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    fun refreshAll() {
        shizukuRunning = ShizukuManager.isShizukuRunning()
        shizukuAuthorized = ShizukuManager.hasPermission()
        mobileDataStatus = MobileDataManager.getMobileDataStatus(context)
        autoBrightnessStatus = AutoBrightnessManager.getStatus(context)
        compassSettings = CompassManager.getSettings(context)
        AutoBrightnessTileService.requestTileUpdate(context)
        CompassTileService.requestTileUpdate(context)
        if (shizukuRunning && shizukuAuthorized) {
            ShizukuManager.prewarm(context)
            scope.launch {
                isBusy = true
                networkStatus = NetworkModeManager.getNetworkStatus(context)
                systemCellTilePresent = MobileDataManager.isSystemCellTilePresent(context)
                NetworkModeTileService.requestTileUpdate(context)
                MobileDataTileService.requestTileUpdate(context)
                isBusy = false
            }
        } else {
            networkStatus = null
            systemCellTilePresent = null
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        val binderReceivedListener = Shizuku.OnBinderReceivedListener {
            refreshAll()
        }
        val binderDeadListener = Shizuku.OnBinderDeadListener {
            shizukuRunning = false
            shizukuAuthorized = false
            networkStatus = null
        }
        val permissionListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
            shizukuAuthorized = grantResult == PackageManager.PERMISSION_GRANTED
            refreshAll()
        }

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)

        onDispose {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionListener)
        }
    }

    LaunchedEffect(Unit) {
        refreshAll()
        if (OtaUpdateManager.getRepoSlug().isNotBlank()) {
            isCheckingUpdate = true
            updateResult = OtaUpdateManager.checkForUpdate()
            isCheckingUpdate = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Motorola Tweaks", fontWeight = FontWeight.SemiBold)
                        Text(
                            "System & Quick Settings Tools",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { refreshAll() }, enabled = !isBusy) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh status")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ShizukuStatusCard(
                running = shizukuRunning,
                authorized = shizukuAuthorized,
                onGrantClick = { ShizukuManager.requestPermission() },
                onOpenShizukuClick = { openShizukuApp(context) },
                onRefreshClick = { refreshAll() }
            )

            NetworkModeCard(
                enabled = shizukuRunning && shizukuAuthorized && !isBusy,
                tileEnabled = tileEnabled,
                onTileEnabledChange = { newEnabled ->
                    scope.launch {
                        isBusy = true
                        tileEnabled = NetworkModeManager.setTileEnabled(context, newEnabled)
                        if (tileEnabled) {
                            NetworkModeTileService.requestTileUpdate(context)
                        }
                        isBusy = false
                    }
                },
                status = networkStatus,
                simPreference = simPreference,
                onSimPreferenceChange = { pref ->
                    simPreference = pref
                    NetworkModeManager.setSimSlotPreference(context, pref)
                    refreshAll()
                },
                onSelectMode = { target ->
                    scope.launch {
                        isBusy = true
                        networkStatus = NetworkModeManager.setNetworkMode(context, target)
                        NetworkModeTileService.requestTileUpdate(context)
                        isBusy = false
                    }
                },
                onAddTileClick = {
                    requestAddQuickSettingsTile(
                        context = context,
                        serviceClass = NetworkModeTileService::class.java,
                        label = "5G / 4G",
                        iconRes = R.drawable.ic_network_5g
                    )
                }
            )

            MobileDataCard(
                enabled = shizukuRunning && shizukuAuthorized && !isBusy,
                tileEnabled = dataTileEnabled,
                onTileEnabledChange = { newEnabled ->
                    scope.launch {
                        isBusy = true
                        dataTileEnabled = MobileDataManager.setTileEnabled(context, newEnabled)
                        systemCellTilePresent = MobileDataManager.isSystemCellTilePresent(context)
                        if (dataTileEnabled) {
                            MobileDataTileService.requestTileUpdate(context)
                        }
                        isBusy = false
                    }
                },
                status = mobileDataStatus,
                systemCellTilePresent = systemCellTilePresent,
                wasSystemCellReplaced = MobileDataManager.wasSystemCellReplaced(context),
                onToggleData = { enable ->
                    scope.launch {
                        isBusy = true
                        mobileDataStatus = MobileDataManager.setMobileDataEnabled(context, enable)
                        MobileDataTileService.requestTileUpdate(context)
                        isBusy = false
                    }
                },
                onReplaceSystemTileClick = {
                    scope.launch {
                        isBusy = true
                        val ok = MobileDataManager.replaceSystemCellTile(context)
                        dataTileEnabled = MobileDataManager.isTileEnabled(context)
                        systemCellTilePresent = MobileDataManager.isSystemCellTilePresent(context)
                        MobileDataTileService.requestTileUpdate(context)
                        isBusy = false
                        Toast.makeText(
                            context,
                            if (ok) "Replaced built-in Mobile Data tile in Quick Settings."
                            else "Failed to update Quick Settings tiles.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onRestoreSystemTileClick = {
                    scope.launch {
                        isBusy = true
                        val ok = MobileDataManager.restoreSystemCellTile(context)
                        systemCellTilePresent = MobileDataManager.isSystemCellTilePresent(context)
                        isBusy = false
                        Toast.makeText(
                            context,
                            if (ok) "Restored built-in Mobile Data tile."
                            else "Failed to restore built-in tile.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onAddTileClick = {
                    requestAddQuickSettingsTile(
                        context = context,
                        serviceClass = MobileDataTileService::class.java,
                        label = context.getString(R.string.tile_mobile_data_label),
                        iconRes = R.drawable.ic_mobile_data_on
                    )
                }
            )

            AutoBrightnessCard(
                enabled = ((shizukuRunning && shizukuAuthorized) || autoBrightnessStatus.hasWriteSettings) && !isBusy,
                tileEnabled = autoBrightnessTileEnabled,
                onTileEnabledChange = { newEnabled ->
                    scope.launch {
                        isBusy = true
                        autoBrightnessTileEnabled = AutoBrightnessManager.setTileEnabled(context, newEnabled)
                        if (autoBrightnessTileEnabled) {
                            AutoBrightnessTileService.requestTileUpdate(context)
                        }
                        isBusy = false
                    }
                },
                status = autoBrightnessStatus,
                onToggleAutoBrightness = { enable ->
                    scope.launch {
                        isBusy = true
                        autoBrightnessStatus = AutoBrightnessManager.setAutoBrightnessEnabled(context, enable)
                        AutoBrightnessTileService.requestTileUpdate(context)
                        isBusy = false
                    }
                },
                onGrantWriteSettingsClick = {
                    AutoBrightnessManager.openWriteSettingsPermission(context)
                },
                onAddTileClick = {
                    requestAddQuickSettingsTile(
                        context = context,
                        serviceClass = AutoBrightnessTileService::class.java,
                        label = context.getString(R.string.tile_auto_brightness_label),
                        iconRes = R.drawable.ic_brightness_auto
                    )
                }
            )

            CompassCard(
                settings = compassSettings,
                isBusy = isBusy,
                onOpenCompassClick = { CompassManager.openCompass(context) },
                onAppIconEnabledChange = { enabled ->
                    CompassManager.setAppIconEnabled(context, enabled)
                    compassSettings = CompassManager.getSettings(context)
                },
                onWidgetEnabledChange = { enabled ->
                    CompassManager.setWidgetEnabled(context, enabled)
                    compassSettings = CompassManager.getSettings(context)
                },
                onPinWidgetClick = {
                    val requested = CompassManager.requestPinWidget(context)
                    if (!requested) {
                        Toast.makeText(
                            context,
                            "Long-press your home screen and add the Compass widget.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                onTileEnabledChange = { enabled ->
                    scope.launch {
                        isBusy = true
                        CompassManager.setTileEnabled(context, enabled)
                        compassSettings = CompassManager.getSettings(context)
                        if (enabled) {
                            CompassTileService.requestTileUpdate(context)
                        }
                        isBusy = false
                    }
                },
                onAddTileClick = {
                    requestAddQuickSettingsTile(
                        context = context,
                        serviceClass = CompassTileService::class.java,
                        label = context.getString(R.string.tile_compass_label),
                        iconRes = R.drawable.ic_compass_tile
                    )
                },
                onTrueNorthChange = { enabled ->
                    CompassManager.setTrueNorthEnabled(context, enabled)
                    compassSettings = CompassManager.getSettings(context)
                    if (enabled && !compassSettings.hasLocationPermission) {
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                },
                onRequestLocationClick = {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                },
                onSmoothingChange = { smoothing ->
                    CompassManager.setSmoothing(context, smoothing)
                    compassSettings = CompassManager.getSettings(context)
                },
                onHapticsChange = { enabled ->
                    CompassManager.setHapticsEnabled(context, enabled)
                    compassSettings = CompassManager.getSettings(context)
                }
            )

            OtaUpdatesCard(
                updateResult = updateResult,
                isChecking = isCheckingUpdate,
                downloadProgress = downloadProgress,
                downloadedApk = downloadedApk,
                onCheckClick = {
                    scope.launch {
                        isCheckingUpdate = true
                        downloadedApk = null
                        downloadProgress = null
                        updateResult = OtaUpdateManager.checkForUpdate()
                        isCheckingUpdate = false
                    }
                },
                onDownloadAndInstallClick = { downloadUrl ->
                    scope.launch {
                        downloadProgress = 0f
                        val result = OtaUpdateManager.downloadApk(context, downloadUrl) { p ->
                            downloadProgress = p
                        }
                        downloadProgress = null
                        result.onSuccess { file ->
                            downloadedApk = file
                            val started = OtaUpdateManager.installApk(context, file)
                            if (!started) {
                                Toast.makeText(
                                    context,
                                    "Allow 'Install unknown apps', then tap Install again.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }.onFailure { err ->
                            Toast.makeText(
                                context,
                                err.message ?: "Download failed",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                },
                onInstallDownloadedClick = { file ->
                    val started = OtaUpdateManager.installApk(context, file)
                    if (!started) {
                        Toast.makeText(
                            context,
                            "Allow 'Install unknown apps', then tap Install again.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            )
        }
    }
}

@Composable
private fun ShizukuStatusCard(
    running: Boolean,
    authorized: Boolean,
    onGrantClick: () -> Unit,
    onOpenShizukuClick: () -> Unit,
    onRefreshClick: () -> Unit
) {
    val containerColor = when {
        running && authorized -> MaterialTheme.colorScheme.primaryContainer
        running -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = when {
                        running && authorized -> Icons.Rounded.CheckCircle
                        running -> Icons.Rounded.Security
                        else -> Icons.Rounded.ErrorOutline
                    },
                    contentDescription = null
                )
                Text(
                    text = when {
                        running && authorized -> "Shizuku Connected"
                        running -> "Shizuku Permission Required"
                        else -> "Shizuku Not Running"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Text(
                text = when {
                    running && authorized ->
                        "Privileged telephony access is active. Your Mobile Data and 5G / 4G tiles are ready."
                    running ->
                        "Shizuku is running. Grant permission so Motorola Tweaks can toggle mobile data and network modes."
                    else ->
                        "Start Shizuku via Wireless Debugging, then tap Refresh or open Shizuku."
                },
                style = MaterialTheme.typography.bodyMedium
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!running) {
                    Button(onClick = onOpenShizukuClick) {
                        Text("Open Shizuku")
                    }
                    OutlinedButton(onClick = onRefreshClick) {
                        Text("Refresh")
                    }
                } else if (!authorized) {
                    Button(onClick = onGrantClick) {
                        Text("Grant Permission")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NetworkModeCard(
    enabled: Boolean,
    tileEnabled: Boolean,
    onTileEnabledChange: (Boolean) -> Unit,
    status: NetworkStatus?,
    simPreference: SimSlotPreference,
    onSimPreferenceChange: (SimSlotPreference) -> Unit,
    onSelectMode: (NetworkMode) -> Unit,
    onAddTileClick: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
            ) {
                Icon(
                    imageVector = Icons.Rounded.NetworkCell,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Network Mode Tile (5G / 4G)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = status?.let {
                            val sim = it.simLabel ?: "SIM ${it.slotIndex + 1}"
                            "${it.mode.description} • $sim"
                        } ?: "Waiting for Shizuku connection",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (expanded) "Hide details" else "Show details"
                    )
                }
                Switch(
                    checked = tileEnabled,
                    onCheckedChange = onTileEnabledChange
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val modes = listOf(NetworkMode.FIVE_G to "5G", NetworkMode.LTE_4G to "4G (LTE)")
                        modes.forEachIndexed { index, (mode, label) ->
                            SegmentedButton(
                                selected = status?.mode == mode,
                                onClick = { onSelectMode(mode) },
                                enabled = enabled,
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size)
                            ) {
                                Text(label, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    if (status?.error != null) {
                        Text(
                            text = "Error: ${status.error}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    HorizontalDivider()

                    Text(
                        text = "Target SIM Slot",
                        style = MaterialTheme.typography.labelLarge
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SimSlotPreference.entries.forEach { pref ->
                            FilterChip(
                                selected = simPreference == pref,
                                onClick = { onSimPreferenceChange(pref) },
                                label = {
                                    Text(
                                        when (pref) {
                                            SimSlotPreference.AUTO -> "Auto"
                                            SimSlotPreference.SIM_1 -> "SIM 1"
                                            SimSlotPreference.SIM_2 -> "SIM 2"
                                        }
                                    )
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    FilledTonalButton(
                        onClick = onAddTileClick,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.AddToHomeScreen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Add 5G / 4G Tile to Quick Settings")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileDataCard(
    enabled: Boolean,
    tileEnabled: Boolean,
    onTileEnabledChange: (Boolean) -> Unit,
    status: MobileDataStatus,
    systemCellTilePresent: Boolean?,
    wasSystemCellReplaced: Boolean,
    onToggleData: (Boolean) -> Unit,
    onReplaceSystemTileClick: () -> Unit,
    onRestoreSystemTileClick: () -> Unit,
    onAddTileClick: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    val statusText = buildString {
        append(if (status.isEnabled) "On (No popup)" else "Off (No popup)")
        status.simLabel?.let { append(" • $it") }
        if (status.isAirplaneMode) append(" • Airplane mode")
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapVert,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "One-Tap Mobile Data (No Popup)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (expanded) "Hide details" else "Show details"
                    )
                }
                Switch(
                    checked = tileEnabled,
                    onCheckedChange = onTileEnabledChange
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Motorola's built-in Mobile Data tile hardcodes the \"Turn on mobile data?\" dialog. Use this Shizuku-powered tile for instant one-tap toggling with zero popup.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val options = listOf(true to "Mobile Data On", false to "Mobile Data Off")
                        options.forEachIndexed { index, (targetState, label) ->
                            SegmentedButton(
                                selected = status.isEnabled == targetState,
                                onClick = { onToggleData(targetState) },
                                enabled = enabled,
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size)
                            ) {
                                Text(label, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    if (status.error != null) {
                        Text(
                            text = "Error: ${status.error}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    HorizontalDivider()

                    if (systemCellTilePresent == true) {
                        Button(
                            onClick = onReplaceSystemTileClick,
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Replace Built-in Mobile Data Tile")
                        }
                    } else if (systemCellTilePresent == false || wasSystemCellReplaced) {
                        OutlinedButton(
                            onClick = onRestoreSystemTileClick,
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Restore Built-in Mobile Data Tile")
                        }
                    }

                    FilledTonalButton(
                        onClick = onAddTileClick,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.AddToHomeScreen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Add Mobile Data Tile to Quick Settings")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoBrightnessCard(
    enabled: Boolean,
    tileEnabled: Boolean,
    onTileEnabledChange: (Boolean) -> Unit,
    status: AutoBrightnessStatus,
    onToggleAutoBrightness: (Boolean) -> Unit,
    onGrantWriteSettingsClick: () -> Unit,
    onAddTileClick: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    val statusText = buildString {
        append(if (status.isAuto) "Auto" else "Manual")
        append(" • ${status.brightnessPercent}%")
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
            ) {
                Icon(
                    imageVector = Icons.Rounded.BrightnessAuto,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-Brightness Tile",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (expanded) "Hide details" else "Show details"
                    )
                }
                Switch(
                    checked = tileEnabled,
                    onCheckedChange = onTileEnabledChange
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val options = listOf(true to "Auto", false to "Manual")
                        options.forEachIndexed { index, (targetAuto, label) ->
                            SegmentedButton(
                                selected = status.isAuto == targetAuto,
                                onClick = { onToggleAutoBrightness(targetAuto) },
                                enabled = enabled,
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size)
                            ) {
                                Text(label, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    if (status.error != null) {
                        Text(
                            text = "Error: ${status.error}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (!status.hasWriteSettings) {
                        OutlinedButton(
                            onClick = onGrantWriteSettingsClick,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Allow Modify System Settings (Offline Fallback)")
                        }
                    }

                    FilledTonalButton(
                        onClick = onAddTileClick,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.AddToHomeScreen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Add Auto-Brightness Tile to Quick Settings")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompassCard(
    settings: CompassSettings,
    isBusy: Boolean,
    onOpenCompassClick: () -> Unit,
    onAppIconEnabledChange: (Boolean) -> Unit,
    onWidgetEnabledChange: (Boolean) -> Unit,
    onPinWidgetClick: () -> Unit,
    onTileEnabledChange: (Boolean) -> Unit,
    onAddTileClick: () -> Unit,
    onTrueNorthChange: (Boolean) -> Unit,
    onRequestLocationClick: () -> Unit,
    onSmoothingChange: (CompassSmoothing) -> Unit,
    onHapticsChange: (Boolean) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    val statusText = buildString {
        if (!settings.hasMagnetometer) {
            append("No magnetometer detected")
        } else {
            val activeParts = buildList {
                if (settings.appIconEnabled) add("App")
                if (settings.widgetEnabled) add("Widget")
                if (settings.tileEnabled) add("Tile")
            }
            append(
                if (activeParts.isEmpty()) "All entry points hidden"
                else activeParts.joinToString(" • ") + " enabled"
            )
            settings.lastAzimuthDeg?.let {
                append(" • ${CompassManager.formatDegreesAndCardinal(it)}")
            }
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Explore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Compass Sub-App",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (expanded) "Hide details" else "Show details"
                    )
                }
                Switch(
                    checked = settings.appIconEnabled,
                    onCheckedChange = onAppIconEnabledChange
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = onOpenCompassClick,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Explore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Open Compass")
                    }

                    HorizontalDivider()

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Launcher App Icon",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Show Compass as a standalone app in your app drawer",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.appIconEnabled,
                            onCheckedChange = onAppIconEnabledChange
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Home-Screen Widget",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Tap-to-refresh dial widget (zero background drain)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.widgetEnabled,
                            onCheckedChange = onWidgetEnabledChange
                        )
                    }

                    if (settings.widgetEnabled) {
                        FilledTonalButton(
                            onClick = onPinWidgetClick,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.AddToHomeScreen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Pin Compass Widget to Home Screen")
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Quick Settings Tile",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Launch Compass and view last heading from Quick Settings",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.tileEnabled,
                            enabled = !isBusy,
                            onCheckedChange = onTileEnabledChange
                        )
                    }

                    if (settings.tileEnabled) {
                        FilledTonalButton(
                            onClick = onAddTileClick,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.AddToHomeScreen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Add Compass Tile to Quick Settings")
                        }
                    }

                    HorizontalDivider()

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "True North (Declination)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Adjusts magnetic north using your location's declination",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.trueNorthEnabled,
                            onCheckedChange = onTrueNorthChange
                        )
                    }

                    if (settings.trueNorthEnabled && !settings.hasLocationPermission) {
                        OutlinedButton(
                            onClick = onRequestLocationClick,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Allow Location Permission for True North")
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Dial Smoothing",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            val options = CompassSmoothing.entries
                            options.forEachIndexed { index, option ->
                                SegmentedButton(
                                    selected = settings.smoothing == option,
                                    onClick = { onSmoothingChange(option) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = options.size
                                    )
                                ) {
                                    Text(option.label, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Cardinal Haptic Ticks",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Subtle vibration when crossing N / E / S / W",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.hapticsEnabled,
                            onCheckedChange = onHapticsChange
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OtaUpdatesCard(
    updateResult: UpdateCheckResult?,
    isChecking: Boolean,
    downloadProgress: Float?,
    downloadedApk: File?,
    onCheckClick: () -> Unit,
    onDownloadAndInstallClick: (String) -> Unit,
    onInstallDownloadedClick: (File) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "App Updates (OTA)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    val availableRelease = (updateResult as? UpdateCheckResult.Available)?.release
                    Text(
                        text = if (availableRelease != null) {
                            "Update available: v${availableRelease.versionName} (current: v${BuildConfig.VERSION_NAME})"
                        } else {
                            "Current version: v${BuildConfig.VERSION_NAME}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (availableRelease != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (expanded) "Hide details" else "Show details"
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val configuredSlug = OtaUpdateManager.getRepoSlug()
                    if (configuredSlug.isNotBlank()) {
                        Text(
                            text = "Source: github.com/$configuredSlug",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    when (val res = updateResult) {
                        is UpdateCheckResult.Available -> {
                            Text(
                                text = "Update available: v${res.release.versionName}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (res.release.releaseNotes.isNotBlank()) {
                                Text(
                                    text = res.release.releaseNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (downloadProgress != null) {
                                LinearProgressIndicator(
                                    progress = { downloadProgress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "Downloading… ${(downloadProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            } else if (downloadedApk != null && downloadedApk.exists()) {
                                Button(
                                    onClick = { onInstallDownloadedClick(downloadedApk) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Install v${res.release.versionName}")
                                }
                            } else {
                                Button(
                                    onClick = { onDownloadAndInstallClick(res.release.apkDownloadUrl) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Download & Install v${res.release.versionName}")
                                }
                            }
                        }

                        is UpdateCheckResult.UpToDate -> {
                            Text(
                                text = "You're up to date (v${res.currentVersion}).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        is UpdateCheckResult.Error -> {
                            Text(
                                text = res.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        null -> Unit
                    }

                    FilledTonalButton(
                        onClick = onCheckClick,
                        enabled = !isChecking && downloadProgress == null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isChecking) "Checking…" else "Check for Updates")
                    }
                }
            }
        }
    }
}

private fun openShizukuApp(context: Context) {
    val launchIntent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
    if (launchIntent != null) {
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)
    } else {
        Toast.makeText(
            context,
            "Shizuku app not installed. Install Shizuku from Play Store or GitHub.",
            Toast.LENGTH_LONG
        ).show()
    }
}

private fun requestAddQuickSettingsTile(
    context: Context,
    serviceClass: Class<*>,
    label: String,
    iconRes: Int
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val statusBarManager = context.getSystemService(StatusBarManager::class.java)
        val component = ComponentName(context, serviceClass)
        statusBarManager?.requestAddTileService(
            component,
            label,
            Icon.createWithResource(context, iconRes),
            context.mainExecutor
        ) { result ->
            val msg = when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                    "$label tile added to Quick Settings!"
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                    "$label tile is already in Quick Settings."
                else ->
                    "You can add the $label tile manually by editing Quick Settings."
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    } else {
        Toast.makeText(
            context,
            "Swipe down Quick Settings, tap Edit, and drag the $label tile.",
            Toast.LENGTH_LONG
        ).show()
    }
}
