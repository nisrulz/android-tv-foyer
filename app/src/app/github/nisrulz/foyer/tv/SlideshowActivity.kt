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

package app.github.nisrulz.foyer.tv

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * Full screen photo slideshow. Back returns to the home screen.
 */
@Suppress("DEPRECATION")
class SlideshowActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    /** One decode at a time. A key press replaces the pending photo, never stacks. */
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "slideshow").apply { isDaemon = true }
    }
    private val layers = arrayOfNulls<ImageView>(2)
    private var activeLayer = 0
    private var index = 0
    private var request = 0
    private var photos: List<String> = emptyList()
    private lateinit var hint: TextView

    private val advance = object : Runnable {
        override fun run() {
            val current = PhotoStore.selected(this@SlideshowActivity)
            if (current.isNotEmpty() && current != photos) {
                photos = current
                if (index >= photos.size) index = 0
            }
            showNext()
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enterEdgeToEdge()

        val root = FrameLayout(this)
        root.setBackgroundColor(0xFF000000.toInt())

        for (i in layers.indices) {
            val layer = ImageView(this)
            layer.scaleType = ImageView.ScaleType.FIT_CENTER
            layer.alpha = 0f
            root.addView(layer, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            layers[i] = layer
        }

        hint = TextView(this)
        hint.text = "Press Back to return home"
        hint.setTextSize(15f)
        hint.setTextColor(0xCCFFFFFF.toInt())
        hint.setPadding(dp(24), dp(12), dp(24), dp(12))
        val hintParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        hintParams.bottomMargin = dp(40)
        root.addView(hint, hintParams)

        setContentView(root)
    }

    private fun enterEdgeToEdge() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    override fun onResume() {
        super.onResume()
        photos = PhotoStore.selected(this)
        if (photos.isEmpty()) {
            finish()
            return
        }
        index = 0
        showPhoto(photos[0], false)
        handler.removeCallbacks(advance)
        handler.postDelayed(advance, INTERVAL_MS)

        hint.alpha = 0.9f
        hint.animate().alpha(0f).setStartDelay(2500).setDuration(1200).start()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(advance)
    }

    override fun onDestroy() {
        handler.removeCallbacks(advance)
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onBackPressed() {
        finish()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            step(-1)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            step(1)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun step(delta: Int) {
        if (photos.isEmpty()) return
        index = (index + delta + photos.size) % photos.size
        showPhoto(photos[index], true)
        handler.removeCallbacks(advance)
        handler.postDelayed(advance, INTERVAL_MS)
    }

    private fun showNext() {
        if (photos.isEmpty()) return
        index = (index + 1) % photos.size
        showPhoto(photos[index], false)
    }

    /** @param instant true for a remote key press, false for the timed advance */
    private fun showPhoto(path: String, instant: Boolean) {
        val target = 1 - activeLayer
        val previous = activeLayer
        val id = ++request
        worker.execute {
            val width = resources.displayMetrics.widthPixels
            val height = resources.displayMetrics.heightPixels
            val bitmap = PhotoStore.decode(this@SlideshowActivity, path, width, height) ?: return@execute
            runOnUiThread {
                if (id != request || isFinishing) {
                    // A newer photo was asked for while this one decoded.
                    bitmap.recycle()
                    return@runOnUiThread
                }
                if (instant) {
                    showNow(target, previous, bitmap)
                } else {
                    crossfade(target, previous, bitmap)
                }
            }
        }
    }

    /** Swaps the photo with no fade, for a left or right key press. */
    private fun showNow(target: Int, previous: Int, bitmap: Bitmap) {
        val incoming = layers[target] ?: return
        val outgoing = layers[previous] ?: return
        incoming.animate().cancel()
        outgoing.animate().cancel()

        incoming.scaleType = if (bitmap.width >= bitmap.height) {
            ImageView.ScaleType.CENTER_CROP
        } else {
            ImageView.ScaleType.FIT_CENTER
        }
        incoming.setImageBitmap(bitmap)
        incoming.alpha = 1f

        val old = outgoing.drawable
        outgoing.setImageDrawable(null)
        outgoing.alpha = 0f
        recycle(old)

        activeLayer = target
    }

    private fun recycle(drawable: Drawable?) {
        if (drawable is BitmapDrawable) {
            val bitmap = drawable.bitmap
            if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun crossfade(target: Int, previous: Int, bitmap: Bitmap) {
        val incoming = layers[target] ?: return
        val outgoing = layers[previous] ?: return
        val old = outgoing.drawable

        incoming.animate().cancel()
        incoming.scaleType = if (bitmap.width >= bitmap.height) {
            ImageView.ScaleType.CENTER_CROP
        } else {
            ImageView.ScaleType.FIT_CENTER
        }
        incoming.setImageBitmap(bitmap)
        incoming.alpha = 0f
        incoming.animate().alpha(1f).setDuration(FADE_MS).withEndAction {
            outgoing.setImageDrawable(null)
            outgoing.alpha = 0f
            recycle(old)
        }.start()
        activeLayer = target
    }

    private fun dp(value: Number): Int =
        (value.toFloat() * resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        private const val INTERVAL_MS = 10000L
        private const val FADE_MS = 1400L
    }
}
