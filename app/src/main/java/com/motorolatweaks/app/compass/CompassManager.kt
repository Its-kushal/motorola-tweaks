package com.motorolatweaks.app.compass

import android.Manifest
import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.GeomagneticField
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.motorolatweaks.app.MainActivity
import com.motorolatweaks.app.tiles.CompassTileService
import com.motorolatweaks.app.tiles.QsTileHelper
import kotlin.math.roundToInt

enum class CompassSmoothing(val label: String, val alpha: Float) {
    RESPONSIVE("Responsive", 0.38f),
    BALANCED("Balanced", 0.20f),
    SMOOTH("Smooth", 0.10f);

    companion object {
        fun fromName(name: String?): CompassSmoothing {
            return entries.firstOrNull { it.name == name } ?: BALANCED
        }
    }
}

data class CompassSettings(
    val appIconEnabled: Boolean,
    val widgetEnabled: Boolean,
    val tileEnabled: Boolean,
    val trueNorthEnabled: Boolean,
    val smoothing: CompassSmoothing,
    val hapticsEnabled: Boolean,
    val hasLocationPermission: Boolean,
    val hasMagnetometer: Boolean,
    val lastAzimuthDeg: Float?,
    val lastUpdatedMs: Long
)

object CompassManager {

    private const val PREFS_NAME = "motorola_tweaks_prefs"

    private const val KEY_APP_ICON_ENABLED = "compass_app_icon_enabled"
    private const val KEY_WIDGET_ENABLED = "compass_widget_enabled"
    private const val KEY_TILE_ENABLED = "compass_tile_enabled"
    private const val KEY_TILE_SAVED_INDEX = "compass_tile_saved_index"
    private const val KEY_TRUE_NORTH = "compass_true_north"
    private const val KEY_SMOOTHING = "compass_smoothing"
    private const val KEY_HAPTICS = "compass_haptics"
    private const val KEY_LAST_AZIMUTH = "compass_last_azimuth"
    private const val KEY_LAST_TRUE_NORTH = "compass_last_true_north"
    private const val KEY_LAST_UPDATED_MS = "compass_last_updated_ms"

    const val LAUNCHER_ALIAS_CLASS = "com.motorolatweaks.app.CompassLauncher"
    const val WIDGET_PROVIDER_CLASS = "com.motorolatweaks.app.compass.CompassWidgetProvider"
    const val TILE_SERVICE_CLASS = "com.motorolatweaks.app.tiles.CompassTileService"
    const val QS_TILE_SPEC = "custom(com.motorolatweaks.app/.tiles.CompassTileService)"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAppIconEnabled(context: Context): Boolean {
        val state = context.packageManager.getComponentEnabledSetting(
            ComponentName(context.packageName, LAUNCHER_ALIAS_CLASS)
        )
        return when (state) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
            else -> prefs(context).getBoolean(KEY_APP_ICON_ENABLED, true)
        }
    }

    fun setAppIconEnabled(context: Context, enabled: Boolean): Boolean {
        val component = ComponentName(context.packageName, LAUNCHER_ALIAS_CLASS)
        context.packageManager.setComponentEnabledSetting(
            component,
            if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            },
            PackageManager.DONT_KILL_APP
        )
        prefs(context).edit().putBoolean(KEY_APP_ICON_ENABLED, enabled).apply()
        return enabled
    }

    fun isWidgetEnabled(context: Context): Boolean {
        val state = context.packageManager.getComponentEnabledSetting(
            ComponentName(context.packageName, WIDGET_PROVIDER_CLASS)
        )
        return when (state) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
            else -> prefs(context).getBoolean(KEY_WIDGET_ENABLED, true)
        }
    }

    fun setWidgetEnabled(context: Context, enabled: Boolean): Boolean {
        val component = ComponentName(context.packageName, WIDGET_PROVIDER_CLASS)
        context.packageManager.setComponentEnabledSetting(
            component,
            if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            },
            PackageManager.DONT_KILL_APP
        )
        prefs(context).edit().putBoolean(KEY_WIDGET_ENABLED, enabled).apply()
        if (enabled) {
            CompassWidgetProvider.updateAllWidgets(context)
        }
        return enabled
    }

    fun isTileEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_TILE_ENABLED, true)
    }

    suspend fun setTileEnabled(context: Context, enabled: Boolean): Boolean {
        return QsTileHelper.setTileComponentEnabled(
            context = context,
            serviceClassName = TILE_SERVICE_CLASS,
            qsTileSpec = QS_TILE_SPEC,
            prefKeyEnabled = KEY_TILE_ENABLED,
            prefKeySavedIndex = KEY_TILE_SAVED_INDEX,
            enabled = enabled
        )
    }

    fun isTrueNorthEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TRUE_NORTH, false)

    fun setTrueNorthEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TRUE_NORTH, enabled).apply()
        CompassWidgetProvider.updateAllWidgets(context)
    }

    fun getSmoothing(context: Context): CompassSmoothing =
        CompassSmoothing.fromName(prefs(context).getString(KEY_SMOOTHING, null))

    fun setSmoothing(context: Context, smoothing: CompassSmoothing) {
        prefs(context).edit().putString(KEY_SMOOTHING, smoothing.name).apply()
    }

    fun isHapticsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTICS, true)

    fun setHapticsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTICS, enabled).apply()
    }

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun saveLastHeading(context: Context, azimuthDeg: Float, isTrueNorth: Boolean) {
        val normalized = normalizeDegrees(azimuthDeg)
        prefs(context).edit()
            .putFloat(KEY_LAST_AZIMUTH, normalized)
            .putBoolean(KEY_LAST_TRUE_NORTH, isTrueNorth)
            .putLong(KEY_LAST_UPDATED_MS, System.currentTimeMillis())
            .apply()
    }

    fun getLastAzimuth(context: Context): Float? {
        val value = prefs(context).getFloat(KEY_LAST_AZIMUTH, -1f)
        return if (value >= 0f) value else null
    }

    fun wasLastReadingTrueNorth(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LAST_TRUE_NORTH, false)

    fun getLastUpdatedMs(context: Context): Long =
        prefs(context).getLong(KEY_LAST_UPDATED_MS, 0L)

    fun getSettings(context: Context): CompassSettings {
        return CompassSettings(
            appIconEnabled = isAppIconEnabled(context),
            widgetEnabled = isWidgetEnabled(context),
            tileEnabled = isTileEnabled(context),
            trueNorthEnabled = isTrueNorthEnabled(context),
            smoothing = getSmoothing(context),
            hapticsEnabled = isHapticsEnabled(context),
            hasLocationPermission = hasLocationPermission(context),
            hasMagnetometer = CompassSensorEngine.hasMagnetometer(context),
            lastAzimuthDeg = getLastAzimuth(context),
            lastUpdatedMs = getLastUpdatedMs(context)
        )
    }

    fun openCompass(context: Context) {
        val intent = Intent(context, CompassActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        context.startActivity(intent)
    }

    fun openTweaksSettings(context: Context) {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        context.startActivity(intent)
    }

    fun requestPinWidget(context: Context): Boolean {
        if (!isWidgetEnabled(context)) return false
        val appWidgetManager = AppWidgetManager.getInstance(context)
        if (!appWidgetManager.isRequestPinAppWidgetSupported) return false
        val provider = ComponentName(context, CompassWidgetProvider::class.java)
        return appWidgetManager.requestPinAppWidget(provider, null, null)
    }

    @SuppressLint("MissingPermission")
    fun getBestLastLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        return best
    }

    fun computeDeclinationDeg(location: Location): Float {
        val field = GeomagneticField(
            location.latitude.toFloat(),
            location.longitude.toFloat(),
            location.altitude.toFloat(),
            System.currentTimeMillis()
        )
        return field.declination
    }

    fun normalizeDegrees(deg: Float): Float {
        val mod = deg % 360f
        return if (mod < 0f) mod + 360f else mod
    }

    fun formatCardinal8(degrees: Float): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val index = ((normalizeDegrees(degrees) + 22.5f) / 45f).toInt() % 8
        return dirs[index]
    }

    fun formatCardinal16(degrees: Float): String {
        val dirs = arrayOf(
            "N", "NNE", "NE", "ENE",
            "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW",
            "W", "WNW", "NW", "NNW"
        )
        val index = ((normalizeDegrees(degrees) + 11.25f) / 22.5f).toInt() % 16
        return dirs[index]
    }

    fun formatDegreesAndCardinal(degrees: Float): String {
        val rounded = normalizeDegrees(degrees).roundToInt() % 360
        return "${rounded}° ${formatCardinal8(degrees)}"
    }

    fun notifyTileAndWidget(context: Context) {
        CompassWidgetProvider.updateAllWidgets(context)
        CompassTileService.requestTileUpdate(context)
    }
}
