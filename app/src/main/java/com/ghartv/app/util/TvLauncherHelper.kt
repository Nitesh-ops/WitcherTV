package com.ghartv.app.util

import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import com.ghartv.app.R
import com.ghartv.app.cast.CastManager

/**
 * TV-only Default Home Launcher manager.
 *
 * Uses a disabled-by-default <activity-alias> (".TvHomeAlias") targeting MainActivity
 * with CATEGORY_HOME + CATEGORY_DEFAULT, so Android PHONES never treat WitcherTV as a launcher.
 */
object TvLauncherHelper {

    private const val ALIAS_CLASS = "com.ghartv.app.TvHomeAlias"

    fun isTv(context: Context): Boolean = CastManager.isTvDevice(context)

    private fun aliasComponent(context: Context): ComponentName =
        ComponentName(context.packageName, ALIAS_CLASS)

    fun isHomeAliasEnabled(context: Context): Boolean {
        return try {
            val state = context.packageManager.getComponentEnabledSetting(aliasComponent(context))
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } catch (_: Throwable) {
            false
        }
    }

    fun isDefaultLauncher(context: Context): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            resolved?.activityInfo?.packageName == context.packageName
        } catch (_: Throwable) {
            false
        }
    }

    fun setHomeAliasEnabled(context: Context, enabled: Boolean) {
        if (enabled && !isTv(context)) return
        val newState = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        try {
            context.packageManager.setComponentEnabledSetting(
                aliasComponent(context),
                newState,
                PackageManager.DONT_KILL_APP
            )
        } catch (_: Throwable) {
        }
    }

    /** Safety guard: make sure phones never leave the Home alias enabled. */
    fun ensureDisabledOnPhone(context: Context) {
        if (!isTv(context) && isHomeAliasEnabled(context)) {
            setHomeAliasEnabled(context, false)
        }
    }

    fun openHomePicker(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_HOME_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            return
        } catch (_: Throwable) {
        }
        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(homeIntent, context.getString(R.string.tv_launcher_choose_title))
                .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            context.startActivity(chooser)
            return
        } catch (_: Throwable) {
        }
        openTvSettings(context)
    }

    fun openTvSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Throwable) {
            Toast.makeText(context, context.getString(R.string.tv_settings_unavailable), Toast.LENGTH_SHORT).show()
        }
    }

    /** Quick app switcher so users can jump to YouTube, Netflix, Prime, Play Store, etc. */
    fun showOtherAppsDialog(context: Context) {
        val pm = context.packageManager
        val seenPackages = HashSet<String>()
        val entries = ArrayList<Pair<String, Intent>>()

        for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val queryIntent = Intent(Intent.ACTION_MAIN).addCategory(category)
            val resolved = try {
                pm.queryIntentActivities(queryIntent, 0)
            } catch (_: Throwable) {
                emptyList()
            }
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg == context.packageName || !seenPackages.add(pkg)) continue
                val label = info.loadLabel(pm)?.toString()?.trim().takeIf { !it.isNullOrBlank() } ?: pkg
                val launch = (if (category == Intent.CATEGORY_LEANBACK_LAUNCHER) {
                    pm.getLeanbackLaunchIntentForPackage(pkg)
                } else null) ?: pm.getLaunchIntentForPackage(pkg) ?: continue
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                entries.add(label to launch)
            }
        }

        if (entries.isEmpty()) {
            Toast.makeText(context, context.getString(R.string.tv_no_other_apps), Toast.LENGTH_SHORT).show()
            return
        }

        entries.sortBy { it.first.lowercase() }
        val labels = entries.map { it.first }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle(R.string.tv_other_apps_title)
            .setItems(labels) { _, which ->
                try {
                    context.startActivity(entries[which].second)
                } catch (_: Throwable) {
                }
            }
            .setNegativeButton(R.string.voice_btn_cancel, null)
            .show()
    }
}
