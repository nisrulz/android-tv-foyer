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

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.HashSet
import java.util.Locale

/**
 * Minimal Android TV home screen with a photo slideshow.
 * The wallpaper stays visible: one short app row at the bottom and a soft
 * corner blur behind the clock text.
 */
@Suppress("DEPRECATION")
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    private val slideshow = object : Runnable {
        override fun run() {
            val current = PhotoStore.selected(this@MainActivity)
            if (current != photos) {
                photos = current
                if (photoIndex >= photos.size) photoIndex = 0
            }
            showNextPhoto()
            handler.postDelayed(this, SLIDESHOW_MS)
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 15000L)
        }
    }

    private val layers = arrayOfNulls<ImageView>(2)
    private var activeLayer = 0

    private lateinit var cornerView: ImageView
    private lateinit var appRow: LinearLayout
    private lateinit var time: TextView
    private lateinit var date: TextView
    private lateinit var hint: TextView
    private var rowHeight = 0
    private var cornerWidth = 0
    private var cornerHeight = 0

    /** 1.0 on a 1280x720 UI. Scales text and padding on bigger panels. */
    private var scale = 1f

    private var photos: List<String> = emptyList()
    private var photoIndex = 0

    private val idleStart = Runnable {
        if (PhotoServer.holdSlideshow) return@Runnable
        if (!isFinishing && photos.isNotEmpty()) {
            startActivity(Intent(this, SlideshowActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterEdgeToEdge()
        buildUi()
        requestStorageIfNeeded()
        PhotoServer.start(this)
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

    private fun buildUi() {
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        // Everything below reads from the real panel size, so the same APK fits a
        // 720p budget TV and a 4K one. 720 px height is the reference.
        scale = (screenHeight / 720f).coerceIn(0.8f, 2.0f)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        root.clipChildren = false

        for (i in layers.indices) {
            val layer = ImageView(this)
            layer.scaleType = ImageView.ScaleType.FIT_CENTER
            layer.alpha = 0f
            root.addView(layer, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            layers[i] = layer
        }

        cornerWidth = (screenWidth * 0.72f).toInt()
        cornerHeight = (screenHeight * 0.62f).toInt()
        cornerView = ImageView(this)
        cornerView.scaleType = ImageView.ScaleType.FIT_XY
        val cornerParams = FrameLayout.LayoutParams(
            cornerWidth, cornerHeight, Gravity.TOP or Gravity.START)
        root.addView(cornerView, cornerParams)

        val bottomScrim = View(this)
        bottomScrim.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x00000000, 0x4D0F1115, 0xCC0F1115.toInt())
        )
        val scrimParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, (screenHeight * 0.28f).toInt(), Gravity.BOTTOM)
        root.addView(bottomScrim, scrimParams)

        root.addView(buildClockText())
        root.addView(buildActionButtons())

        rowHeight = maxOf((screenHeight * 0.19f).toInt(), dp(72))
        root.addView(buildAppBar(), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, rowHeight, Gravity.BOTTOM))

        setContentView(root)
    }

    private fun buildClockText(): View {
        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        texts.setPadding((dp(56) * scale).toInt(), (dp(40) * scale).toInt(), dp(24), dp(24))

        time = TextView(this)
        time.setTextSize(50f * scale)
        time.setTextColor(COLOR_TEXT)
        time.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        time.setShadowLayer(16f * scale, 0f, 3f * scale, 0xE6000000.toInt())
        texts.addView(time)

        date = TextView(this)
        date.setTextSize(16f * scale)
        date.setTextColor(COLOR_TEXT_DIM)
        date.setShadowLayer(12f * scale, 0f, 2f * scale, 0xE6000000.toInt())
        val dateParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        dateParams.topMargin = dp(2)
        texts.addView(date, dateParams)

        hint = TextView(this)
        hint.setTextSize(13f * scale)
        hint.setTextColor(0xFF9EC1FF.toInt())
        hint.setShadowLayer(12f, 0f, 2f, 0xE6000000.toInt())
        hint.visibility = View.GONE
        val hintParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        hintParams.topMargin = dp(8)
        texts.addView(hint, hintParams)

        val params = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.gravity = Gravity.TOP or Gravity.START
        texts.layoutParams = params
        return texts
    }

    private fun buildActionButtons(): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL

        val slideshowButton = actionButton("\u25B6")
        slideshowButton.contentDescription = "Slideshow"
        slideshowButton.setOnClickListener {
            startActivity(Intent(this, SlideshowActivity::class.java))
        }
        row.addView(slideshowButton, actionParams())

        val gear = actionButton("\u2699")
        gear.contentDescription = "Photos"
        gear.setOnClickListener { showMenu() }
        val gearParams = actionParams()
        gearParams.leftMargin = dp(12)
        row.addView(gear, gearParams)

        val rowParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        rowParams.gravity = Gravity.TOP or Gravity.END
        rowParams.rightMargin = (dp(52) * scale).toInt()
        rowParams.topMargin = (dp(40) * scale).toInt()
        row.layoutParams = rowParams
        return row
    }

    private fun rounded(color: Int): GradientDrawable {
        val drawable = GradientDrawable()
        drawable.shape = GradientDrawable.RECTANGLE
        drawable.cornerRadius = dp(12).toFloat()
        drawable.setColor(color)
        return drawable
    }

    private fun actionParams(): LinearLayout.LayoutParams {
        val size = (dp(56) * scale).toInt()
        return LinearLayout.LayoutParams(size, size)
    }

    private fun actionButton(glyph: String): TextView {
        val button = TextView(this)
        button.text = glyph
        button.setTextSize(26f * scale)
        button.includeFontPadding = false
        button.setPadding(0, 0, 0, 0)
        button.setTextColor(COLOR_TEXT)
        button.gravity = Gravity.CENTER
        button.isFocusable = true
        button.isClickable = true
        button.background = rounded(0x00000000)
        button.setOnFocusChangeListener { view, hasFocus ->
            view.background = rounded(if (hasFocus) 0xCC3D7EFF.toInt() else 0x00000000)
            view.animate().scaleX(if (hasFocus) 1.06f else 1f)
                .scaleY(if (hasFocus) 1.06f else 1f).setDuration(100).start()
        }
        return button
    }

    private fun buildAppBar(): View {
        val bar = FrameLayout(this)
        bar.setPadding(0, 0, 0, dp(8))
        bar.clipChildren = false

        val scroller = HorizontalScrollView(this)
        scroller.isHorizontalScrollBarEnabled = false
        scroller.clipToPadding = false
        scroller.clipChildren = false
        scroller.overScrollMode = View.OVER_SCROLL_NEVER

        appRow = LinearLayout(this)
        appRow.orientation = LinearLayout.HORIZONTAL
        appRow.gravity = Gravity.CENTER_VERTICAL
        appRow.clipChildren = false
        appRow.setPadding(dp(40), dp(6), dp(40), dp(6))
        scroller.addView(appRow, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))

        bar.addView(scroller, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        return bar
    }

    override fun onResume() {
        super.onResume()
        loadApps()
        photos = PhotoStore.selected(this)
        hint.visibility = if (photos.isEmpty()) View.VISIBLE else View.GONE
        hint.text = if (!hasStorageAccess()) {
            "Allow all files access for Foyer in Settings"
        } else {
            "Scan the QR code to add photos"
        }

        handler.removeCallbacks(ticker)
        handler.post(ticker)

        handler.removeCallbacks(slideshow)
        if (photos.isEmpty()) {
            clearPhotos()
        } else {
            if (photoIndex >= photos.size) photoIndex = 0
            showPhoto(photos[photoIndex % photos.size])
            handler.postDelayed(slideshow, SLIDESHOW_MS)
        }
        scheduleIdle()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(slideshow)
        handler.removeCallbacks(idleStart)
    }

    override fun onBackPressed() {
        // A home screen must not close.
    }

    override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
        if (event?.action == KeyEvent.ACTION_DOWN) scheduleIdle()
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
        scheduleIdle()
        return super.dispatchTouchEvent(event)
    }

    private fun scheduleIdle() {
        handler.removeCallbacks(idleStart)
        if (PhotoServer.holdSlideshow) return
        val timeout = PhotoStore.idleMs(this)
        if (timeout > 0 && photos.isNotEmpty()) {
            handler.postDelayed(idleStart, timeout)
        }
    }

    private fun hasStorageAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
        }

    private fun requestStorageIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQUEST_STORAGE)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_STORAGE) {
            photos = PhotoStore.selected(this)
            if (photos.isNotEmpty()) showPhoto(photos[photoIndex % photos.size])
        }
    }

    private fun updateClock() {
        val now = Date()
        time.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        date.text = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
    }

    private fun showNextPhoto() {
        if (photos.isEmpty()) return
        photoIndex = (photoIndex + 1) % photos.size
        showPhoto(photos[photoIndex])
    }

    private fun showPhoto(path: String) {
        val target = 1 - activeLayer
        val previous = activeLayer
        Thread {
            val width = resources.displayMetrics.widthPixels
            val height = resources.displayMetrics.heightPixels
            val bitmap = PhotoStore.decode(path, width, height) ?: return@Thread
            val corner = buildCorner(bitmap)
            runOnUiThread {
                crossfade(target, previous, bitmap)
                showCorner(corner)
            }
        }.start()
    }

    /**
     * Blurred copy of the wallpaper corner, faded out on both axes.
     * The wallpaper is letterboxed, so the corner is mapped through the same fit.
     */
    private fun buildCorner(source: Bitmap): Bitmap? {
        val viewWidth = resources.displayMetrics.widthPixels
        val viewHeight = resources.displayMetrics.heightPixels
        val targetWidth = minOf(cornerWidth, viewWidth)
        val targetHeight = minOf(cornerHeight, viewHeight)
        if (targetWidth <= 0 || targetHeight <= 0) return null

        val landscape = source.width >= source.height
        val fit = if (landscape) {
            maxOf(viewWidth.toFloat() / source.width, viewHeight.toFloat() / source.height)
        } else {
            minOf(viewWidth.toFloat() / source.width, viewHeight.toFloat() / source.height)
        }
        val offsetX = (viewWidth - source.width * fit) / 2f
        val offsetY = (viewHeight - source.height * fit) / 2f

        val corner = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(corner)
        canvas.drawColor(Color.BLACK)

        val sourceLeft = maxOf(0f, (0f - offsetX) / fit)
        val sourceTop = maxOf(0f, (0f - offsetY) / fit)
        val sourceRight = minOf(source.width.toFloat(), (targetWidth - offsetX) / fit)
        val sourceBottom = minOf(source.height.toFloat(), (targetHeight - offsetY) / fit)

        if (sourceRight > sourceLeft && sourceBottom > sourceTop) {
            val left = sourceLeft.toInt()
            val top = sourceTop.toInt()
            val right = minOf(source.width, kotlin.math.ceil(sourceRight.toDouble()).toInt())
            val bottom = minOf(source.height, kotlin.math.ceil(sourceBottom.toDouble()).toInt())
            val patch = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
            val smallWidth = maxOf(1, (right - left) / 18)
            val smallHeight = maxOf(1, (bottom - top) / 18)
            val small = Bitmap.createScaledBitmap(patch, smallWidth, smallHeight, true)
            if (patch != source) patch.recycle()
            val destination = Rect(
                Math.round(offsetX + left * fit),
                Math.round(offsetY + top * fit),
                Math.round(offsetX + right * fit),
                Math.round(offsetY + bottom * fit)
            )
            canvas.drawBitmap(small, null, destination, Paint(Paint.FILTER_BITMAP_FLAG))
            small.recycle()
        }

        val tintX = Paint(Paint.ANTI_ALIAS_FLAG)
        tintX.shader = LinearGradient(
            0f, 0f, targetWidth * 0.94f, 0f,
            intArrayOf(0xA6000000.toInt(), 0x00000000), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat(), tintX)

        val tintY = Paint(Paint.ANTI_ALIAS_FLAG)
        tintY.shader = LinearGradient(
            0f, 0f, 0f, targetHeight * 0.94f,
            intArrayOf(0xA6000000.toInt(), 0x00000000), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat(), tintY)

        val maskX = Paint(Paint.ANTI_ALIAS_FLAG)
        maskX.shader = LinearGradient(
            0f, 0f, targetWidth.toFloat(), 0f,
            intArrayOf(0xFF000000.toInt(), 0x00000000), null, Shader.TileMode.CLAMP)
        maskX.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        canvas.drawRect(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat(), maskX)

        val maskY = Paint(Paint.ANTI_ALIAS_FLAG)
        maskY.shader = LinearGradient(
            0f, 0f, 0f, targetHeight.toFloat(),
            intArrayOf(0xFF000000.toInt(), 0x00000000), null, Shader.TileMode.CLAMP)
        maskY.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        canvas.drawRect(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat(), maskY)

        return corner
    }

    private fun crossfade(target: Int, previous: Int, bitmap: Bitmap) {
        val incoming = layers[target] ?: return
        val outgoing = layers[previous] ?: return
        val old = outgoing.drawable

        incoming.scaleType = if (bitmap.width >= bitmap.height) {
            ImageView.ScaleType.CENTER_CROP
        } else {
            ImageView.ScaleType.FIT_CENTER
        }
        incoming.setImageBitmap(bitmap)
        incoming.alpha = 0f
        incoming.animate().alpha(1f).setDuration(1200).withEndAction {
            outgoing.setImageDrawable(null)
            outgoing.alpha = 0f
            recycle(old)
        }.start()
        activeLayer = target
    }

    private fun showCorner(corner: Bitmap?) {
        if (corner == null) return
        val old = cornerView.drawable
        cornerView.setImageBitmap(corner)
        cornerView.animate().alpha(1f).setDuration(1200).start()
        recycle(old)
    }

    private fun clearPhotos() {
        for (layer in layers) {
            val drawable = layer?.drawable
            layer?.setImageDrawable(null)
            layer?.alpha = 0f
            recycle(drawable)
        }
        cornerView.setImageDrawable(null)
    }

    private fun recycle(drawable: Drawable?) {
        if (drawable is BitmapDrawable) {
            val bitmap = drawable.bitmap
            if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun loadApps() {
        val pm = packageManager
        var resolved = query(pm, Intent.CATEGORY_LEANBACK_LAUNCHER)
        if (resolved.isEmpty()) {
            resolved = query(pm, Intent.CATEGORY_LAUNCHER)
        }

        val found = mutableListOf<AppEntry>()
        val seen = HashSet<String>()
        for (info in resolved) {
            val activityInfo = info.activityInfo ?: continue
            val packageName = activityInfo.packageName ?: continue
            if (packageName == this.packageName) continue
            val component = ComponentName(packageName, activityInfo.name)
            if (!seen.add(component.flattenToString())) continue
            found.add(AppEntry(
                component,
                info.loadLabel(pm).toString(),
                info.loadIcon(pm)
            ))
        }

        addSettingsTile(pm, found)

        found.sortWith(
            compareBy<AppEntry> { tailRank(it) }
                .thenByDescending { PhotoStore.usage(this, it.component.flattenToString()) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }
        )

        appRow.removeAllViews()
        for (entry in found) {
            appRow.addView(buildTile(entry))
        }
        if (appRow.childCount > 0) appRow.getChildAt(0).requestFocus()
    }

    /** 0 for a normal app, 1 for the Play Store, 2 for Settings. */
    private fun tailRank(entry: AppEntry): Int {
        return when (entry.component.packageName) {
            "com.android.vending" -> 1
            "com.android.tv.settings" -> 2
            else -> 0
        }
    }

    /** The settings app has no launcher icon on this TV, so add one. */
    private fun addSettingsTile(pm: PackageManager, apps: MutableList<AppEntry>) {
        val component = ComponentName(
            "com.android.tv.settings", "com.android.tv.settings.MainSettings")
        try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getActivityInfo(component, PackageManager.ComponentInfoFlags.of(0))
            } else {
                pm.getActivityInfo(component, 0)
            }
            apps.add(AppEntry(component, "Settings", info.loadIcon(pm)))
        } catch (ignored: Exception) {
        }
    }

    private fun buildTile(entry: AppEntry): View {
        val tile = LinearLayout(this)
        tile.orientation = LinearLayout.VERTICAL
        tile.gravity = Gravity.CENTER
        tile.isFocusable = true
        tile.isClickable = true
        tile.setPadding(dp(8), dp(8), dp(8), dp(8))
        tile.background = shape(COLOR_TILE, 16)
        tile.scaleX = 0.94f
        tile.scaleY = 0.94f

        val iconPx = (rowHeight * 0.38f).toInt()
        val icon = ImageView(this)
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        icon.setImageDrawable(entry.icon)
        tile.addView(icon, LinearLayout.LayoutParams(iconPx, iconPx))

        val label = TextView(this)
        label.text = entry.label
        label.setTextColor(COLOR_TEXT)
        label.setTextSize(12f)
        label.gravity = Gravity.CENTER
        label.includeFontPadding = false
        label.maxLines = 1
        label.ellipsize = TextUtils.TruncateAt.END
        val labelParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        labelParams.topMargin = dp(6)
        tile.addView(label, labelParams)

        val params = LinearLayout.LayoutParams(
            (rowHeight * 1.02f).toInt(), rowHeight - dp(18))
        params.rightMargin = dp(12)
        tile.layoutParams = params

        tile.contentDescription = entry.label
        tile.setOnClickListener { launch(entry) }
        tile.setOnFocusChangeListener { view, hasFocus ->
            view.background = shape(if (hasFocus) COLOR_FOCUS else COLOR_TILE, 16)
            view.animate().scaleX(if (hasFocus) 1f else 0.94f)
                .scaleY(if (hasFocus) 1f else 0.94f).setDuration(110).start()
        }
        return tile
    }

    private fun showMenu() {
        startActivity(Intent(this, SendActivity::class.java))
    }

    private fun query(pm: PackageManager, category: String): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_MAIN)
        intent.addCategory(category)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            pm.queryIntentActivities(intent, 0)
        }
    }

    private fun dp(value: Number): Int =
        (value.toFloat() * resources.displayMetrics.density + 0.5f).toInt()

    private fun shape(color: Int, radiusDp: Int): GradientDrawable {
        val drawable = GradientDrawable()
        drawable.shape = GradientDrawable.RECTANGLE
        drawable.cornerRadius = dp(radiusDp).toFloat()
        drawable.setColor(color)
        return drawable
    }

    private class AppEntry(
        val component: ComponentName,
        val label: String,
        val icon: Drawable
    )

    private fun launch(entry: AppEntry) {
        PhotoStore.bumpUsage(this, entry.component.flattenToString())
        try {
            val intent = Intent(Intent.ACTION_MAIN)
            intent.addCategory(Intent.CATEGORY_LAUNCHER)
            intent.component = entry.component
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (ignored: Exception) {
        }
    }

    private companion object {
        private const val SLIDESHOW_MS = 30000L
        private const val REQUEST_STORAGE = 20

        private const val COLOR_TILE = 0xB31B1E24.toInt()
        private const val COLOR_FOCUS = 0xFF3D7EFF.toInt()
        private const val COLOR_TEXT = 0xFFF2F3F5.toInt()
        private const val COLOR_TEXT_DIM = 0xCCFFFFFF.toInt()
    }
}
