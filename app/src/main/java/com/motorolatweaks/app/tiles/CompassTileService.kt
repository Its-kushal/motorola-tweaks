package com.motorolatweaks.app.tiles

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.motorolatweaks.app.R
import com.motorolatweaks.app.compass.CompassActivity
import com.motorolatweaks.app.compass.CompassManager

class CompassTileService : TileService() {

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
        QsTileHelper.openActivityFromTile(this, CompassActivity::class.java)
    }

    private fun refreshTileState() {
        val tile = qsTile ?: return
        val lastAzimuth = CompassManager.getLastAzimuth(applicationContext)
        tile.label = getString(R.string.tile_compass_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_compass_tile)
        tile.state = Tile.STATE_INACTIVE
        tile.subtitle = if (lastAzimuth != null) {
            CompassManager.formatDegreesAndCardinal(lastAzimuth)
        } else {
            "Tap to open"
        }
        tile.updateTile()
    }

    companion object {
        fun requestTileUpdate(context: Context) {
            requestListeningState(
                context,
                ComponentName(context, CompassTileService::class.java)
            )
        }
    }
}
