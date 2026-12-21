package com.ghartv.app.util

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.view.KeyEvent
import com.ghartv.app.R
import com.ghartv.app.data.PrefsManager

/**
 * Low-latency, subtle UI navigation sound engine for Android TV & phone.
 * Respects the user's "Navigation sounds" toggle in Settings.
 */
object SoundEffects {

    private const val FOCUS_THROTTLE_MS = 45L

    @Volatile
    private var pool: SoundPool? = null
    private var focusId: Int = 0
    private var selectId: Int = 0
    private var backId: Int = 0
    private var lastFocusPlayMs: Long = 0L

    fun init(context: Context) {
        if (pool != null) return
        synchronized(this) {
            if (pool != null) return
            val appCtx = context.applicationContext
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val sp = SoundPool.Builder()
                .setMaxStreams(3)
                .setAudioAttributes(attrs)
                .build()
            focusId = sp.load(appCtx, R.raw.nav_focus, 1)
            selectId = sp.load(appCtx, R.raw.nav_select, 1)
            backId = sp.load(appCtx, R.raw.nav_back, 1)
            pool = sp
        }
    }

    fun playFocus(prefs: PrefsManager) {
        if (!prefs.navSoundsEnabled) return
        val sp = pool ?: return
        if (focusId == 0) return
        val now = System.currentTimeMillis()
        if (now - lastFocusPlayMs < FOCUS_THROTTLE_MS) return
        lastFocusPlayMs = now
        sp.play(focusId, 0.32f, 0.32f, 1, 0, 1.0f)
    }

    fun playSelect(prefs: PrefsManager) {
        if (!prefs.navSoundsEnabled) return
        val sp = pool ?: return
        if (selectId == 0) return
        sp.play(selectId, 0.38f, 0.38f, 1, 0, 1.0f)
    }

    fun playBack(prefs: PrefsManager) {
        if (!prefs.navSoundsEnabled) return
        val sp = pool ?: return
        if (backId == 0) return
        sp.play(backId, 0.32f, 0.32f, 1, 0, 1.0f)
    }

    fun playForKeyEvent(event: KeyEvent, prefs: PrefsManager) {
        if (event.action != KeyEvent.ACTION_DOWN) return
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_TAB -> playFocus(prefs)

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> playSelect(prefs)

            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE -> playBack(prefs)
        }
    }
}
