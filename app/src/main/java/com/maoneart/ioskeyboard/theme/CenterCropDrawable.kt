package com.maoneart.ioskeyboard.theme

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

/**
 * Draws a bitmap/drawable using aspect-preserving CENTER_CROP scaling so artwork
 * (like Doctor Doom background) never stretches or squishes across portrait,
 * landscape, height sliders, or expandable toolbar panels.
 */
class CenterCropDrawable(
    private val inner: Drawable,
    private val horizontalBias: Float = 0.5f,
    private val verticalBias: Float = 0.25f
) : Drawable() {

    override fun draw(canvas: Canvas) {
        val b: Rect = bounds
        val bw = b.width()
        val bh = b.height()
        if (bw <= 0 || bh <= 0) return

        val iw = inner.intrinsicWidth
        val ih = inner.intrinsicHeight
        if (iw <= 0 || ih <= 0) {
            inner.bounds = b
            inner.draw(canvas)
            return
        }

        val scale = maxOf(bw.toFloat() / iw.toFloat(), bh.toFloat() / ih.toFloat())
        val drawW = (iw * scale).toInt()
        val drawH = (ih * scale).toInt()
        val left = b.left + ((bw - drawW) * horizontalBias).toInt()
        val top = b.top + ((bh - drawH) * verticalBias).toInt()

        val save = canvas.save()
        canvas.clipRect(b)
        inner.setBounds(left, top, left + drawW, top + drawH)
        inner.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) {
        inner.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        inner.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/**
 * Draws a drawable centered while preserving its natural aspect ratio (FIT_CENTER)
 * inside a padded inset so logos inside 9-patch buttons never stretch or clip.
 */
class FitCenterDrawable(
    private val inner: Drawable,
    private val insetPx: Int = 0
) : Drawable() {

    override fun draw(canvas: Canvas) {
        val b: Rect = bounds
        val availW = (b.width() - insetPx * 2).coerceAtLeast(1)
        val availH = (b.height() - insetPx * 2).coerceAtLeast(1)
        val iw = inner.intrinsicWidth
        val ih = inner.intrinsicHeight
        if (iw <= 0 || ih <= 0) return

        val scale = minOf(availW.toFloat() / iw.toFloat(), availH.toFloat() / ih.toFloat())
        val drawW = (iw * scale).toInt()
        val drawH = (ih * scale).toInt()
        val left = b.left + (b.width() - drawW) / 2
        val top = b.top + (b.height() - drawH) / 2

        val save = canvas.save()
        canvas.clipRect(b)
        inner.setBounds(left, top, left + drawW, top + drawH)
        inner.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) {
        inner.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        inner.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
