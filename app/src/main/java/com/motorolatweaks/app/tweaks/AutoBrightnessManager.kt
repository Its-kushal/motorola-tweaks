package com.motorolatweaks.app.tweaks

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.motorolatweaks.app.shizuku.ShizukuManager
import com.motorolatweaks.app.tiles.QsTileHelper
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

data class AutoBrightnessStatus(
    val isAuto: Boolean,
    val brightnessPercent: Int,
    val hasWriteSettings: Boolean,
    val error: String? = null
)

object AutoBrightnessManager {

    private const val PREFS_NAME = "motorola_tweaks_prefs"
    private const val KEY_TILE_ENABLED = "auto_brightness_tile_enabled"
    private const val KEY_TILE_SAVED_INDEX = "auto_brightness_tile_saved_index"

    const val SERVICE_CLASS_NAME = "com.motorolatweaks.app.tiles.AutoBrightnessTileService"
    const val QS_TILE_SPEC = "custom(com.motorolatweaks.app/.tiles.AutoBrightnessTileService)"

    fun isTileEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_TILE_ENABLED, true)
    }

    suspend fun setTileEnabled(context: Context, enabled: Boolean): Boolean {
        return QsTileHelper.setTileComponentEnabled(
            context = context,
            serviceClassName = SERVICE_CLASS_NAME,
            qsTileSpec = QS_TILE_SPEC,
            prefKeyEnabled = KEY_TILE_ENABLED,
            prefKeySavedIndex = KEY_TILE_SAVED_INDEX,
            enabled = enabled
        )
    }

    fun canToggle(context: Context): Boolean {
        return ShizukuManager.hasPermission() || Settings.System.canWrite(context)
    }

    fun openWriteSettingsPermission(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_WRITE_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun getStatus(context: Context): AutoBrightnessStatus {
        val cr = context.contentResolver
        val mode = Settings.System.getInt(
            cr,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        )
        val rawBrightness = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
        val percent = ((rawBrightness / 255f) * 100f).roundToInt().coerceIn(0, 100)

        return AutoBrightnessStatus(
            isAuto = mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
            brightnessPercent = percent,
            hasWriteSettings = Settings.System.canWrite(context)
        )
    }

    suspend fun setAutoBrightnessEnabled(context: Context, enable: Boolean): AutoBrightnessStatus {
        val current = getStatus(context)
        val targetMode = if (enable) {
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        } else {
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        }

        if (ShizukuManager.isShizukuRunning() && ShizukuManager.hasPermission()) {
            val res = ShizukuManager.executeCommand(
                context,
                "settings", "put", "system", "screen_brightness_mode", targetMode.toString()
            )
            if (res.success) {
                repeat(6) {
                    val updated = getStatus(context)
                    if (updated.isAuto == enable) return updated
                    delay(50L)
                }
                return getStatus(context)
            }
            if (!Settings.System.canWrite(context)) {
                return current.copy(
                    error = res.output.ifBlank { "Failed to update brightness mode (exit ${res.exitCode})" }
                )
            }
        }

        if (Settings.System.canWrite(context)) {
            val ok = runCatching {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    targetMode
                )
            }.getOrDefault(false)
            return if (ok) {
                getStatus(context)
            } else {
                current.copy(error = "Failed to write SCREEN_BRIGHTNESS_MODE")
            }
        }

        return current.copy(error = "Start Shizuku or allow Modify system settings")
    }

    suspend fun toggleAutoBrightness(context: Context): AutoBrightnessStatus {
        val current = getStatus(context)
        return setAutoBrightnessEnabled(context, !current.isAuto)
    }
}
