package com.ghartv.app.util

import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.ghartv.app.data.Channel

/**
 * Memory-safe logo loader for Android TV (Mi TV 4A has 1 GB RAM).
 * Shows clean channel initials automatically if a logo fails or is missing.
 */
object LogoLoader {

    private val options = RequestOptions()
        .format(DecodeFormat.PREFER_RGB_565)
        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
        .override(220, 140)
        .fitCenter()
        .timeout(6000)

    fun load(channel: Channel, imageView: ImageView, fallbackText: TextView) {
        fallbackText.text = channel.initials()
        fallbackText.visibility = View.VISIBLE

        // Guard against calling Glide on a finishing/destroyed Activity context
        val ctx = imageView.context
        if (ctx is android.app.Activity && (ctx.isDestroyed || ctx.isFinishing)) {
            return
        }

        // Clear prior recycled drawable so previous channel logo never flashes
        try {
            Glide.with(imageView).clear(imageView)
        } catch (_: Throwable) {
            return
        }
        imageView.setImageDrawable(null)

        if (channel.logoUrl.isBlank()) {
            imageView.visibility = View.INVISIBLE
            return
        }

        imageView.visibility = View.VISIBLE
        Glide.with(imageView)
            .load(channel.logoUrl)
            .apply(options)
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>,
                    isFirstResource: Boolean
                ): Boolean {
                    fallbackText.visibility = View.VISIBLE
                    imageView.visibility = View.INVISIBLE
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    fallbackText.visibility = View.GONE
                    imageView.visibility = View.VISIBLE
                    return false
                }
            })
            .into(imageView)
    }
}
