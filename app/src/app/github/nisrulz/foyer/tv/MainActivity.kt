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
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import app.github.nisrulz.foyer.tv.data.AppCatalog
import app.github.nisrulz.foyer.tv.data.AppEntry
import app.github.nisrulz.foyer.tv.ui.LauncherScreen
import java.util.Date

/**
 * Home activity. It owns lifecycle, the photo timer and the idle timer.
 * Everything on screen lives in [LauncherScreen] and its child views.
 */
@Suppress("DEPRECATION")
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    private lateinit var screen: LauncherScreen
    private val catalog by lazy { AppCatalog(this) { PhotoStore.usage(this, it) } }

    private var photos: List<String> = emptyList()
    private var photoIndex = 0

    private val ticker = object : Runnable {
        override fun run() {
            screen.clock.render(Date())
            handler.postDelayed(this, CLOCK_MS)
        }
    }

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

    private val idleStart = Runnable {
        if (PhotoServer.holdSlideshow) return@Runnable
        if (!isFinishing && photos.isNotEmpty()) {
            startActivity(Intent(this, SlideshowActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enterEdgeToEdge()
        screen = LauncherScreen(
            context = this,
            onLaunch = { launch(it) },
            onSlideshow = { startActivity(Intent(this, SlideshowActivity::class.java)) },
            onMenu = { startActivity(Intent(this, SendActivity::class.java)) }
        )
        setContentView(screen)
        requestStorageIfNeeded()
        if (hasStorageAccess()) migrateUploads()
        PhotoServer.start(this)
    }

    override fun onResume() {
        super.onResume()
        refreshApps()
        refreshPhotos()
        screen.clock.showHint(hintText())
        startClock()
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

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_STORAGE) {
            migrateUploads()
        }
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

    private fun hintText(): String? = when {
        photos.isNotEmpty() -> null
        !hasStorageAccess() -> "Allow photo access for Foyer in Settings"
        else -> "Scan the QR code to add photos"
    }

    private fun photoPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private fun hasStorageAccess(): Boolean =
        checkSelfPermission(photoPermission()) == PackageManager.PERMISSION_GRANTED

    private fun requestStorageIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            checkSelfPermission(photoPermission()) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(photoPermission()), REQUEST_STORAGE)
        }
    }

    private fun migrateUploads() {
        Thread({
            PhotoStore.migrateUploads(this)
            runOnUiThread {
                if (!isFinishing) {
                    refreshPhotos()
                    screen.clock.showHint(hintText())
                }
            }
        }, "photo-migrate").start()
    }

    private fun scheduleIdle() {
        handler.removeCallbacks(idleStart)
        if (PhotoServer.holdSlideshow) return
        val timeout = PhotoStore.idleMs(this)
        if (timeout > 0 && photos.isNotEmpty()) {
            handler.postDelayed(idleStart, timeout)
        }
    }

    private fun refreshApps() {
        screen.apps.show(catalog.load())
    }

    /** Reload the selection and restart the timer from the current index. */
    private fun refreshPhotos() {
        photos = PhotoStore.selected(this)
        handler.removeCallbacks(slideshow)
        if (photos.isEmpty()) {
            screen.wallpaper.clear()
            return
        }
        if (photoIndex >= photos.size) photoIndex = 0
        showPhoto(photoIndex)
        handler.postDelayed(slideshow, SLIDESHOW_MS)
    }

    private fun startClock() {
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun showNextPhoto() {
        if (photos.isEmpty()) return
        photoIndex = (photoIndex + 1) % photos.size
        showPhoto(photoIndex)
    }

    private fun showPhoto(index: Int) {
        screen.wallpaper.show(photos[index % photos.size])
    }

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
        private const val CLOCK_MS = 15000L
        private const val REQUEST_STORAGE = 20
    }
}
