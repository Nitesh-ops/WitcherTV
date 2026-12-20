package com.ghartv.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ghartv.app.data.PrefsManager
import com.ghartv.app.ui.MainActivity

/**
 * Optionally launches WitcherTV automatically when the TV boots up.
 * Controlled by Settings -> Auto-launch on TV boot.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != "android.intent.action.QUICKBOOT_POWERON") {
            return
        }
        val prefs = PrefsManager(context)
        if (!prefs.autoLaunchOnBoot) return

        try {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            context.startActivity(launchIntent)
        } catch (_: Throwable) {
            // Safe fallback if OS blocks background activity launch from boot
        }
    }
}
