package com.ghartv.app.util

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.ReplacementSpan
import android.text.style.StyleSpan
import android.widget.TextView
import kotlin.math.ceil

/**
 * Renders the "HomeTV" brand wordmark with a sculpted, luminous Cinema Crimson "H"
 * consistently across the Home header, Splash screen, Settings title, Update dialog,
 * offline overlay, and player footer.
 */
object BrandText {

    const val BRAND_NAME = "HomeTV"

    /**
     * Applies the stylized HomeTV wordmark to [tv], optionally followed by [suffix]
     * (e.g., " Settings", " Updates").
     */
    fun apply(
        tv: TextView,
        suffix: String = "",
        useBadgeH: Boolean = false,
        suffixColor: Int = Color.parseColor("#E4E4E7")
    ) {
        val ssb = SpannableStringBuilder()
        ssb.append("H")
        ssb.setSpan(
            if (useBadgeH) MonogramBadgeHSpan() else GradientHSpan(),
            0,
            1,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )

        val omeStart = ssb.length
        ssb.append("ome")
        ssb.setSpan(
            ForegroundColorSpan(Color.WHITE),
            omeStart,
            ssb.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        ssb.setSpan(
            StyleSpan(Typeface.BOLD),
            omeStart,
            ssb.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )

        val tvStart = ssb.length
        ssb.append("TV")
        ssb.setSpan(
            ForegroundColorSpan(Color.parseColor("#FFD1DA")),
            tvStart,
            ssb.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        ssb.setSpan(
            StyleSpan(Typeface.BOLD),
            tvStart,
            ssb.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        ssb.setSpan(
            RelativeSizeSpan(0.92f),
            tvStart,
            ssb.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )

        if (suffix.isNotEmpty()) {
            val sufStart = ssb.length
            ssb.append(suffix)
            ssb.setSpan(
                ForegroundColorSpan(suffixColor),
                sufStart,
                ssb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            ssb.setSpan(
                RelativeSizeSpan(0.90f),
                sufStart,
                ssb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }

        tv.text = ssb
    }

    /**
     * Sculpted oversized "H" with a vibrant Cinema Crimson gradient, crisp pillar cut,
     * and subtle glowing underline — looks razor sharp directly next to the logo mark.
     */
    private class GradientHSpan : ReplacementSpan() {
        private val hPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun getSize(
            paint: Paint,
            text: CharSequence,
            start: Int,
            end: Int,
            fm: Paint.FontMetricsInt?
        ): Int {
            configureTextPaint(paint)
            if (fm != null) {
                val extraTop = (paint.textSize * 0.16f).toInt()
                val extraBottom = (paint.textSize * 0.20f).toInt()
                val pfm = paint.fontMetricsInt
                fm.ascent = pfm.ascent - extraTop
                fm.top = pfm.top - extraTop
                fm.descent = pfm.descent + extraBottom
                fm.bottom = pfm.bottom + extraBottom
            }
            val w = hPaint.measureText(text, start, end)
            return ceil(w + paint.textSize * 0.08f).toInt()
        }

        override fun draw(
            canvas: Canvas,
            text: CharSequence,
            start: Int,
            end: Int,
            x: Float,
            top: Int,
            y: Int,
            bottom: Int,
            paint: Paint
        ) {
            configureTextPaint(paint)
            val charW = hPaint.measureText(text, start, end)
            val capHeight = hPaint.textSize * 0.72f
            val yTop = y - capHeight

            hPaint.shader = LinearGradient(
                x, yTop, x + charW * 0.65f, y.toFloat(),
                intArrayOf(
                    Color.parseColor("#FF8FA3"),
                    Color.parseColor("#FF3B5C"),
                    Color.parseColor("#E11D48")
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            hPaint.setShadowLayer(
                hPaint.textSize * 0.16f,
                0f,
                hPaint.textSize * 0.04f,
                Color.parseColor("#66FF3B5C")
            )
            canvas.drawText(text, start, end, x, y.toFloat(), hPaint)
            hPaint.clearShadowLayer()
            hPaint.shader = null

            // Sleek luminous micro-accent underline directly beneath the H
            val barH = (paint.textSize * 0.09f).coerceAtLeast(2f)
            val barTop = y + paint.textSize * 0.09f
            val barRect = RectF(x + charW * 0.06f, barTop, x + charW * 0.94f, barTop + barH)
            barPaint.shader = LinearGradient(
                barRect.left, 0f, barRect.right, 0f,
                Color.parseColor("#FF6B8A"),
                Color.parseColor("#E11D48"),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(barRect, barH / 2f, barH / 2f, barPaint)
            barPaint.shader = null
        }

        private fun configureTextPaint(src: Paint) {
            hPaint.set(src)
            hPaint.textSize = src.textSize * 1.18f
            hPaint.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            hPaint.style = Paint.Style.FILL
            if (src is TextPaint) {
                hPaint.density = src.density
            }
        }
    }

    /**
     * Rounded Cinema Crimson monogram tile containing a crisp geometric white "H"
     * — ideal for dialog headers (like Settings and Updates) that don't have the app icon beside them.
     */
    private class MonogramBadgeHSpan : ReplacementSpan() {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()

        override fun getSize(
            paint: Paint,
            text: CharSequence,
            start: Int,
            end: Int,
            fm: Paint.FontMetricsInt?
        ): Int {
            val ts = paint.textSize
            val box = ts * 1.24f
            val gap = ts * 0.24f
            if (fm != null) {
                val pad = (ts * 0.18f).toInt()
                val pfm = paint.fontMetricsInt
                val cyOffset = ts * 0.36f
                val badgeTop = (-cyOffset - box / 2f).toInt() - pad
                val badgeBottom = (-cyOffset + box / 2f).toInt() + pad
                fm.ascent = minOf(pfm.ascent, badgeTop)
                fm.top = minOf(pfm.top, badgeTop)
                fm.descent = maxOf(pfm.descent, badgeBottom)
                fm.bottom = maxOf(pfm.bottom, badgeBottom)
            }
            return ceil(box + gap).toInt()
        }

        override fun draw(
            canvas: Canvas,
            text: CharSequence,
            start: Int,
            end: Int,
            x: Float,
            top: Int,
            y: Int,
            bottom: Int,
            paint: Paint
        ) {
            val ts = paint.textSize
            val box = ts * 1.24f
            val cy = y - ts * 0.36f
            rect.set(x, cy - box / 2f, x + box, cy + box / 2f)
            val radius = box * 0.28f

            bgPaint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(
                    Color.parseColor("#FF5C77"),
                    Color.parseColor("#E11D48"),
                    Color.parseColor("#9F1239")
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            bgPaint.setShadowLayer(ts * 0.22f, 0f, ts * 0.05f, Color.parseColor("#55FF3B5C"))
            canvas.drawRoundRect(rect, radius, radius, bgPaint)
            bgPaint.clearShadowLayer()
            bgPaint.shader = null

            strokePaint.style = Paint.Style.STROKE
            strokePaint.strokeWidth = (ts * 0.05f).coerceAtLeast(1f)
            strokePaint.color = Color.parseColor("#55FFFFFF")
            canvas.drawRoundRect(
                rect.left + strokePaint.strokeWidth / 2f,
                rect.top + strokePaint.strokeWidth / 2f,
                rect.right - strokePaint.strokeWidth / 2f,
                rect.bottom - strokePaint.strokeWidth / 2f,
                radius,
                radius,
                strokePaint
            )

            // Draw crisp sculpted geometric "H" inside the crimson badge
            val padX = box * 0.26f
            val padY = box * 0.22f
            val pillarW = box * 0.16f
            val left = rect.left + padX
            val right = rect.right - padX
            val hTop = rect.top + padY
            val hBot = rect.bottom - padY
            val rP = pillarW * 0.38f

            glyphPaint.color = Color.WHITE
            // Left pillar
            canvas.drawRoundRect(left, hTop, left + pillarW, hBot, rP, rP, glyphPaint)
            // Right pillar
            canvas.drawRoundRect(right - pillarW, hTop, right, hBot, rP, rP, glyphPaint)
            // Crossbar with subtle rose-white highlight
            val midY = (hTop + hBot) / 2f
            val barH = box * 0.135f
            glyphPaint.color = Color.parseColor("#FFE4E9")
            canvas.drawRoundRect(
                left + pillarW * 0.5f,
                midY - barH / 2f,
                right - pillarW * 0.5f,
                midY + barH / 2f,
                barH * 0.3f,
                barH * 0.3f,
                glyphPaint
            )
        }
    }
}
