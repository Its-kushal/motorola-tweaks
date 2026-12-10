package com.motorolatweaks.app.tweaks

import android.content.Context
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import com.motorolatweaks.app.shizuku.ShizukuManager
import com.motorolatweaks.app.tiles.QsTileHelper

enum class NetworkMode(val shortLabel: String, val description: String) {
    FIVE_G("5G", "5G Enabled (5G / LTE)"),
    LTE_4G("4G", "LTE Enabled (4G)"),
    UNKNOWN("5G / 4G", "Unknown")
}

enum class SimSlotPreference(val value: Int, val label: String) {
    AUTO(-1, "Auto (Default Data SIM)"),
    SIM_1(0, "SIM 1 (Slot 0)"),
    SIM_2(1, "SIM 2 (Slot 1)");

    companion object {
        fun fromValue(value: Int): SimSlotPreference =
            entries.firstOrNull { it.value == value } ?: AUTO
    }
}

data class NetworkStatus(
    val mode: NetworkMode,
    val bitmask: Long?,
    val rawOutput: String,
    val slotIndex: Int,
    val subId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
    val simLabel: String? = null,
    val error: String? = null
)

object NetworkModeManager {

    private const val PREFS_NAME = "motorola_tweaks_prefs"
    private const val KEY_SIM_SLOT = "preferred_sim_slot"
    private const val KEY_TILE_ENABLED = "network_tile_enabled"
    private const val KEY_TILE_SAVED_INDEX = "network_tile_saved_index"
    private const val QS_TILE_SPEC = "custom(com.motorolatweaks.app/.tiles.NetworkModeTileService)"

    // Standard radio bitmasks up to NR (bit 19)
    @Suppress("DEPRECATION")
    private const val ALL_KNOWN_RADIO_MASK: Long =
        TelephonyManager.NETWORK_TYPE_BITMASK_GPRS or
            TelephonyManager.NETWORK_TYPE_BITMASK_EDGE or
            TelephonyManager.NETWORK_TYPE_BITMASK_UMTS or
            TelephonyManager.NETWORK_TYPE_BITMASK_CDMA or
            TelephonyManager.NETWORK_TYPE_BITMASK_EVDO_0 or
            TelephonyManager.NETWORK_TYPE_BITMASK_EVDO_A or
            TelephonyManager.NETWORK_TYPE_BITMASK_1xRTT or
            TelephonyManager.NETWORK_TYPE_BITMASK_HSDPA or
            TelephonyManager.NETWORK_TYPE_BITMASK_HSUPA or
            TelephonyManager.NETWORK_TYPE_BITMASK_HSPA or
            TelephonyManager.NETWORK_TYPE_BITMASK_EVDO_B or
            TelephonyManager.NETWORK_TYPE_BITMASK_EHRPD or
            TelephonyManager.NETWORK_TYPE_BITMASK_LTE or
            TelephonyManager.NETWORK_TYPE_BITMASK_HSPAP or
            TelephonyManager.NETWORK_TYPE_BITMASK_GSM or
            TelephonyManager.NETWORK_TYPE_BITMASK_TD_SCDMA or
            TelephonyManager.NETWORK_TYPE_BITMASK_IWLAN or
            TelephonyManager.NETWORK_TYPE_BITMASK_LTE_CA or
            TelephonyManager.NETWORK_TYPE_BITMASK_NR

    private val DEFAULT_4G_MASK: Long =
        ALL_KNOWN_RADIO_MASK and TelephonyManager.NETWORK_TYPE_BITMASK_NR.inv()

    private val DEFAULT_5G_MASK: Long = ALL_KNOWN_RADIO_MASK

    fun getSimSlotPreference(context: Context): SimSlotPreference {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getInt(KEY_SIM_SLOT, SimSlotPreference.AUTO.value)
        return SimSlotPreference.fromValue(saved)
    }

    fun setSimSlotPreference(context: Context, preference: SimSlotPreference) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_SIM_SLOT, preference.value).apply()
    }

    fun isTileEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_TILE_ENABLED, true)
    }

    suspend fun setTileEnabled(context: Context, enabled: Boolean): Boolean {
        return QsTileHelper.setTileComponentEnabled(
            context = context,
            serviceClassName = "com.motorolatweaks.app.tiles.NetworkModeTileService",
            qsTileSpec = QS_TILE_SPEC,
            prefKeyEnabled = KEY_TILE_ENABLED,
            prefKeySavedIndex = KEY_TILE_SAVED_INDEX,
            enabled = enabled
        )
    }

    fun getEffectiveSlotIndex(context: Context): Int {
        val pref = getSimSlotPreference(context)
        if (pref != SimSlotPreference.AUTO) {
            return pref.value
        }
        return try {
            val defaultDataSubId = MobileDataManager.resolveDefaultDataSubId(context)
            if (defaultDataSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                val slot = SubscriptionManager.getSlotIndex(defaultDataSubId)
                if (slot in 0..1) slot else 0
            } else {
                0
            }
        } catch (_: Throwable) {
            0
        }
    }

    fun getEffectiveSubId(context: Context, slotIndex: Int = getEffectiveSlotIndex(context)): Int {
        val pref = getSimSlotPreference(context)
        if (pref == SimSlotPreference.AUTO) {
            val defaultSubId = MobileDataManager.resolveDefaultDataSubId(context)
            if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                return defaultSubId
            }
        }
        val subMgr = context.getSystemService(SubscriptionManager::class.java)
        val fromSlot = runCatching { subMgr?.getSubscriptionIds(slotIndex)?.firstOrNull() }.getOrNull()
        if (fromSlot != null && fromSlot != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            return fromSlot
        }
        return MobileDataManager.resolveDefaultDataSubId(context)
    }

    fun resolveSimLabel(context: Context, subId: Int): String? {
        val telephony = context.getSystemService(TelephonyManager::class.java) ?: return null
        val subTelephony = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            runCatching { telephony.createForSubscriptionId(subId) }.getOrNull() ?: telephony
        } else {
            telephony
        }
        return runCatching {
            subTelephony.simOperatorName?.takeIf { it.isNotBlank() }
                ?: subTelephony.networkOperatorName?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    suspend fun getNetworkStatus(context: Context): NetworkStatus {
        val slotIndex = getEffectiveSlotIndex(context)
        val subId = getEffectiveSubId(context, slotIndex)
        val simLabel = resolveSimLabel(context, subId)

        // Fast Binder path via Shizuku UserService
        if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            val binderMask = ShizukuManager.getAllowedNetworkTypesBitmask(context, subId)
            if (binderMask.isSuccess) {
                val bitmask = binderMask.getOrThrow()
                val mode = modeFromBitmask(bitmask)
                return NetworkStatus(
                    mode = mode,
                    bitmask = bitmask,
                    rawOutput = bitmask.toString(),
                    slotIndex = slotIndex,
                    subId = subId,
                    simLabel = simLabel
                )
            }
        }

        // Shell fallback
        val result = ShizukuManager.executeCommand(
            context,
            "cmd", "phone", "get-allowed-network-types-for-users", "-s", slotIndex.toString()
        )
        if (!result.success) {
            return NetworkStatus(
                mode = NetworkMode.UNKNOWN,
                bitmask = null,
                rawOutput = result.output,
                slotIndex = slotIndex,
                subId = subId,
                simLabel = simLabel,
                error = result.output.ifBlank { "Command failed (exit ${result.exitCode})" }
            )
        }

        val bitmask = parseBitmask(result.output)
        val mode = if (bitmask == null) NetworkMode.UNKNOWN else modeFromBitmask(bitmask)

        return NetworkStatus(
            mode = mode,
            bitmask = bitmask,
            rawOutput = result.output,
            slotIndex = slotIndex,
            subId = subId,
            simLabel = simLabel,
            error = if (bitmask == null) "Could not parse bitmask: ${result.output}" else null
        )
    }

    @Suppress("DEPRECATION")
    suspend fun setNetworkMode(context: Context, targetMode: NetworkMode): NetworkStatus {
        val current = getNetworkStatus(context)
        val slotIndex = current.slotIndex
        val subId = current.subId
        if (current.error != null && !ShizukuManager.hasPermission()) {
            return current
        }

        val currentMask = current.bitmask
        val lteBits = TelephonyManager.NETWORK_TYPE_BITMASK_LTE or TelephonyManager.NETWORK_TYPE_BITMASK_LTE_CA
        val newMask = when (targetMode) {
            NetworkMode.FIVE_G -> {
                if (currentMask == null || currentMask == 0L) {
                    DEFAULT_5G_MASK
                } else {
                    val sanitized = normalizeMask(currentMask)
                    sanitized or TelephonyManager.NETWORK_TYPE_BITMASK_NR or lteBits
                }
            }

            NetworkMode.LTE_4G -> {
                if (currentMask == null || currentMask == 0L) {
                    DEFAULT_4G_MASK
                } else {
                    val sanitized = normalizeMask(currentMask)
                    val withoutNr = (sanitized and TelephonyManager.NETWORK_TYPE_BITMASK_NR.inv()) or lteBits
                    if (withoutNr == 0L) DEFAULT_4G_MASK else withoutNr
                }
            }

            NetworkMode.UNKNOWN -> return current
        }

        // Fast Binder path first
        if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            val binderSet = ShizukuManager.setAllowedNetworkTypesBitmask(context, subId, newMask)
            if (binderSet.isSuccess) {
                return getNetworkStatus(context)
            }
        }

        // Shell fallback
        val binaryMask = java.lang.Long.toBinaryString(newMask).padStart(20, '0')
        val setResult = ShizukuManager.executeCommand(
            context,
            "cmd", "phone", "set-allowed-network-types-for-users", "-s", slotIndex.toString(), binaryMask
        )
        if (!setResult.success) {
            return NetworkStatus(
                mode = current.mode,
                bitmask = current.bitmask,
                rawOutput = setResult.output,
                slotIndex = slotIndex,
                subId = subId,
                simLabel = current.simLabel,
                error = setResult.output.ifBlank { "Failed to set network mode (exit ${setResult.exitCode})" }
            )
        }

        return getNetworkStatus(context)
    }

    suspend fun toggleNetworkMode(context: Context): NetworkStatus {
        val current = getNetworkStatus(context)
        if (current.mode == NetworkMode.UNKNOWN) {
            return current
        }
        val target = if (current.mode == NetworkMode.FIVE_G) {
            NetworkMode.LTE_4G
        } else {
            NetworkMode.FIVE_G
        }
        return setNetworkMode(context, target)
    }

    private fun modeFromBitmask(bitmask: Long): NetworkMode {
        return if ((bitmask and TelephonyManager.NETWORK_TYPE_BITMASK_NR) != 0L) {
            NetworkMode.FIVE_G
        } else {
            NetworkMode.LTE_4G
        }
    }

    private fun normalizeMask(rawMask: Long): Long {
        val masked = rawMask and ALL_KNOWN_RADIO_MASK
        return if (masked != 0L) masked else rawMask and 0xFFFFFL
    }

    @Suppress("DEPRECATION")
    private val NAME_TO_BITMASK: Map<String, Long> = mapOf(
        "GPRS" to TelephonyManager.NETWORK_TYPE_BITMASK_GPRS,
        "EDGE" to TelephonyManager.NETWORK_TYPE_BITMASK_EDGE,
        "UMTS" to TelephonyManager.NETWORK_TYPE_BITMASK_UMTS,
        "CDMA" to TelephonyManager.NETWORK_TYPE_BITMASK_CDMA,
        "EVDO_0" to TelephonyManager.NETWORK_TYPE_BITMASK_EVDO_0,
        "EVDO_A" to TelephonyManager.NETWORK_TYPE_BITMASK_EVDO_A,
        "1XRTT" to TelephonyManager.NETWORK_TYPE_BITMASK_1xRTT,
        "HSDPA" to TelephonyManager.NETWORK_TYPE_BITMASK_HSDPA,
        "HSUPA" to TelephonyManager.NETWORK_TYPE_BITMASK_HSUPA,
        "HSPA" to TelephonyManager.NETWORK_TYPE_BITMASK_HSPA,
        "EVDO_B" to TelephonyManager.NETWORK_TYPE_BITMASK_EVDO_B,
        "EHRPD" to TelephonyManager.NETWORK_TYPE_BITMASK_EHRPD,
        "LTE" to TelephonyManager.NETWORK_TYPE_BITMASK_LTE,
        "HSPAP" to TelephonyManager.NETWORK_TYPE_BITMASK_HSPAP,
        "GSM" to TelephonyManager.NETWORK_TYPE_BITMASK_GSM,
        "TD_SCDMA" to TelephonyManager.NETWORK_TYPE_BITMASK_TD_SCDMA,
        "IWLAN" to TelephonyManager.NETWORK_TYPE_BITMASK_IWLAN,
        "LTE_CA" to TelephonyManager.NETWORK_TYPE_BITMASK_LTE_CA,
        "NR" to TelephonyManager.NETWORK_TYPE_BITMASK_NR
    )

    internal fun parseBitmask(output: String): Long? {
        val trimmed = output.trim()
        if (trimmed.isEmpty()) return null

        // Handle pipe-separated network type names (e.g. "GPRS|NR" or "GPRS|LTE|LTE_CA")
        val tokens = trimmed.split('|', ',', ' ', '\n', '\r')
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
        var namedMask = 0L
        var matchedAnyName = false
        for (token in tokens) {
            val bit = NAME_TO_BITMASK[token]
            if (bit != null) {
                namedMask = namedMask or bit
                matchedAnyName = true
            }
        }
        if (matchedAnyName) {
            return namedMask
        }

        // Look for binary bitmask token (4..64 bits of 0/1)
        val binaryMatch = Regex("""\b[01]{4,64}\b""").findAll(trimmed).lastOrNull()
        if (binaryMatch != null) {
            return runCatching {
                java.lang.Long.parseUnsignedLong(binaryMatch.value, 2)
            }.getOrNull()
        }

        // Look for hex token
        val hexMatch = Regex("""\b0x([0-9a-fA-F]+)\b""").find(trimmed)
        if (hexMatch != null) {
            return runCatching {
                java.lang.Long.parseUnsignedLong(hexMatch.groupValues[1], 16)
            }.getOrNull()
        }

        // Fallback to decimal integer
        val decMatch = Regex("""-?\d+""").findAll(trimmed).lastOrNull()
        return decMatch?.value?.toLongOrNull()
    }
}
