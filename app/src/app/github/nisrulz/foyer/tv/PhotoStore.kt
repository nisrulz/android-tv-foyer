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

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * Finds photos on the device and stores the user selection.
 * Photos are plain files under the public storage folders, so no media database is needed.
 */
internal object PhotoStore {

    const val PREFS = "foyer"
    const val DEFAULT_IDLE_MS = 60000L
    private const val KEY_IDLE_MS = "idle_ms"
    private const val KEY_PHOTOS = "photos"
    private const val KEY_PORT = "port"

    /** Prefix for one launch counter per app, for example "u:com.netflix.ninja/.MainActivity". */
    private const val USAGE_PREFIX = "u:"
    private const val MAX_PHOTOS = 500

    /** How long one folder scan is reused. */
    private const val SCAN_TTL_MS = 3000L

    /** Hard cap on a decoded bitmap, about 24 MB at RGB_565. */
    private const val MAX_DECODE_PIXELS = 12_000_000L

    private val FOLDERS = arrayOf("/sdcard/Pictures", "/sdcard/DCIM", "/sdcard/Download")
    private val EXTENSIONS = arrayOf(".jpg", ".jpeg", ".png", ".webp", ".bmp")

    /** The card reads the folders for every thumbnail, so one scan serves them all. */
    @Volatile
    private var scanCache: List<String> = emptyList()

    @Volatile
    private var scanAt = 0L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun images(context: Context): List<String> {
        val now = System.currentTimeMillis()
        val age = now - scanAt
        if (age >= 0 && age < SCAN_TTL_MS) return scanCache
        val found = mutableListOf<String>()
        for (folder in FOLDERS) {
            collect(File(folder), found, 0)
        }
        found.sort()
        scanCache = found
        scanAt = now
        return found
    }

    /** The file list changed. The next read scans again. */
    fun invalidate() {
        scanAt = 0L
    }

    private fun collect(dir: File, out: MutableList<String>, depth: Int) {
        if (depth > 4 || out.size >= MAX_PHOTOS) return
        val files = dir.listFiles() ?: return
        for (file in files) {
            if (out.size >= MAX_PHOTOS) return
            if (file.isDirectory) {
                if (!file.name.startsWith(".")) {
                    collect(file, out, depth + 1)
                }
            } else if (isImage(file.name)) {
                out.add(file.absolutePath)
            }
        }
    }

    private fun isImage(name: String): Boolean {
        val lower = name.lowercase()
        return EXTENSIONS.any { lower.endsWith(it) }
    }

    /** Returns the photos for the slideshow. An unset selection means "all photos". */
    fun selected(context: Context): List<String> {
        val stored = prefs(context).getStringSet(KEY_PHOTOS, null)
            ?: return images(context)
        return stored.filter { File(it).isFile }.sorted()
    }

    fun save(context: Context, paths: List<String>) {
        prefs(context).edit()
            .putStringSet(KEY_PHOTOS, HashSet(paths))
            .apply()
    }

    /** Adds one uploaded photo to an existing selection. Auto mode needs no change. */
    fun addToSelection(context: Context, path: String) {
        val stored = prefs(context).getStringSet(KEY_PHOTOS, null) ?: return
        val updated = HashSet(stored)
        updated.add(path)
        prefs(context).edit()
            .putStringSet(KEY_PHOTOS, updated)
            .apply()
    }

    fun idleMs(context: Context): Long =
        prefs(context).getLong(KEY_IDLE_MS, DEFAULT_IDLE_MS)

    fun setIdleMs(context: Context, millis: Long) {
        prefs(context).edit()
            .putLong(KEY_IDLE_MS, millis.coerceIn(0L, 86400000L))
            .apply()
    }

    /** Port this TV serves on. It is written once and kept, so the URL never moves. */
    fun port(context: Context): Int = prefs(context).getInt(KEY_PORT, 0)

    /** How many times the user opened this app from the launcher. */
    fun usage(context: Context, key: String): Int =
        prefs(context).getInt(USAGE_PREFIX + key, 0)

    fun bumpUsage(context: Context, key: String) {
        val prefs = prefs(context)
        prefs.edit()
            .putInt(USAGE_PREFIX + key, prefs.getInt(USAGE_PREFIX + key, 0) + 1)
            .apply()
    }

    fun setPort(context: Context, port: Int) {
        prefs(context).edit().putInt(KEY_PORT, port).apply()
    }

    fun setSelected(context: Context, path: String, selected: Boolean) {
        val current = selected(context).toMutableList()
        if (selected) {
            if (!current.contains(path)) current.add(path)
        } else {
            current.remove(path)
        }
        save(context, current)
    }

    fun forget(context: Context, path: String) {
        val stored = prefs(context).getStringSet(KEY_PHOTOS, null) ?: return
        val updated = HashSet(stored)
        updated.remove(path)
        prefs(context).edit()
            .putStringSet(KEY_PHOTOS, updated)
            .apply()
    }

    /** Decode at the size the view needs. Never blow up memory on a huge source. */
    fun decode(path: String, requestedWidth: Int, requestedHeight: Int): Bitmap? {
        if (requestedWidth <= 0 || requestedHeight <= 0) return null
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= requestedWidth &&
            bounds.outHeight / (sample * 2) >= requestedHeight
        ) {
            sample *= 2
        }
        // A panorama or a huge scan can pass the rule above and still need 50 MB.
        while (bounds.outWidth.toLong() / sample * (bounds.outHeight.toLong() / sample) >
            MAX_DECODE_PIXELS
        ) {
            sample *= 2
        }

        val options = BitmapFactory.Options()
        options.inSampleSize = sample
        options.inPreferredConfig = Bitmap.Config.RGB_565
        return try {
            BitmapFactory.decodeFile(path, options)
        } catch (error: OutOfMemoryError) {
            null
        } catch (error: Exception) {
            null
        }
    }
}
