/*
 * Copyright 2026 Nishant Srivastava
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package app.github.nisrulz.foyer.tv.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import app.github.nisrulz.foyer.tv.PhotoStore
import java.util.concurrent.Executors

/**
 * Two stacked image layers plus the soft corner blur behind the clock.
 *
 * One layer is always incoming while the other fades out, so a switch never
 * shows a black frame. Decoding happens on a worker thread.
 */
internal class WallpaperView(context: Context) : FrameLayout(context) {

    private val layers = arrayOfNulls<ImageView>(2)
    private var active = 0
    private val corner: ImageView
    private val cornerWidth: Int
    private val cornerHeight: Int

    /** One decode at a time. A new photo replaces an old request, never runs beside it. */
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "wallpaper").apply { isDaemon = true }
    }
    private var request = 0
    private var currentPath: String? = null

    @Volatile
    private var pendingPath: String? = null

    init {
        setBackgroundColor(Color.BLACK)
        clipChildren = false

        val width = resources.displayMetrics.widthPixels
        val height = resources.displayMetrics.heightPixels

        for (i in layers.indices) {
            val layer = ImageView(context)
            layer.scaleType = ImageView.ScaleType.FIT_CENTER
            layer.alpha = 0f
            addView(layer, LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            layers[i] = layer
        }

        cornerWidth = (width * 0.72f).toInt()
        cornerHeight = (height * 0.62f).toInt()
        corner = ImageView(context)
        corner.scaleType = ImageView.ScaleType.FIT_XY
        addView(corner, LayoutParams(cornerWidth, cornerHeight, Gravity.TOP or Gravity.START))
    }

    fun show(path: String) {
        if (path == currentPath || path == pendingPath) return
        pendingPath = path
        val id = ++request
        worker.execute {
            val width = resources.displayMetrics.widthPixels
            val height = resources.displayMetrics.heightPixels
            val bitmap = PhotoStore.decode(context, path, width, height)
            if (bitmap == null || id != request) {
                bitmap?.recycle()
                return@execute
            }
            val blurred = buildCorner(bitmap)
            post {
                if (id != request) {
                    bitmap.recycle()
                    blurred?.recycle()
                    return@post
                }
                currentPath = path
                if (pendingPath == path) pendingPath = null
                crossfade(bitmap)
                showCorner(blurred)
            }
        }
    }

    fun clear() {
        request++
        currentPath = null
        pendingPath = null
        for (layer in layers) {
            layer?.animate()?.cancel()
            val drawable = layer?.drawable
            layer?.setImageDrawable(null)
            layer?.alpha = 0f
            recycle(drawable)
        }
        corner.animate().cancel()
        val old = corner.drawable
        corner.setImageDrawable(null)
        recycle(old)
    }

    private fun crossfade(bitmap: Bitmap) {
        val target = 1 - active
        val incoming = layers[target] ?: return
        val outgoing = layers[active] ?: return
        val old = outgoing.drawable

        incoming.scaleType = scaleTypeFor(bitmap)
        incoming.setImageBitmap(bitmap)
        incoming.alpha = 0f
        incoming.animate().alpha(1f).setDuration(1200).withEndAction {
            outgoing.setImageDrawable(null)
            outgoing.alpha = 0f
            recycle(old)
        }.start()
        active = target
    }

    /** Landscape fills the panel, portrait is letterboxed. Never rotate. */
    private fun scaleTypeFor(bitmap: Bitmap): ImageView.ScaleType =
        if (bitmap.width >= bitmap.height) {
            ImageView.ScaleType.CENTER_CROP
        } else {
            ImageView.ScaleType.FIT_CENTER
        }

    private fun showCorner(bitmap: Bitmap?) {
        if (bitmap == null) return
        val old = corner.drawable
        corner.setImageBitmap(bitmap)
        corner.animate().alpha(1f).setDuration(1200).start()
        recycle(old)
    }

    /**
     * Blurred copy of the wallpaper corner, faded out on both axes.
     * The wallpaper is letterboxed, so the corner is mapped through the same fit.
     * It is built at half size and stretched back, so the blur costs a quarter
     * of the memory and looks the same.
     */
    private fun buildCorner(source: Bitmap): Bitmap? {
        val targetWidth = minOf(cornerWidth, resources.displayMetrics.widthPixels) / 2
        val targetHeight = minOf(cornerHeight, resources.displayMetrics.heightPixels) / 2
        if (targetWidth <= 0 || targetHeight <= 0) return null

        val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        drawBlurredPatch(canvas, source, targetWidth, targetHeight)
        drawEdgeTints(canvas, targetWidth, targetHeight)
        drawEdgeMasks(canvas, targetWidth, targetHeight)
        return bitmap
    }

    /**
     * Downscale the visible corner patch straight into a small bitmap, then draw
     * it back at full size. No full-size copy of the patch is made.
     */
    private fun drawBlurredPatch(canvas: Canvas, source: Bitmap, targetWidth: Int, targetHeight: Int) {
        val viewWidth = resources.displayMetrics.widthPixels.toFloat()
        val viewHeight = resources.displayMetrics.heightPixels.toFloat()
        val fit = fitScale(source, viewWidth, viewHeight)
        val offsetX = (viewWidth - source.width * fit) / 2f
        val offsetY = (viewHeight - source.height * fit) / 2f

        val left = maxOf(0f, (0f - offsetX) / fit)
        val top = maxOf(0f, (0f - offsetY) / fit)
        val right = minOf(source.width.toFloat(), (targetWidth - offsetX) / fit)
        val bottom = minOf(source.height.toFloat(), (targetHeight - offsetY) / fit)
        if (right <= left || bottom <= top) return

        val x = left.toInt().coerceIn(0, source.width - 1)
        val y = top.toInt().coerceIn(0, source.height - 1)
        val width = minOf(source.width, kotlin.math.ceil(right.toDouble()).toInt()) - x
        val height = minOf(source.height, kotlin.math.ceil(bottom.toDouble()).toInt()) - y
        if (width <= 0 || height <= 0) return

        val smallWidth = maxOf(1, width / BLUR_DIVISOR)
        val smallHeight = maxOf(1, height / BLUR_DIVISOR)
        val small = Bitmap.createBitmap(smallWidth, smallHeight, Bitmap.Config.RGB_565)
        Canvas(small).drawBitmap(
            source,
            Rect(x, y, x + width, y + height),
            RectF(0f, 0f, smallWidth.toFloat(), smallHeight.toFloat()),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )

        val destination = Rect(
            Math.round(offsetX + left * fit),
            Math.round(offsetY + top * fit),
            Math.round(offsetX + right * fit),
            Math.round(offsetY + bottom * fit)
        )
        canvas.drawBitmap(small, null, destination, Paint(Paint.FILTER_BITMAP_FLAG))
        small.recycle()
    }

    private fun fitScale(source: Bitmap, viewWidth: Float, viewHeight: Float): Float =
        if (source.width >= source.height) {
            maxOf(viewWidth / source.width, viewHeight / source.height)
        } else {
            minOf(viewWidth / source.width, viewHeight / source.height)
        }

    /** Darken the two inner edges so the clock text keeps contrast. */
    private fun drawEdgeTints(canvas: Canvas, width: Int, height: Int) {
        drawGradient(canvas, width, height, alongX = true, color = 0xA6000000.toInt())
        drawGradient(canvas, width, height, alongX = false, color = 0xA6000000.toInt())
    }

    /** Fade the patch to zero on both open edges. No hard rectangle. */
    private fun drawEdgeMasks(canvas: Canvas, width: Int, height: Int) {
        drawGradient(canvas, width, height, alongX = true, color = 0xFF000000.toInt(), mask = true)
        drawGradient(canvas, width, height, alongX = false, color = 0xFF000000.toInt(), mask = true)
    }

    private fun drawGradient(
        canvas: Canvas,
        width: Int,
        height: Int,
        alongX: Boolean,
        color: Int,
        mask: Boolean = false
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val end = if (alongX) width * 0.94f else height * 0.94f
        paint.shader = if (alongX) {
            LinearGradient(0f, 0f, end, 0f, intArrayOf(color, 0), null, Shader.TileMode.CLAMP)
        } else {
            LinearGradient(0f, 0f, 0f, end, intArrayOf(color, 0), null, Shader.TileMode.CLAMP)
        }
        if (mask) paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    private companion object {
        private const val BLUR_DIVISOR = 18
    }

    private fun recycle(drawable: Drawable?) {
        if (drawable is BitmapDrawable) {
            val bitmap = drawable.bitmap
            if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
        }
    }
}
