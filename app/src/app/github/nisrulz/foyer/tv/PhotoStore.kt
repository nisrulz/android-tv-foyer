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

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    private const val KEY_TOKEN = "token"
    private const val KEY_DEBUG = "debug"
    private const val KEY_FOLDERS = "folders"
    private const val KEY_MIGRATED = "uploads_migrated"

    /** Prefix for one launch counter per app, for example "u:com.netflix.ninja/.MainActivity". */
    private const val USAGE_PREFIX = "u:"
    private const val MAX_PHOTOS = 500

    /** How long one folder scan is reused. */
    private const val SCAN_TTL_MS = 3000L

    /** Hard cap on a decoded bitmap, about 24 MB at RGB_565. */
    private const val MAX_DECODE_PIXELS = 12_000_000L

    /** Four words from the list below, joined by hyphens. About 36 bits of entropy. */
    private const val TOKEN_WORDS_COUNT = 4

    private val EXTENSIONS = arrayOf(".jpg", ".jpeg", ".png", ".webp", ".bmp")

    /** Folders shown by default. The phone page can change this set. */
    private val DEFAULT_FOLDERS = setOf("Pictures", "Camera", "Slideshow")

    private const val AUDIT_FILE = "audit.log"
    private const val AUDIT_MAX_BYTES = 64 * 1024
    private const val AUDIT_KEEP_LINES = 200

    /** Short, lowercase words that are easy to read and type on a phone or laptop. */
    private val TOKEN_WORDS = arrayOf(
        "amber", "anchor", "apple", "arrow", "aspen", "autumn", "badge", "bagel",
        "baker", "ball", "bamboo", "banana", "barn", "basil", "basket", "bat",
        "beach", "beacon", "bean", "bear", "beaver", "bell", "belt", "bench",
        "berry", "bike", "bird", "biscuit", "black", "blade", "blanket", "bloom",
        "blue", "board", "boat", "bolt", "bone", "book", "boot", "bottle",
        "bow", "box", "branch", "brave", "bread", "breeze", "brick", "bridge",
        "bright", "brook", "brush", "bubble", "bucket", "buffalo", "bug", "bunny",
        "bus", "butter", "button", "cabin", "cactus", "cake", "camel", "candle",
        "candy", "canoe", "canvas", "cap", "car", "card", "carpet", "carrot",
        "cart", "castle", "cat", "cave", "cedar", "chain", "chair", "chalk",
        "cherry", "chess", "chicken", "chili", "chime", "chip", "city", "clam",
        "clay", "cliff", "clock", "cloud", "clover", "coal", "coast", "cobra",
        "cocoa", "coconut", "coffee", "coin", "cold", "comet", "cook", "cookie",
        "cool", "copper", "coral", "corn", "cotton", "couch", "cougar", "crane",
        "crate", "crayon", "cream", "creek", "cricket", "crown", "cube", "cup",
        "curly", "daisy", "dance", "dawn", "deer", "delta", "denim", "desert",
        "desk", "dew", "diamond", "dice", "dime", "dish", "dock", "dog",
        "dolphin", "dome", "donkey", "door", "dove", "dragon", "dream", "dress",
        "drum", "duck", "dune", "dust", "eagle", "earth", "east", "echo",
        "egg", "elbow", "elk", "elm", "ember", "emerald", "engine", "fable",
        "fairy", "falcon", "fan", "farm", "feather", "fence", "fern", "ferry",
        "field", "fig", "finch", "fire", "fish", "flag", "flame", "flash",
        "flute", "foam", "fog", "forest", "fork", "fox", "frame", "frog",
        "frost", "fruit", "garden", "gate", "gecko", "gem", "giant", "gift",
        "ginger", "giraffe", "glass", "glove", "gold", "goose", "grape", "grass",
        "gravel", "green", "guitar", "gull", "hammer", "harbor", "hat", "hawk",
        "hazel", "heart", "hedge", "herb", "hill", "hive", "honey", "hoof",
        "horse", "house", "ice", "ink", "iron", "island", "ivy", "jacket",
        "jade", "jaguar", "jar", "jaw", "jelly", "jewel", "jolly", "juice",
        "jungle", "kayak", "kettle", "key", "kite", "kiwi", "koala", "lake",
        "lamb", "lamp", "lane", "lantern", "leaf", "lemon", "lens", "lily",
        "lime", "lion", "lizard", "llama", "lobster", "lotus", "lucky", "lunar",
        "lunch", "magnet", "mango", "maple", "marble", "march", "marsh", "mask",
        "meadow", "melon", "metal", "meteor", "milk", "mill", "mint", "mirror",
        "mitten", "moon", "moose", "moss", "motel", "mountain", "mouse", "mud",
        "muffin", "mug", "mulberry", "music", "nest", "net", "nickel", "night",
        "north", "nut", "oak", "oasis", "ocean", "olive", "onion", "opal",
        "orange", "orbit", "orchid", "otter", "owl", "oyster", "paddle", "page",
        "palm", "panda", "pansy", "paper", "parcel", "park", "parrot", "pasta",
        "path", "peach", "peacock", "pear", "pebble", "pelican", "pen", "pencil",
        "pepper", "petal", "piano", "pickle", "pie", "pig", "pigeon", "pine",
        "pink", "pipe", "pizza", "plane", "planet", "plant", "plate", "plum",
        "pocket", "poem", "point", "polar", "pond", "pony", "poplar", "poppy",
        "pot", "potato", "powder", "prairie", "prism", "pumpkin", "puppy", "puzzle",
        "quail", "quartz", "queen", "quill", "quilt", "rabbit", "raccoon", "radar",
        "raft", "rail", "rain", "rainbow", "rake", "ram", "ranch", "raven",
        "ray", "red", "reed", "reef", "ribbon", "rice", "ridge", "ring",
        "river", "road", "robin", "rock", "rocket", "rod", "roof", "room",
        "root", "rope", "rose", "ruby", "rug", "ruler", "run", "rustic",
        "sail", "salad", "salmon", "salt", "sand", "sapphire", "satin", "sauce",
        "scale", "scarf", "school", "sea", "seal", "seed", "shade", "shadow",
        "shell", "ship", "shoe", "shore", "shrub", "silk", "silver", "sky",
        "sled", "sloth", "smile", "smoke", "snail", "snake", "snow", "soap",
        "sock", "sofa", "soil", "song", "soup", "south", "sparrow", "spice",
        "spider", "spoon", "spring", "spruce", "square", "squirrel", "star", "steam",
        "steel", "stone", "stool", "storm", "straw", "stream", "street", "sugar",
        "summer", "sun", "swan", "sweet", "swift", "table", "tail", "tale",
        "tank", "tea", "teal", "tent", "thunder", "tiger", "tile", "timber",
        "time", "tin", "toad", "toast", "tomato", "tool", "tooth", "top",
        "torch", "tower", "toy", "train", "tree", "tribe", "trout", "truck",
        "trumpet", "tulip", "tunnel", "turtle", "twig", "umbrella", "valley", "vanilla",
        "vase", "velvet", "vine", "violet", "violin", "wagon", "walnut", "wave",
        "wax", "west", "whale", "wheat", "wheel", "white", "willow", "wind",
        "window", "wing", "winter", "wolf", "wood", "wool", "world", "worm",
        "yacht", "yak", "yard", "yarn", "yellow", "zebra", "zinnia"
    )

    /** One photo on the TV: a MediaStore content URI or an app-private file path. */
    data class Photo(
        val id: String,
        val name: String,
        val version: Long,
        val deletable: Boolean
    )

    /** One folder that the phone page can turn on or off. */
    data class Folder(val name: String, val on: Boolean)

    /** The card reads the folders for every thumbnail, so one scan serves them all. */
    @Volatile
    private var scanCache: List<Photo> = emptyList()

    @Volatile
    private var scanAt = 0L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Uploads live in app-private external storage, so no storage permission is needed. */
    fun uploadDir(context: Context): File =
        context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            ?: File(context.filesDir, "Pictures")

    /** Move the old public uploads into the new private folder once. */
    fun migrateUploads(context: Context) {
        val prefs = prefs(context)
        if (prefs.getBoolean(KEY_MIGRATED, false)) return
        try {
            val target = uploadDir(context)
            if (target.exists() || target.mkdirs()) {
                File("/sdcard/Pictures/Slideshow").listFiles()
                    ?.filter { it.isFile && isImage(it.name) }
                    ?.forEach { file ->
                        val copy = File(target, file.name)
                        if (!copy.exists()) file.copyTo(copy, overwrite = false)
                    }
            }
        } catch (ignored: Exception) {
        }
        prefs.edit().putBoolean(KEY_MIGRATED, true).apply()
        invalidate()
    }

    @Synchronized
    fun entries(context: Context): List<Photo> {
        val now = System.currentTimeMillis()
        val age = now - scanAt
        if (age >= 0 && age < SCAN_TTL_MS) return scanCache
        val found = ArrayList<Photo>(MAX_PHOTOS)
        val seen = HashSet<String>(MAX_PHOTOS)
        uploadDir(context).listFiles()
            ?.filter { it.isFile && isImage(it.name) }
            ?.sortedBy { it.name }
            ?.forEach { file ->
                if (found.size < MAX_PHOTOS && seen.add(file.name)) {
                    found.add(Photo(file.absolutePath, file.name, file.lastModified(), true))
                }
            }
        found.addAll(
            mediaStorePhotos(context, MAX_PHOTOS - found.size)
                .filter { seen.add(it.name) }
        )
        scanCache = found
        scanAt = now
        return found
    }

    fun images(context: Context): List<String> = entries(context).map { it.id }

    fun entry(context: Context, id: String): Photo? =
        entries(context).firstOrNull { it.id == id }

    /** The file list changed. The next read scans again. */
    fun invalidate() {
        scanAt = 0L
    }

    private fun mediaStorePhotos(context: Context, limit: Int): List<Photo> {
        if (limit <= 0) return emptyList()
        val buckets = selectedFolders(context)
        if (buckets.isEmpty()) return emptyList()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        )
        val selection = buckets.joinToString(" OR ") {
            "${MediaStore.Images.Media.BUCKET_DISPLAY_NAME}=?"
        }
        val sort = "${MediaStore.Images.Media.DISPLAY_NAME} ASC"
        val found = ArrayList<Photo>(limit)
        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                buckets.toTypedArray(),
                sort
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                while (cursor.moveToNext() && found.size < limit) {
                    val id = cursor.getLong(idColumn)
                    val name = cursor.getString(nameColumn) ?: "photo"
                    found.add(
                        Photo(
                            ContentUris.withAppendedId(
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id
                            ).toString(),
                            name,
                            cursor.getLong(dateColumn),
                            false
                        )
                    )
                }
            }
        } catch (ignored: Exception) {
        }
        return found
    }

    fun isImage(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        return EXTENSIONS.any { lower.endsWith(it) }
    }

    /** Returns the photos for the slideshow. An unset selection means "all photos". */
    fun selected(context: Context): List<String> {
        val stored = prefs(context).getStringSet(KEY_PHOTOS, null) ?: return images(context)
        val entries = entries(context)
        val byId = entries.associateBy { it.id }
        val chosen = stored.mapNotNull { byId[it] }
        if (chosen.isNotEmpty()) {
            return chosen.sortedBy { it.name }.map { it.id }
        }
        // Migrate selections saved before MediaStore used content URIs.
        val migrated = stored
            .mapNotNull { old -> entries.firstOrNull { it.name == File(old).name } }
            .distinctBy { it.id }
        if (migrated.isNotEmpty()) {
            save(context, migrated.map { it.id })
            return migrated.sortedBy { it.name }.map { it.id }
        }
        return images(context)
    }

    fun save(context: Context, paths: List<String>) {
        prefs(context).edit()
            .putStringSet(KEY_PHOTOS, paths.toSet())
            .apply()
    }

    /** Adds one uploaded photo to an existing selection. Auto mode needs no change. */
    fun addToSelection(context: Context, path: String) {
        val stored = prefs(context).getStringSet(KEY_PHOTOS, null) ?: return
        prefs(context).edit()
            .putStringSet(KEY_PHOTOS, stored + path)
            .apply()
    }

    fun forget(context: Context, path: String) {
        val stored = prefs(context).getStringSet(KEY_PHOTOS, null) ?: return
        prefs(context).edit()
            .putStringSet(KEY_PHOTOS, stored - path)
            .apply()
    }

    /** Folder names the TV may scan. An empty set means no MediaStore folders. */
    fun selectedFolders(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_FOLDERS, null) ?: DEFAULT_FOLDERS

    fun setFolder(context: Context, name: String, on: Boolean) {
        val updated = selectedFolders(context).toMutableSet()
        if (on) updated.add(name) else updated.remove(name)
        prefs(context).edit().putStringSet(KEY_FOLDERS, updated).apply()
        invalidate()
    }

    fun folderStates(context: Context): List<Folder> {
        val selected = selectedFolders(context)
        val names = availableFolders(context).toMutableSet()
        names.addAll(selected)
        return names.sorted().map { Folder(it, it in selected) }
    }

    private fun availableFolders(context: Context): Set<String> {
        val found = HashSet<String>()
        try {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media.BUCKET_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val column = cursor.getColumnIndexOrThrow(
                    MediaStore.Images.Media.BUCKET_DISPLAY_NAME
                )
                while (cursor.moveToNext()) {
                    cursor.getString(column)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { found.add(it) }
                }
            }
        } catch (ignored: Exception) {
        }
        return found
    }

    fun idleMs(context: Context): Long =
        prefs(context).getLong(KEY_IDLE_MS, DEFAULT_IDLE_MS)

    fun setIdleMs(context: Context, millis: Long) {
        prefs(context).edit()
            .putLong(KEY_IDLE_MS, millis.coerceIn(0L, 86400000L))
            .apply()
    }

    /** Debug logs are off until the page settings say otherwise. */
    fun debugLogs(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DEBUG, false)

    fun setDebugLogs(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_DEBUG, on).apply()
    }

    /** Port this TV serves on. It is written once and kept, so the URL never moves. */
    fun port(context: Context): Int = prefs(context).getInt(KEY_PORT, 0)

    /** How many times the user opened this app from the launcher. */
    fun usage(context: Context, key: String): Int =
        prefs(context).getInt(USAGE_PREFIX + key, 0)

    fun bumpUsage(context: Context, key: String) {
        val prefs = prefs(context)
        val storedKey = USAGE_PREFIX + key
        prefs.edit()
            .putInt(storedKey, prefs.getInt(storedKey, 0) + 1)
            .apply()
    }

    fun setPort(context: Context, port: Int) {
        prefs(context).edit().putInt(KEY_PORT, port).apply()
    }

    /**
     * Passphrase that the phone gets from the QR code or types on the unlock page.
     * It is created once and kept, so the link on the TV stays valid after a
     * reboot. An old hex token is replaced on the first call.
     */
    @Synchronized
    fun token(context: Context): String {
        val prefs = prefs(context)
        return prefs.getString(KEY_TOKEN, null)
            ?.takeIf { it.contains('-') }
            ?: newPassphrase().also { prefs.edit().putString(KEY_TOKEN, it).apply() }
    }

    /**
     * Replaces the passphrase. The old QR link and every old cookie stop working
     * at once, so the TV must show the new words before the phone can return.
     */
    @Synchronized
    fun regenerateToken(context: Context): String =
        newPassphrase().also {
            prefs(context).edit().putString(KEY_TOKEN, it).apply()
        }

    /** Four different words, joined by hyphens. */
    private fun newPassphrase(): String {
        val random = SecureRandom()
        return generateSequence { TOKEN_WORDS[random.nextInt(TOKEN_WORDS.size)] }
            .distinct()
            .take(TOKEN_WORDS_COUNT)
            .joinToString("-")
    }

    fun setSelected(context: Context, path: String, selected: Boolean) {
        val current = selected(context)
        val updated = when {
            !selected -> current - path
            path in current -> current
            else -> current + path
        }
        save(context, updated)
    }

    /** Decode at the size the view needs. Never blow up memory on a huge source. */
    fun decode(context: Context, path: String, requestedWidth: Int, requestedHeight: Int,
               config: Bitmap.Config = Bitmap.Config.RGB_565): Bitmap? {
        if (requestedWidth <= 0 || requestedHeight <= 0) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = open(context, path) ?: return null
        try {
            boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        } catch (ignored: Exception) {
            return null
        }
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

        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = config
        }
        return runCatching {
            open(context, path)?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull()
    }

    private fun open(context: Context, path: String): InputStream? = runCatching {
        if (path.startsWith("content://")) {
            context.contentResolver.openInputStream(Uri.parse(path))
        } else {
            FileInputStream(path)
        }
    }.getOrNull()

    /** Appends one security event to the small, app-private audit log. */
    @Synchronized
    fun audit(context: Context, event: String) {
        val file = File(context.filesDir, AUDIT_FILE)
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        try {
            file.appendText("$stamp $event\n", Charsets.UTF_8)
            if (file.length() > AUDIT_MAX_BYTES) {
                val kept = file.readLines(Charsets.UTF_8).takeLast(AUDIT_KEEP_LINES)
                file.writeText(kept.joinToString("\n", postfix = "\n"), Charsets.UTF_8)
            }
        } catch (ignored: Exception) {
        }
    }

    @Synchronized
    fun auditLog(context: Context): String =
        runCatching { File(context.filesDir, AUDIT_FILE).readText(Charsets.UTF_8) }
            .getOrDefault("")
}
