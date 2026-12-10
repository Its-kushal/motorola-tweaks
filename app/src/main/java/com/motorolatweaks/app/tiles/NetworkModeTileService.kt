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
import com.motorolatweaks.app.tweaks.NetworkMode
import com.motorolatweaks.app.tweaks.NetworkModeManager
import com.motorolatweaks.app.tweaks.NetworkStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class NetworkModeTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val networkModeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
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
        registerNetworkModeObserver()
        refreshTileState()
    }

    override fun onStopListening() {
        unregisterNetworkModeObserver()
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()

        if (!ShizukuManager.isShizukuRunning() || !ShizukuManager.hasPermission()) {
            QsTileHelper.openMainActivityFromTile(this)
            return
        }

        serviceScope.launch {
            qsTile?.let { tile ->
                tile.subtitle = "Switching…"
                tile.updateTile()
            }
            val updated = NetworkModeManager.toggleNetworkMode(applicationContext)
            applyStatusToTile(updated)
        }
    }

    override fun onDestroy() {
        unregisterNetworkModeObserver()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun refreshTileState() {
        if (!ShizukuManager.isShizukuRunning()) {
            updateUnavailableTile("Shizuku off")
            return
        }
        if (!ShizukuManager.hasPermission()) {
            updateUnavailableTile("Tap to allow")
            return
        }

        serviceScope.launch {
            val status = NetworkModeManager.getNetworkStatus(applicationContext)
            applyStatusToTile(status)
        }
    }

    private fun applyStatusToTile(status: NetworkStatus) {
        val tile = qsTile ?: return
        val carrierOrSim = status.simLabel ?: "SIM ${status.slotIndex + 1}"
        when (status.mode) {
            NetworkMode.FIVE_G -> {
                tile.label = "5G"
                tile.subtitle = "$carrierOrSim • 5G/LTE"
                tile.state = Tile.STATE_ACTIVE
                tile.icon = Icon.createWithResource(this, R.drawable.ic_network_5g)
            }

            NetworkMode.LTE_4G -> {
                tile.label = "4G"
                tile.subtitle = "$carrierOrSim • LTE"
                tile.state = Tile.STATE_INACTIVE
                tile.icon = Icon.createWithResource(this, R.drawable.ic_network_4g)
            }

            NetworkMode.UNKNOWN -> {
                tile.label = "5G / 4G"
                tile.subtitle = status.error?.take(24) ?: "Tap to setup"
                tile.state = Tile.STATE_INACTIVE
                tile.icon = Icon.createWithResource(this, R.drawable.ic_network_5g)
            }
        }
        tile.updateTile()
    }

    private fun updateUnavailableTile(reason: String) {
        val tile = qsTile ?: return
        tile.label = "5G / 4G"
        tile.subtitle = reason
        tile.state = Tile.STATE_INACTIVE
        tile.icon = Icon.createWithResource(this, R.drawable.ic_network_5g)
        tile.updateTile()
    }

    private fun registerNetworkModeObserver() {
        if (observerRegistered) return
        val cr = contentResolver
        cr.registerContentObserver(
            Settings.Global.getUriFor("preferred_network_mode"),
            false,
            networkModeObserver
        )
        val subId = NetworkModeManager.getEffectiveSubId(applicationContext)
        if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            cr.registerContentObserver(
                Settings.Global.getUriFor("preferred_network_mode$subId"),
                false,
                networkModeObserver
            )
        }
        observerRegistered = true
    }

    private fun unregisterNetworkModeObserver() {
        if (!observerRegistered) return
        runCatching { contentResolver.unregisterContentObserver(networkModeObserver) }
        observerRegistered = false
    }

    companion object {
        fun requestTileUpdate(context: Context) {
            requestListeningState(
                context,
                ComponentName(context, NetworkModeTileService::class.java)
            )
        }
    }
}
