package com.motorolatweaks.app.tiles

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telephony.SubscriptionManager
import com.motorolatweaks.app.MainActivity
import com.motorolatweaks.app.tweaks.NetworkModeManager

class TilePreferencesActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val component = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME)
        }

        val targetIntent = when (component?.className) {
            MobileDataTileService::class.java.name -> resolveFirstAvailable(
                Intent(Settings.ACTION_WIRELESS_SETTINGS),
                Intent(Settings.ACTION_SETTINGS)
            )

            NetworkModeTileService::class.java.name -> {
                val subId = NetworkModeManager.getEffectiveSubId(this)
                val operatorIntent = Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS).apply {
                    if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                        putExtra(Settings.EXTRA_SUB_ID, subId)
                    }
                }
                val roamingFallback = Intent(Settings.ACTION_DATA_ROAMING_SETTINGS).apply {
                    if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                        putExtra(Settings.EXTRA_SUB_ID, subId)
                    }
                }
                resolveFirstAvailable(
                    operatorIntent,
                    roamingFallback,
                    Intent(Settings.ACTION_WIRELESS_SETTINGS)
                )
            }

            AutoBrightnessTileService::class.java.name -> resolveFirstAvailable(
                Intent(Settings.ACTION_DISPLAY_SETTINGS),
                Intent(Settings.ACTION_SETTINGS)
            )

            else -> Intent(this, MainActivity::class.java)
        }

        targetIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { startActivity(targetIntent) }
        finish()
    }

    private fun resolveFirstAvailable(vararg candidates: Intent): Intent {
        for (candidate in candidates) {
            if (candidate.resolveActivity(packageManager) != null) {
                return candidate
            }
        }
        return Intent(this, MainActivity::class.java)
    }
}
