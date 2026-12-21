package com.maoneart.ioskeyboard.theme

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.graphics.ImageDecoder
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream

object CustomThemeManager {

    private const val FILE_NAME = "custom_theme_bg.jpg"

    @Volatile private var cachedBgBitmap: Bitmap? = null
    @Volatile private var cachedTimestamp: Long = -1L
    @Volatile private var cachedDarkness: Int = -1

    fun getPhotoFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun hasCustomPhoto(context: Context): Boolean {
        val f = getPhotoFile(context)
        return f.exists() && f.length() > 0L
    }

    fun clearCache() {
        cachedTimestamp = -1L
        cachedDarkness = -1
        cachedBgBitmap = null
    }

    /**
     * Decodes a user-selected gallery URI, center-crops cleanly to keyboard aspect (1080x640),
     * and persists it inside app-private storage (zero runtime storage permissions needed afterwards).
     */
    fun savePhotoFromUri(context: Context, uri: Uri): Boolean {
        return try {
            val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.isMutableRequired = false
                }
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
            }

            val targetW = 1080
            val targetH = 660
            val srcW = raw.width
            val srcH = raw.height
            val targetAspect = targetW.toFloat() / targetH.toFloat()
            val srcAspect = srcW.toFloat() / srcH.toFloat()

            val cropRect = if (srcAspect > targetAspect) {
                val newW = (srcH * targetAspect).toInt().coerceAtLeast(1)
                val xOff = (srcW - newW) / 2
                Rect(xOff, 0, xOff + newW, srcH)
            } else {
                val newH = (srcW / targetAspect).toInt().coerceAtLeast(1)
                val yOff = (srcH - newH) / 2
                Rect(0, yOff, srcW, yOff + newH)
            }

            val outBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(outBmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(raw, cropRect, Rect(0, 0, targetW, targetH), paint)
            if (raw !== outBmp) {
                raw.recycle()
            }

            val file = getPhotoFile(context)
            FileOutputStream(file).use { fos ->
                outBmp.compress(Bitmap.CompressFormat.JPEG, 90, fos)
            }
            outBmp.recycle()
            clearCache()
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun getBackgroundDrawable(context: Context, updatedAt: Long, darknessPct: Int): Drawable? {
        val file = getPhotoFile(context)
        if (!file.exists() || file.length() <= 0L) return null

        val clampedDarkness = darknessPct.coerceIn(0, 75)
        var bmp = cachedBgBitmap
        if (bmp == null || bmp.isRecycled || cachedTimestamp != updatedAt || cachedDarkness != clampedDarkness) {
            try {
                val decoded = BitmapFactory.decodeFile(file.absolutePath) ?: return null
                val composed = Bitmap.createBitmap(decoded.width, decoded.height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(composed)
                canvas.drawBitmap(decoded, 0f, 0f, null)
                if (clampedDarkness > 0) {
                    val alpha = ((clampedDarkness / 100f) * 255).toInt().coerceIn(0, 210)
                    canvas.drawColor(Color.argb(alpha, 10, 12, 18))
                }
                decoded.recycle()
                cachedBgBitmap = composed
                cachedTimestamp = updatedAt
                cachedDarkness = clampedDarkness
                bmp = composed
            } catch (_: Throwable) {
                return null
            }
        }
        return BitmapDrawable(context.resources, bmp)
    }

    /**
     * Generates a crisp full-size glassmorphism key drawable matching iOS Light/Dark proportions
     * while dynamically honoring the user's key opacity slider (20%..95%).
     */
    fun createGlassKeyDrawable(
        context: Context,
        opacityPct: Int,
        isSpecial: Boolean = false,
        isAction: Boolean = false
    ): Drawable {
        val d = context.resources.displayMetrics.density
        val radius = 6f * d
        val shadowBottom = (1.5f * d).toInt().coerceAtLeast(1)
        val shadowTop = (1f * d).toInt().coerceAtLeast(1)
        val alphaBase = ((opacityPct.coerceIn(20, 95) / 100f) * 255).toInt()

        val shadowShape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(Color.argb((alphaBase * 0.65f).toInt().coerceIn(45, 170), 0, 0, 0))
        }

        val surfaceColor = when {
            isAction -> Color.argb((alphaBase + 55).coerceIn(160, 245), 0, 122, 255)
            isSpecial -> Color.argb((alphaBase + 25).coerceIn(65, 235), 24, 24, 30)
            else -> Color.argb(alphaBase.coerceIn(45, 235), 42, 44, 52)
        }
        val strokeColor = when {
            isAction -> Color.argb(120, 180, 220, 255)
            else -> Color.argb(72, 255, 255, 255)
        }

        val mainShape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(surfaceColor)
            setStroke((0.75f * d).toInt().coerceAtLeast(1), strokeColor)
        }

        val layer = LayerDrawable(arrayOf(shadowShape, mainShape)).apply {
            setLayerInset(0, 0, shadowTop, 0, 0)
            setLayerInset(1, 0, 0, 0, shadowBottom)
        }

        val rippleColor = ColorStateList.valueOf(Color.argb(70, 255, 255, 255))
        return RippleDrawable(rippleColor, layer, null)
    }
}
