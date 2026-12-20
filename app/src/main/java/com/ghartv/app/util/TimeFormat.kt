package com.ghartv.app.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TimeFormat {
    private val clockFormat = SimpleDateFormat("hh:mm a", Locale.getDefault())

    fun nowTime(): String = synchronized(clockFormat) {
        clockFormat.format(Date())
    }
}
