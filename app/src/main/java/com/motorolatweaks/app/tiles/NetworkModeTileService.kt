package com.motorolatweaks.app.tiles

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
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

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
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
        when (status.mode) {
            NetworkMode.FIVE_G -> {
                tile.label = "5G"
                tile.subtitle = "SIM ${status.slotIndex + 1} • 5G/LTE"
                tile.state = Tile.STATE_ACTIVE
                tile.icon = Icon.createWithResource(this, R.drawable.ic_network_5g)
            }

            NetworkMode.LTE_4G -> {
                tile.label = "4G"
                tile.subtitle = "SIM ${status.slotIndex + 1} • LTE"
                tile.state = Tile.STATE_ACTIVE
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

    companion object {
        fun requestTileUpdate(context: Context) {
            requestListeningState(
                context,
                ComponentName(context, NetworkModeTileService::class.java)
            )
        }
    }
}
