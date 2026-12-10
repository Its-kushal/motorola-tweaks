package com.motorolatweaks.app.tweaks

import android.content.Context
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import com.motorolatweaks.app.shizuku.ShizukuManager
import com.motorolatweaks.app.tiles.QsTileHelper
import kotlinx.coroutines.delay

data class MobileDataStatus(
    val isEnabled: Boolean,
    val simLabel: String?,
    val slotIndex: Int,
    val subId: Int,
    val isAirplaneMode: Boolean,
    val error: String? = null
)

object MobileDataManager {

    private const val PREFS_NAME = "motorola_tweaks_prefs"
    private const val KEY_TILE_ENABLED = "mobile_data_tile_enabled"
    private const val KEY_TILE_SAVED_INDEX = "mobile_data_tile_saved_index"
    private const val KEY_REPLACED_SYSTEM_CELL = "mobile_data_replaced_system_cell"

    const val SERVICE_CLASS_NAME = "com.motorolatweaks.app.tiles.MobileDataTileService"
    const val SYSTEM_CELL_TILE_SPEC = "cell"
    const val CUSTOM_DATA_TILE_SPEC = "custom(com.motorolatweaks.app/.tiles.MobileDataTileService)"

    fun isTileEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_TILE_ENABLED, true)
    }

    fun wasSystemCellReplaced(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_REPLACED_SYSTEM_CELL, false)
    }

    suspend fun setTileEnabled(context: Context, enabled: Boolean): Boolean {
        if (!enabled && wasSystemCellReplaced(context)) {
            restoreSystemCellTile(context)
        }
        return QsTileHelper.setTileComponentEnabled(
            context = context,
            serviceClassName = SERVICE_CLASS_NAME,
            qsTileSpec = CUSTOM_DATA_TILE_SPEC,
            prefKeyEnabled = KEY_TILE_ENABLED,
            prefKeySavedIndex = KEY_TILE_SAVED_INDEX,
            enabled = enabled
        )
    }

    suspend fun isSystemCellTilePresent(context: Context): Boolean? {
        val tiles = QsTileHelper.readQsTiles(context) ?: return null
        return tiles.contains(SYSTEM_CELL_TILE_SPEC)
    }

    suspend fun replaceSystemCellTile(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!isTileEnabled(context)) {
            setTileEnabled(context, true)
        }
        val tiles = QsTileHelper.readQsTiles(context) ?: return false

        val cellIdx = tiles.indexOf(SYSTEM_CELL_TILE_SPEC)
        tiles.removeAll { it == CUSTOM_DATA_TILE_SPEC }

        if (cellIdx >= 0) {
            val targetIdx = cellIdx.coerceIn(0, tiles.size)
            tiles.remove(SYSTEM_CELL_TILE_SPEC)
            tiles.add(targetIdx.coerceIn(0, tiles.size), CUSTOM_DATA_TILE_SPEC)
        } else if (!tiles.contains(CUSTOM_DATA_TILE_SPEC)) {
            val wifiIdx = tiles.indexOf("wifi")
            val insertAt = if (wifiIdx >= 0) (wifiIdx + 1).coerceAtMost(tiles.size) else 0
            tiles.add(insertAt, CUSTOM_DATA_TILE_SPEC)
        }

        val ok = QsTileHelper.writeQsTiles(context, tiles)
        if (ok && cellIdx >= 0) {
            prefs.edit().putBoolean(KEY_REPLACED_SYSTEM_CELL, true).apply()
        }
        return ok
    }

    suspend fun restoreSystemCellTile(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val tiles = QsTileHelper.readQsTiles(context) ?: return false

        if (!tiles.contains(SYSTEM_CELL_TILE_SPEC)) {
            val customIdx = tiles.indexOf(CUSTOM_DATA_TILE_SPEC)
            if (customIdx >= 0) {
                tiles[customIdx] = SYSTEM_CELL_TILE_SPEC
            } else {
                val wifiIdx = tiles.indexOf("wifi")
                val insertAt = if (wifiIdx >= 0) (wifiIdx + 1).coerceAtMost(tiles.size) else 0
                tiles.add(insertAt, SYSTEM_CELL_TILE_SPEC)
            }
            if (!QsTileHelper.writeQsTiles(context, tiles)) {
                return false
            }
        }
        prefs.edit().putBoolean(KEY_REPLACED_SYSTEM_CELL, false).apply()
        return true
    }

    fun resolveDefaultDataSubId(context: Context): Int {
        val defaultSubId = runCatching { SubscriptionManager.getDefaultDataSubscriptionId() }
            .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            return defaultSubId
        }
        val activeSubId = runCatching { SubscriptionManager.getActiveDataSubscriptionId() }
            .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (activeSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            return activeSubId
        }
        val subMgr = context.getSystemService(SubscriptionManager::class.java)
        for (slot in 0..1) {
            val subId = runCatching { subMgr?.getSubscriptionIds(slot)?.firstOrNull() }.getOrNull()
            if (subId != null && subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                return subId
            }
        }
        return SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    fun getMobileDataStatus(context: Context): MobileDataStatus {
        val cr = context.contentResolver
        val isAirplane = Settings.Global.getInt(cr, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        val subId = resolveDefaultDataSubId(context)
        val slotIndex = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            runCatching { SubscriptionManager.getSlotIndex(subId) }
                .getOrDefault(0)
                .let { if (it in 0..1) it else 0 }
        } else {
            0
        }

        val telephony = context.getSystemService(TelephonyManager::class.java)
        val subTelephony = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            runCatching { telephony?.createForSubscriptionId(subId) }.getOrNull() ?: telephony
        } else {
            telephony
        }

        val simLabel = runCatching {
            subTelephony?.simOperatorName?.takeIf { it.isNotBlank() }
                ?: subTelephony?.networkOperatorName?.takeIf { it.isNotBlank() }
        }.getOrNull()

        val enabled = readDataEnabled(context, subId, subTelephony)
        return MobileDataStatus(
            isEnabled = enabled,
            simLabel = simLabel,
            slotIndex = slotIndex,
            subId = subId,
            isAirplaneMode = isAirplane
        )
    }

    private fun readDataEnabled(
        context: Context,
        subId: Int,
        subTelephony: TelephonyManager?
    ): Boolean {
        val userReasonEnabled = runCatching {
            subTelephony?.isDataEnabledForReason(TelephonyManager.DATA_ENABLED_REASON_USER)
        }.getOrNull()
        if (userReasonEnabled != null) {
            return userReasonEnabled
        }
        val fromTelephony = runCatching { subTelephony?.isDataEnabled }.getOrNull()
        if (fromTelephony != null) {
            return fromTelephony
        }
        val cr = context.contentResolver
        if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            val perSub = Settings.Global.getInt(cr, "mobile_data$subId", -1)
            if (perSub != -1) return perSub == 1
        }
        return Settings.Global.getInt(cr, "mobile_data", 1) == 1
    }

    suspend fun setMobileDataEnabled(context: Context, enable: Boolean): MobileDataStatus {
        val current = getMobileDataStatus(context)
        val subId = current.subId
        val result = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            ShizukuManager.setUserDataEnabled(context, subId, enable)
        } else {
            val cmdRes = ShizukuManager.executeCommand(
                context,
                "cmd", "phone", "data", if (enable) "enable" else "disable"
            )
            if (cmdRes.success) Result.success(Unit)
            else Result.failure(IllegalStateException(cmdRes.output.ifBlank { "Command failed (exit ${cmdRes.exitCode})" }))
        }

        if (result.isFailure) {
            return current.copy(
                error = result.exceptionOrNull()?.message ?: "Failed to toggle mobile data"
            )
        }

        // Wait briefly for TelephonyManager / Internet panel state to reflect the change
        repeat(10) {
            val updated = getMobileDataStatus(context)
            if (updated.isEnabled == enable) {
                return updated
            }
            delay(60L)
        }

        // Return actual OS state without fabricating a false toggle
        return getMobileDataStatus(context)
    }

    suspend fun toggleMobileData(context: Context): MobileDataStatus {
        val current = getMobileDataStatus(context)
        return setMobileDataEnabled(context, !current.isEnabled)
    }
}
