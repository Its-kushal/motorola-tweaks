package com.motorolatweaks.app.tiles

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.TileService
import com.motorolatweaks.app.MainActivity
import com.motorolatweaks.app.shizuku.ShizukuManager

object QsTileHelper {

    private const val PREFS_NAME = "motorola_tweaks_prefs"

    suspend fun readQsTiles(context: Context): MutableList<String>? {
        if (!ShizukuManager.hasPermission()) return null
        val res = ShizukuManager.executeCommand(context, "settings", "get", "secure", "sysui_qs_tiles")
        if (!res.success || res.output.isBlank() || res.output == "null") return null
        return res.output.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
    }

    suspend fun writeQsTiles(context: Context, tiles: List<String>): Boolean {
        if (!ShizukuManager.hasPermission()) return false
        val res = ShizukuManager.executeCommand(
            context,
            "settings", "put", "secure", "sysui_qs_tiles", tiles.joinToString(",")
        )
        return res.success
    }

    suspend fun setTileComponentEnabled(
        context: Context,
        serviceClassName: String,
        qsTileSpec: String,
        prefKeyEnabled: String,
        prefKeySavedIndex: String,
        enabled: Boolean
    ): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pm = context.packageManager
        val component = ComponentName(context.packageName, serviceClassName)

        if (!enabled) {
            val tiles = readQsTiles(context)
            if (tiles != null) {
                val idx = tiles.indexOf(qsTileSpec)
                if (idx >= 0) {
                    prefs.edit().putInt(prefKeySavedIndex, idx).apply()
                    tiles.removeAt(idx)
                    writeQsTiles(context, tiles)
                }
            }
            pm.setComponentEnabledSetting(
                component,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
            prefs.edit().putBoolean(prefKeyEnabled, false).apply()
        } else {
            pm.setComponentEnabledSetting(
                component,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            prefs.edit().putBoolean(prefKeyEnabled, true).apply()

            val tiles = readQsTiles(context)
            if (tiles != null) {
                val savedIdx = prefs.getInt(prefKeySavedIndex, -1)
                tiles.removeAll { it == qsTileSpec }
                if (savedIdx >= 0) {
                    tiles.add(savedIdx.coerceIn(0, tiles.size), qsTileSpec)
                } else {
                    tiles.add(qsTileSpec)
                }
                writeQsTiles(context, tiles)
            }
        }
        return enabled
    }

    fun openMainActivityFromTile(tileService: TileService) {
        openActivityFromTile(tileService, MainActivity::class.java)
    }

    fun openActivityFromTile(tileService: TileService, activityClass: Class<*>) {
        val intent = Intent(tileService, activityClass).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                tileService,
                activityClass.name.hashCode(),
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            tileService.startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            tileService.startActivityAndCollapse(intent)
        }
    }
}
