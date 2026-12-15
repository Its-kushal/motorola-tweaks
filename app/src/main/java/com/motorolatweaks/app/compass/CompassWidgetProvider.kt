package com.motorolatweaks.app.compass

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.widget.RemoteViews
import com.motorolatweaks.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Date

class CompassWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId, isRefreshing = false)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_HEADING) {
            handleRefreshHeading(context)
        }
    }

    private fun handleRefreshHeading(context: Context) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        updateAllWidgets(appContext, isRefreshing = true)

        scope.launch {
            try {
                if (!CompassSensorEngine.hasMagnetometer(appContext)) {
                    return@launch
                }
                val reading = CompassSensorEngine.sampleSingleHeading(appContext)
                if (reading != null) {
                    val useTrueNorth = CompassManager.isTrueNorthEnabled(appContext)
                    val location = if (useTrueNorth) CompassManager.getBestLastLocation(appContext) else null
                    val declination = if (location != null) CompassManager.computeDeclinationDeg(location) else 0f
                    val finalAzimuth = CompassManager.normalizeDegrees(reading.magneticAzimuthDeg + declination)
                    CompassManager.saveLastHeading(
                        context = appContext,
                        azimuthDeg = finalAzimuth,
                        isTrueNorth = useTrueNorth && location != null
                    )
                    CompassManager.notifyTileAndWidget(appContext)
                }
            } finally {
                updateAllWidgets(appContext, isRefreshing = false)
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_REFRESH_HEADING = "com.motorolatweaks.app.compass.ACTION_REFRESH_HEADING"

        fun updateAllWidgets(context: Context, isRefreshing: Boolean = false) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, CompassWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            for (id in ids) {
                updateWidget(context, manager, id, isRefreshing)
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            isRefreshing: Boolean
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_compass)

            val hasMag = CompassSensorEngine.hasMagnetometer(context)
            val lastAzimuth = CompassManager.getLastAzimuth(context)
            val trueNorthRequested = CompassManager.isTrueNorthEnabled(context)
            val lastTrueNorth = CompassManager.wasLastReadingTrueNorth(context)
            val lastUpdatedMs = CompassManager.getLastUpdatedMs(context)

            val modeText = when {
                !hasMag -> "NO SENSOR"
                trueNorthRequested && lastTrueNorth -> "TRUE NORTH"
                else -> "MAGNETIC"
            }
            views.setTextViewText(R.id.widget_mode_label, modeText)

            val headingText = when {
                !hasMag -> "N/A"
                lastAzimuth != null -> CompassManager.formatDegreesAndCardinal(lastAzimuth)
                else -> "Tap ↻"
            }
            views.setTextViewText(R.id.widget_heading_text, headingText)

            val subtitleText = when {
                !hasMag -> "Unsupported"
                isRefreshing -> "Reading…"
                lastUpdatedMs > 0L -> DateFormat.getTimeFormat(context).format(Date(lastUpdatedMs))
                else -> "Tap ↻"
            }
            views.setTextViewText(R.id.widget_subtitle_text, subtitleText)

            val dialBitmap = CompassWidgetRenderer.renderDialBitmap(context, lastAzimuth)
            views.setImageViewBitmap(R.id.widget_dial_image, dialBitmap)

            val openIntent = Intent(context, CompassActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                1001,
                openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_dial_image, openPendingIntent)

            val refreshIntent = Intent(context, CompassWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_HEADING
            }
            val refreshPendingIntent = PendingIntent.getBroadcast(
                context,
                1002,
                refreshIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPendingIntent)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
