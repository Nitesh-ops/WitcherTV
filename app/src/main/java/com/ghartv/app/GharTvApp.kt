package com.ghartv.app

import android.app.Application
import com.bumptech.glide.Glide
import com.bumptech.glide.MemoryCategory
import com.ghartv.app.util.SoundEffects

class GharTvApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SoundEffects.init(this)
        // Keep Glide memory usage conservative for Mi TV 4A (1GB RAM)
        try {
            Glide.get(this).setMemoryCategory(MemoryCategory.LOW)
        } catch (_: Throwable) {
            // Safe fallback
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            try {
                Glide.get(this).clearMemory()
            } catch (_: Throwable) {
            }
        }
    }
}
