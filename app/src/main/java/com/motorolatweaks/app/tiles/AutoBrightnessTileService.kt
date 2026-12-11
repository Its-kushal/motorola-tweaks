package com.motorolatweaks.app.tiles

import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.motorolatweaks.app.R
import com.motorolatweaks.app.shizuku.ShizukuManager
import com.motorolatweaks.app.tweaks.AutoBrightnessManager
import com.motorolatweaks.app.tweaks.AutoBrightnessStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AutoBrightnessTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val brightnessObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            refreshTileState()
        }
    }
    private var observerRegistered = false

    override fun onTileAdded() {
        super.onTileAdded()
        ShizukuManager.prewarm(applicationContext)
        refreshTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        ShizukuManager.prewarm(applicationContext)
        registerBrightnessObserver()
        refreshTileState()
    }

    override fun onStopListening() {
        unregisterBrightnessObserver()
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()

        if (!AutoBrightnessManager.canToggle(applicationContext)) {
            QsTileHelper.openMainActivityFromTile(this)
            return
        }

        serviceScope.launch {
            val updated = AutoBrightnessManager.toggleAutoBrightness(applicationContext)
            applyStatusToTile(updated)
        }
    }

    override fun onDestroy() {
        unregisterBrightnessObserver()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun refreshTileState() {
        val status = AutoBrightnessManager.getStatus(applicationContext)
        applyStatusToTile(status)
    }

    private fun applyStatusToTile(status: AutoBrightnessStatus) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.tile_auto_brightness_label)

        when {
            status.error != null -> {
                tile.state = if (status.isAuto) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.subtitle = status.error.take(24)
                tile.icon = Icon.createWithResource(
                    this,
                    if (status.isAuto) R.drawable.ic_brightness_auto else R.drawable.ic_brightness_manual
                )
            }

            !AutoBrightnessManager.canToggle(applicationContext) -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = "Tap to allow"
                tile.icon = Icon.createWithResource(
                    this,
                    if (status.isAuto) R.drawable.ic_brightness_auto else R.drawable.ic_brightness_manual
                )
            }

            status.isAuto -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = "Auto • ${status.brightnessPercent}%"
                tile.icon = Icon.createWithResource(this, R.drawable.ic_brightness_auto)
            }

            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = "Manual • ${status.brightnessPercent}%"
                tile.icon = Icon.createWithResource(this, R.drawable.ic_brightness_manual)
            }
        }
        tile.updateTile()
    }

    private fun registerBrightnessObserver() {
        if (observerRegistered) return
        val cr = contentResolver
        cr.registerContentObserver(
            Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE),
            false,
            brightnessObserver
        )
        cr.registerContentObserver(
            Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
            false,
            brightnessObserver
        )
        observerRegistered = true
    }

    private fun unregisterBrightnessObserver() {
        if (!observerRegistered) return
        runCatching { contentResolver.unregisterContentObserver(brightnessObserver) }
        observerRegistered = false
    }

    companion object {
        fun requestTileUpdate(context: Context) {
            requestListeningState(
                context,
                ComponentName(context, AutoBrightnessTileService::class.java)
            )
        }
    }
}
