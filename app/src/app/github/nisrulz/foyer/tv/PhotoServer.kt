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
import android.os.Build
import android.provider.Settings
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Collections
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

/**
 * Photo server. Plain HTTP on a saved port, for the phone and laptop on the same Wi-Fi.
 * No cloud, no accounts, photos never leave the LAN.
 */
internal class PhotoServer private constructor(context: Context) {

    private val context: Context = context.applicationContext

    @Volatile
    private var running = false

    @Volatile
    private var port = DEFAULT_PORT

    private val workers = Executors.newFixedThreadPool(4)

    /** Caps peak memory: each decode holds a full bitmap until its JPEG is ready. */
    private val thumbPermits = Semaphore(THUMB_PARALLEL)

    /**
     * Binds the saved port. If another app already holds it, the next free port is
     * taken and saved, so this TV keeps the same address from then on.
     */
    private fun openSocket(): ServerSocket? {
        var preferred = PhotoStore.port(context)
        if (preferred <= 0) preferred = DEFAULT_PORT
        for (offset in 0 until 40) {
            val candidate = preferred + offset
            if (candidate > 65535) break
            try {
                val socket = ServerSocket(candidate)
                port = candidate
                PhotoStore.setPort(context, candidate)
                return socket
            } catch (ignored: IOException) {
            }
        }
        return null
    }

    private fun accept(server: ServerSocket?) {
        if (server == null) return
        try {
            while (running) {
                val client = server.accept()
                workers.execute { handle(client) }
            }
        } catch (ignored: IOException) {
        }
    }

    private fun handle(client: Socket) {
        try {
            client.soTimeout = 30000
            val input = client.getInputStream()
            val out = client.getOutputStream()

            val requestLine = readLine(input)
            if (requestLine == null) {
                client.close()
                return
            }
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                writeResponse(out, 400, "text/plain", "bad request")
                client.close()
                return
            }
            val method = parts[0]
            val path = parts[1]

            val headers = HashMap<String, String>()
            var line = readLine(input)
            while (!line.isNullOrEmpty()) {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                        line.substring(colon + 1).trim()
                }
                line = readLine(input)
            }

            when {
                method == "POST" && path.startsWith("/upload") -> handleUpload(input, out, path, headers)
                method == "POST" && path.startsWith("/select") -> handleSelect(out, path)
                method == "POST" && path.startsWith("/delete") -> handleDelete(out, path)
                method == "GET" && path.startsWith("/photos.json") ->
                    writeResponse(out, 200, "application/json", json())
                method == "GET" && path.startsWith("/manifest.webmanifest") ->
                    writeText(out, "manifest.webmanifest", "application/manifest+json",
                        pageTitle(context), tvName(context))
                method == "GET" && path.startsWith("/style.css") ->
                    writeAsset(out, "style.css", "text/css; charset=utf-8", 0)
                method == "GET" && path.startsWith("/script.js") ->
                    writeAsset(out, "script.js", "application/javascript; charset=utf-8", 0)
                method == "GET" && path.startsWith("/icon-192.png") ->
                    writeAsset(out, "icon-192.png", "image/png", 86400)
                method == "GET" && path.startsWith("/icon-512.png") ->
                    writeAsset(out, "icon-512.png", "image/png", 86400)
                method == "GET" && path.startsWith("/apple-touch-icon.png") ->
                    writeAsset(out, "apple-touch-icon.png", "image/png", 86400)
                method == "GET" && path.startsWith("/thumb") -> handleThumb(out, path, headers)
                method == "GET" && path == "/count" ->
                    writeResponse(out, 200, "text/plain", PhotoStore.images(context).size.toString())
                method == "GET" && path.startsWith("/settings.json") ->
                    writeResponse(out, 200, "application/json",
                        "{\"idle_ms\":" + PhotoStore.idleMs(context) + "}")
                method == "POST" && path.startsWith("/idle") -> handleIdle(out, path)
                method == "GET" && (path == "/" || path.startsWith("/?")) ->
                    writeResponse(out, 200, "text/html; charset=utf-8",
                        page(PhotoStore.images(context).size))
                else -> writeResponse(out, 404, "text/plain", "not found")
            }
            client.close()
        } catch (ignored: Exception) {
            try {
                client.close()
            } catch (ignoredToo: IOException) {
            }
        }
    }

    /** Serves a text asset with one placeholder replaced. */
    private fun writeText(out: OutputStream, name: String, type: String,
                          title: String?, tvName: String?) {
        var body = readAsset(name)
        if (body == null) {
            writeResponse(out, 404, "text/plain", "not found")
            return
        }
        if (title != null) {
            body = body.replace("__TV__", tvName ?: title)
                .replace("__TITLE__", title)
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.0 200 OK\r\n" +
                "Content-Type: $type\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\n" +
                "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun writeAsset(out: OutputStream, name: String, type: String, maxAgeSeconds: Int) {
        val bytes = context.assets.open(name).use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            var read: Int
            while (input.read(chunk).also { read = it } != -1) {
                buffer.write(chunk, 0, read)
            }
            buffer.toByteArray()
        }
        val cache = if (maxAgeSeconds > 0) {
            "Cache-Control: max-age=$maxAgeSeconds\r\n"
        } else {
            "Cache-Control: no-store\r\n"
        }
        val head = "HTTP/1.0 200 OK\r\n" +
                "Content-Type: $type\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                cache +
                "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun handleUpload(input: InputStream, out: OutputStream, path: String,
                             headers: Map<String, String>) {
        var name = queryParam(path, "name")
        if (name.isNullOrEmpty()) {
            writeResponse(out, 400, "text/plain", "missing name")
            return
        }
        name = safeName(name)
        if (name == null) {
            writeResponse(out, 400, "text/plain", "unsupported file type")
            return
        }

        var length = 0L
        headers["content-length"]?.let {
            length = it.toLongOrNull() ?: 0L
        }
        if (length <= 0 || length > MAX_UPLOAD) {
            writeResponse(out, 413, "text/plain", "file too large")
            return
        }

        val dir = File(UPLOAD_DIR)
        if (!dir.exists() && !dir.mkdirs()) {
            writeResponse(out, 500, "text/plain", "cannot create folder")
            return
        }

        val target = unique(dir, name)
        val fileOut = FileOutputStream(target)
        val buffer = ByteArray(64 * 1024)
        var remaining = length
        try {
            while (remaining > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) break
                fileOut.write(buffer, 0, read)
                remaining -= read
            }
        } finally {
            fileOut.close()
        }

        if (remaining > 0) {
            target.delete()
            writeResponse(out, 500, "text/plain", "upload interrupted")
            return
        }

        PhotoStore.invalidate()
        PhotoStore.addToSelection(context, target.absolutePath)
        writeResponse(out, 200, "text/plain", "ok")
    }

    private fun handleIdle(out: OutputStream, path: String) {
        val raw = queryParam(path, "ms")
        if (raw == null) {
            writeResponse(out, 400, "text/plain", "missing ms")
            return
        }
        val millis = raw.toLongOrNull()
        if (millis == null) {
            writeResponse(out, 400, "text/plain", "bad ms")
            return
        }
        PhotoStore.setIdleMs(context, millis)
        writeResponse(out, 200, "text/plain", "ok")
    }

    private fun handleSelect(out: OutputStream, path: String) {
        val name = queryParam(path, "name")
        val on = queryParam(path, "on")
        val file = resolve(name)
        if (file == null) {
            writeResponse(out, 404, "text/plain", "not found")
            return
        }
        val selected = on != "0"
        PhotoStore.setSelected(context, file.absolutePath, selected)
        writeResponse(out, 200, "text/plain", "ok")
    }

    private fun handleDelete(out: OutputStream, path: String) {
        val file = resolve(queryParam(path, "name"))
        if (file == null) {
            writeResponse(out, 404, "text/plain", "not found")
            return
        }
        val absolute = file.absolutePath
        val deleted = file.delete()
        if (deleted) {
            PhotoStore.forget(context, absolute)
            PhotoStore.invalidate()
        }
        writeResponse(out, if (deleted) 200 else 500, "text/plain",
            if (deleted) "ok" else "cannot delete")
    }

    /**
     * One preview. The peak memory is small: the image is decoded near tile size,
     * and only [THUMB_PARALLEL] decodes may run at once. Two at once keeps a
     * low-memory TV alive while the page fills its grid.
     */
    private fun handleThumb(out: OutputStream, path: String, headers: Map<String, String>) {
        val file = resolve(queryParam(path, "name"))
        if (file == null) {
            writeResponse(out, 404, "text/plain", "not found")
            return
        }
        val tag = "\"" + file.length().toString(16) + "-" +
                file.lastModified().toString(16) + "\""

        // A photo keeps its name and its version, so the browser may cache it for long.
        if (headers["if-none-match"] == tag) {
            val head = "HTTP/1.0 304 Not Modified\r\n" +
                    "ETag: $tag\r\n" +
                    "Cache-Control: max-age=$THUMB_MAX_AGE\r\n" +
                    "Connection: close\r\n\r\n"
            out.write(head.toByteArray(Charsets.UTF_8))
            out.flush()
            return
        }

        thumbPermits.acquire()
        val bytes = try {
            val bitmap = PhotoStore.decode(file.absolutePath, THUMB_SIZE, THUMB_SIZE)
            if (bitmap == null) {
                writeResponse(out, 500, "text/plain", "cannot read image")
                return
            }
            val buffer = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 72, buffer)
            bitmap.recycle()
            buffer.toByteArray()
        } catch (error: Exception) {
            writeResponse(out, 500, "text/plain", "cannot read image")
            return
        } finally {
            thumbPermits.release()
        }

        val head = "HTTP/1.0 200 OK\r\n" +
                "Content-Type: image/jpeg\r\n" +
                "ETag: $tag\r\n" +
                "Cache-Control: max-age=$THUMB_MAX_AGE\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun json(): String {
        val photos = PhotoStore.images(context)
        val selected = PhotoStore.selected(context)
        val json = StringBuilder("[")
        for ((i, photo) in photos.withIndex()) {
            val file = File(photo)
            if (i > 0) json.append(',')
            json.append("{\"name\":\"").append(escape(file.name)).append("\",")
                .append("\"selected\":").append(selected.contains(photo)).append(',')
                .append("\"v\":").append(file.lastModified()).append('}')
        }
        json.append(']')
        return json.toString()
    }

    private fun resolve(name: String?): File? {
        if (name == null) return null
        val slash = maxOf(name.lastIndexOf('/'), name.lastIndexOf('\\'))
        val base = if (slash >= 0) name.substring(slash + 1) else name
        for (photo in PhotoStore.images(context)) {
            val file = File(photo)
            if (file.name == base && file.isFile) return file
        }
        return null
    }

    private fun page(photoCount: Int): String {
        val url = localUrl() ?: "the TV address"
        val html = readAsset("index.html")
            ?: "<!doctype html><html><body><h1>TV Photos</h1><p>$url</p></body></html>"
        return html.replace("__TITLE__", pageTitle(context))
            .replace("__CREDIT__", "")
            .replace("__URL__", url)
            .replace("__COUNT__", photoCount.toString())
    }

    private fun readAsset(name: String): String? {
        return try {
            context.assets.open(name).use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    out.write(buffer, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }
        } catch (ignored: Exception) {
            null
        }
    }

    companion object {
        /** Set while a settings screen is open, so the idle timer stays quiet. */
        @Volatile
        @JvmStatic
        var holdSlideshow = false

        /** First choice. The port actually used is kept in prefs, so a TV keeps its own port. */
        const val DEFAULT_PORT = 8488

        private const val MAX_UPLOAD = 30L * 1024 * 1024
        private const val UPLOAD_DIR = "/sdcard/Pictures/Slideshow"

        /** Tiles are at most 174 px wide, so 400 px covers a 2x screen. */
        private const val THUMB_SIZE = 400

        /** One photo version never changes, so the browser may keep the preview. */
        private const val THUMB_MAX_AGE = 86400

        /** Two decodes at once keep the peak small on a 1 GB TV. */
        private const val THUMB_PARALLEL = 2

        @Volatile
        private var instance: PhotoServer? = null

        @Synchronized
        fun get(context: Context): PhotoServer =
            instance ?: PhotoServer(context).also { instance = it }

        @Synchronized
        fun start(context: Context) {
            val server = get(context)
            if (server.running) return
            server.running = true
            Thread({ server.accept(server.openSocket()) }, "photo-http").apply {
                isDaemon = true
                start()
            }
        }

        private fun escape(value: String): String =
            value.replace("\\", "\\\\").replace("\"", "\\\"")

        private fun unique(dir: File, name: String): File {
            var candidate = File(dir, name)
            if (!candidate.exists()) return candidate
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val extension = if (dot > 0) name.substring(dot) else ""
            var index = 1
            while (candidate.exists()) {
                candidate = File(dir, "$base-$index$extension")
                index++
            }
            return candidate
        }

        private fun safeName(raw: String): String? {
            val slash = maxOf(raw.lastIndexOf('/'), raw.lastIndexOf('\\'))
            var name = if (slash >= 0) raw.substring(slash + 1) else raw
            name = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val lower = name.lowercase(Locale.US)
            if (!(lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") ||
                    lower.endsWith(".webp") || lower.endsWith(".bmp"))
            ) {
                return null
            }
            return name
        }

        private fun queryParam(path: String, key: String): String? {
            val question = path.indexOf('?')
            if (question < 0) return null
            val query = path.substring(question + 1)
            for (pair in query.split("&")) {
                val equals = pair.indexOf('=')
                if (equals > 0 && pair.substring(0, equals) == key) {
                    return try {
                        URLDecoder.decode(pair.substring(equals + 1), "UTF-8")
                    } catch (ignored: Exception) {
                        null
                    }
                }
            }
            return null
        }

        private fun readLine(input: InputStream): String? {
            val buffer = ByteArrayOutputStream()
            var value = input.read()
            while (value != -1 && value != '\n'.code) {
                if (value != '\r'.code) buffer.write(value)
                value = input.read()
            }
            if (value == -1 && buffer.size() == 0) return null
            return buffer.toString(Charsets.UTF_8.name())
        }

        private fun writeResponse(out: OutputStream, code: Int, type: String, body: String) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val head = "HTTP/1.0 $code ${reason(code)}\r\n" +
                    "Content-Type: $type\r\n" +
                    "Content-Length: ${bytes.size}\r\n" +
                    "Cache-Control: no-store\r\n" +
                    "Connection: close\r\n\r\n"
            out.write(head.toByteArray(Charsets.UTF_8))
            out.write(bytes)
            out.flush()
        }

        private fun reason(code: Int): String = when (code) {
            200 -> "OK"
            304 -> "Not Modified"
            400 -> "Bad Request"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            500 -> "Internal Server Error"
            else -> "OK"
        }

        fun address(): String? {
            try {
                for (network in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                    if (network.isLoopback || !network.isUp) continue
                    for (address in Collections.list(network.inetAddresses)) {
                        if (address is Inet4Address && !address.isLoopbackAddress) {
                            return address.hostAddress
                        }
                    }
                }
            } catch (ignored: Exception) {
            }
            return null
        }

        /** Full address of the page, for the QR code on the TV. */
        fun localUrl(): String? {
            val ip = address() ?: return null
            val currentPort = instance?.port ?: DEFAULT_PORT
            return "http://$ip:$currentPort"
        }

        /** Name of the TV, for the page title. "Living Room TV" becomes "Living Room". */
        fun tvName(context: Context): String {
            val stored = try {
                Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
            } catch (ignored: Exception) {
                null
            }
            val name = stored?.takeIf { it.isNotBlank() }
                ?: Build.MODEL?.takeIf { it.isNotBlank() }
                ?: "TV"
            var trimmed = name.trim()
            if (trimmed.lowercase(Locale.US).endsWith(" tv")) {
                trimmed = trimmed.dropLast(3).trim()
            }
            return trimmed.ifEmpty { "TV" }
        }

        /** Heading for the QR screen, for example "Photos on the Bedroom TV". */
        fun qrHeading(context: Context): String {
            val name = tvName(context)
            return if (name == "TV") "Photos on the TV" else "Photos on the $name TV"
        }

        fun pageTitle(context: Context): String = "My ${tvName(context)} TV Photos"
    }
}
