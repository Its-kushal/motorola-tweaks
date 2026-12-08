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
import android.telephony.SubscriptionManager
import com.motorolatweaks.app.R
import com.motorolatweaks.app.shizuku.ShizukuManager
import com.motorolatweaks.app.tweaks.MobileDataManager
import com.motorolatweaks.app.tweaks.MobileDataStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MobileDataTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val dataObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            refreshTileState()
        }
    }
    private var observerRegistered = false

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        registerDataObserver()
        refreshTileState()
    }

    override fun onStopListening() {
        unregisterDataObserver()
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()

        if (!ShizukuManager.isShizukuRunning() || !ShizukuManager.hasPermission()) {
            QsTileHelper.openMainActivityFromTile(this)
            return
        }

        val current = MobileDataManager.getMobileDataStatus(applicationContext)
        qsTile?.let { tile ->
            tile.subtitle = if (current.isEnabled) "Turning off…" else "Turning on…"
            tile.updateTile()
        }

        serviceScope.launch {
            val updated = MobileDataManager.setMobileDataEnabled(
                applicationContext,
                !current.isEnabled
            )
            applyStatusToTile(updated)
        }
    }

    override fun onDestroy() {
        unregisterDataObserver()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun refreshTileState() {
        val status = MobileDataManager.getMobileDataStatus(applicationContext)
        applyStatusToTile(status)
    }

    private fun applyStatusToTile(status: MobileDataStatus) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.tile_mobile_data_label)

        when {
            status.error != null -> {
                tile.state = if (status.isEnabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.subtitle = status.error.take(24)
                tile.icon = Icon.createWithResource(
                    this,
                    if (status.isEnabled) R.drawable.ic_mobile_data_on else R.drawable.ic_mobile_data_off
                )
            }

            !ShizukuManager.isShizukuRunning() -> {
                tile.state = if (status.isEnabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.subtitle = "Shizuku off"
                tile.icon = Icon.createWithResource(
                    this,
                    if (status.isEnabled) R.drawable.ic_mobile_data_on else R.drawable.ic_mobile_data_off
                )
            }

            !ShizukuManager.hasPermission() -> {
                tile.state = if (status.isEnabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.subtitle = "Tap to allow"
                tile.icon = Icon.createWithResource(
                    this,
                    if (status.isEnabled) R.drawable.ic_mobile_data_on else R.drawable.ic_mobile_data_off
                )
            }

            status.isAirplaneMode -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = "Airplane mode"
                tile.icon = Icon.createWithResource(this, R.drawable.ic_mobile_data_off)
            }

            status.isEnabled -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = status.simLabel ?: "On"
                tile.icon = Icon.createWithResource(this, R.drawable.ic_mobile_data_on)
            }

            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = "Off"
                tile.icon = Icon.createWithResource(this, R.drawable.ic_mobile_data_off)
            }
        }
        tile.updateTile()
    }

    private fun registerDataObserver() {
        if (observerRegistered) return
        val cr = contentResolver
        cr.registerContentObserver(Settings.Global.getUriFor("mobile_data"), false, dataObserver)
        val subId = runCatching { SubscriptionManager.getDefaultDataSubscriptionId() }
            .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            cr.registerContentObserver(
                Settings.Global.getUriFor("mobile_data$subId"),
                false,
                dataObserver
            )
        }
        observerRegistered = true
    }

    private fun unregisterDataObserver() {
        if (!observerRegistered) return
        runCatching { contentResolver.unregisterContentObserver(dataObserver) }
        observerRegistered = false
    }

    companion object {
        fun requestTileUpdate(context: Context) {
            requestListeningState(
                context,
                ComponentName(context, MobileDataTileService::class.java)
            )
        }
    }
}
