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
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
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

    /** Caps the sockets that can wait at one time. Extra clients are closed at once. */
    private val connections = Semaphore(MAX_CONNECTIONS)

    /** One upload at a time, so the folder quota cannot be raced. */
    private val uploadPermit = Semaphore(1)

    /** A line or header block above the limit is a bad request, not a slow read. */
    private class LineTooLong : Exception()

    /**
     * Binds the saved port. If another app already holds it, the next free port is
     * taken and saved, so this TV keeps the same address from then on.
     */
    private fun openSocket(): ServerSocket? {
        val bind = address()
            ?.let { runCatching { InetAddress.getByName(it) }.getOrNull() }
            ?: return null
        val preferred = PhotoStore.port(context).takeIf { it > 0 } ?: DEFAULT_PORT
        for (candidate in preferred until minOf(preferred + 40, 65536)) {
            runCatching { ServerSocket(candidate, BACKLOG, bind) }
                .onSuccess { socket ->
                    port = candidate
                    PhotoStore.setPort(context, candidate)
                    return socket
                }
        }
        return null
    }

    private fun accept(server: ServerSocket?) {
        server ?: return
        try {
            while (running) {
                val client = server.accept()
                if (!connections.tryAcquire()) {
                    client.closeQuietly()
                    continue
                }
                try {
                    workers.execute {
                        try {
                            handle(client)
                        } finally {
                            connections.release()
                        }
                    }
                } catch (rejected: Exception) {
                    connections.release()
                    client.closeQuietly()
                }
            }
        } catch (ignored: IOException) {
        }
    }

    private fun handle(client: Socket) {
        try {
            client.use { socket ->
                socket.soTimeout = REQUEST_TIMEOUT_MS
                val input = socket.getInputStream()
                val out = socket.getOutputStream()
                try {
                    serve(input, out)
                } catch (tooLong: LineTooLong) {
                    try {
                        writeResponse(out, 431, "text/plain", "request too large")
                    } catch (ignored: Exception) {
                    }
                }
            }
        } catch (error: Exception) {
            logDebug { "request failed: ${error.javaClass.simpleName}" }
        }
    }

    private fun Socket.closeQuietly() {
        try {
            close()
        } catch (ignored: IOException) {
        }
    }

    /**
     * Reads one request. The address and the token are checked before any route
     * runs, so a client on the LAN cannot read, delete or add photos without the
     * code shown on the TV.
     */
    private fun serve(input: InputStream, out: OutputStream) {
        val requestLine = readLine(input)
        if (requestLine.isNullOrEmpty()) {
            writeResponse(out, 400, "text/plain", "bad request")
            return
        }
        val parts = requestLine.split(" ")
        if (parts.size < 2) {
            writeResponse(out, 400, "text/plain", "bad request")
            return
        }
        val method = parts[0]
        val path = parts[1]

        val headers = HashMap<String, String>()
        var headerCount = 0
        var headersDone = false
        while (!headersDone) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) {
                headersDone = true
                break
            }
            if (++headerCount > MAX_HEADERS) throw LineTooLong()
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                    line.substring(colon + 1).trim()
            }
        }
        if (!headersDone) throw LineTooLong()

        logDebug { "req $method ${path.substringBefore('?')} origin=${headers["origin"]}" }

        // A browser may wait for this before it sends a form body.
        if (headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
            out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.UTF_8))
            out.flush()
        }

        if (!hostAllowed(headers["host"])) {
            writeResponse(out, 403, "text/plain", "wrong address")
            return
        }
        if (!originAllowed(headers["origin"])) {
            writeResponse(out, 403, "text/plain", "cross-site request blocked")
            return
        }
        if (!isPublic(path) && !authorized(path, headers)) {
            Thread.sleep(AUTH_FAIL_DELAY_MS)
            writeResponse(out, 401, "text/plain", "open the link shown on the TV")
            return
        }

        when {
            method == "POST" && path.startsWith("/unlock") ->
                handleUnlock(input, out, headers, null)
            method == "GET" && path.startsWith("/unlock") && queryParam(path, "pass") != null ->
                handleUnlock(input, out, headers, queryParam(path, "pass"))
            method == "GET" && path.startsWith("/unlock") ->
                writeRedirect(out, absoluteRoot(headers), "")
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
                    "{\"idle_ms\":" + PhotoStore.idleMs(context) +
                        ",\"debug\":" + PhotoStore.debugLogs(context) +
                        ",\"folders\":" + foldersJson() + "}")
            method == "GET" && path.startsWith("/audit") ->
                writeResponse(out, 200, "text/plain; charset=utf-8",
                    PhotoStore.auditLog(context))
            method == "POST" && path.startsWith("/idle") -> handleIdle(out, path)
            method == "POST" && path.startsWith("/debug") -> handleDebug(out, path)
            method == "POST" && path.startsWith("/folder") -> handleFolder(out, path)
            method == "GET" && (path == "/" || path.startsWith("/?")) -> {
                if (!authorized(path, headers)) {
                    Thread.sleep(AUTH_FAIL_DELAY_MS)
                    writeResponse(out, 401, "text/html; charset=utf-8", loginPage(""))
                    return
                }
                writeResponse(out, 200, "text/html; charset=utf-8",
                    page(PhotoStore.images(context).size), tokenCookie())
            }
            else -> writeResponse(out, 404, "text/plain", "not found")
        }
    }

    /**
     * True for the page shell and the icons. They hold no photo data and no
     * address, so the browser can fetch them before it has the cookie.
     */
    private fun isPublic(path: String): Boolean {
        val clean = path.substringBefore('?')
        return clean == "/" || clean == "/unlock" ||
            clean == "/style.css" || clean == "/script.js" ||
            clean == "/icon-192.png" || clean == "/icon-512.png" ||
            clean == "/apple-touch-icon.png" || clean == "/manifest.webmanifest"
    }

    private fun authorized(path: String, headers: Map<String, String>): Boolean {
        val expected = PhotoStore.token(context)
        return listOf(
            queryParam(path, "k"),
            headers["x-foyer-token"],
            cookieToken(headers)
        ).any { tokenMatches(expected, it) }
    }

    private fun tokenMatches(expected: String, given: String?): Boolean {
        if (given.isNullOrEmpty()) return false
        val normalized = given.trim().lowercase(Locale.US)
            .replace(SEPARATORS, "-")
            .trim('-')
        if (normalized.isEmpty()) return false
        if (MessageDigest.isEqual(
                expected.toByteArray(Charsets.UTF_8),
                normalized.toByteArray(Charsets.UTF_8)
            )
        ) {
            return true
        }
        val expectedFlat = expected.replace("-", "")
        val givenFlat = normalized.replace("-", "")
        return expectedFlat.isNotEmpty() && MessageDigest.isEqual(
            expectedFlat.toByteArray(Charsets.UTF_8),
            givenFlat.toByteArray(Charsets.UTF_8)
        )
    }

    /** The cookie is set by the first valid QR visit, so later opens need no query. */
    private fun cookieToken(headers: Map<String, String>): String? =
        headers["cookie"]
            ?.split(';')
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("$TOKEN_COOKIE=") }
            ?.substringAfter('=')
            ?.trim()

    /**
     * Rejects a Host that is not one of this TV's own addresses. This stops DNS
     * rebinding, where a public name points at the TV after the page has loaded.
     */
    private fun hostAllowed(host: String?): Boolean {
        val name = host
            ?.takeIf { it.isNotEmpty() }
            ?.let {
                if (it.startsWith("[")) it.substringAfter('[').substringBefore(']')
                else it.substringBefore(':')
            }
            ?.lowercase(Locale.US)
            ?: return true
        return name == "localhost" || name == "127.0.0.1" || name == "::1" ||
            localAddresses().contains(name)
    }

    /** A cross-origin form or fetch is refused before it can change anything. */
    private fun originAllowed(origin: String?): Boolean =
        origin
            ?.takeIf { it.isNotEmpty() }
            ?.let {
                it.startsWith("http://") &&
                    hostAllowed(it.removePrefix("http://").trimEnd('/'))
            }
            ?: true

    private fun localAddresses(): Set<String> = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces())
            .filter { it.isUp }
            .flatMap { Collections.list(it.inetAddresses) }
            .filterIsInstance<Inet4Address>()
            .filterNot { it.isLoopbackAddress }
            .mapNotNull { it.hostAddress }
            .toSet()
    }.getOrDefault(emptySet())

    /** Serves a text asset with one placeholder replaced. */
    private fun writeText(out: OutputStream, name: String, type: String,
                          title: String?, tvName: String?) {
        var body = readAsset(name)
        if (body == null) {
            writeResponse(out, 404, "text/plain", "not found")
            return
        }
        if (title != null) {
            body = body.replace("__TV__", jsonEscape(tvName ?: title))
                .replace("__TITLE__", jsonEscape(title))
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.0 200 OK\r\n" +
                "Content-Type: $type\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Cache-Control: no-store\r\n" +
                "X-Content-Type-Options: nosniff\r\n" +
                "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun writeAsset(out: OutputStream, name: String, type: String, maxAgeSeconds: Int) {
        val bytes = context.assets.open(name).use { it.readBytes() }
        val cache = if (maxAgeSeconds > 0) {
            "Cache-Control: max-age=$maxAgeSeconds\r\n"
        } else {
            "Cache-Control: no-store\r\n"
        }
        val head = "HTTP/1.0 200 OK\r\n" +
                "Content-Type: $type\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                cache +
                "X-Content-Type-Options: nosniff\r\n" +
                "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    /**
     * The form posts the four words. A correct passphrase sets the cookie and
     * sends the browser back to the photo page.
     */
    private fun handleUnlock(input: InputStream, out: OutputStream,
                             headers: Map<String, String>, given: String?) {
        val typed = given ?: formValue(input, headers, "pass")
        val expected = PhotoStore.token(context)
        val matched = tokenMatches(expected, typed)
        logDebug {
            "unlock len=${headers["content-length"]} match=$matched " +
                "origin=${headers["origin"]}"
        }
        if (matched) {
            val grant = absoluteRoot(headers) + "?k=" + URLEncoder.encode(expected, "UTF-8")
            writeRedirect(out, grant, tokenCookie())
            return
        }
        Thread.sleep(AUTH_FAIL_DELAY_MS)
        writeResponse(out, 401, "text/html; charset=utf-8",
            loginPage("That passphrase is not right. Try again."))
    }

    /** Reads one field from a form body. The body is capped before it is read. */
    private fun formValue(input: InputStream, headers: Map<String, String>,
                          key: String): String? {
        val length = headers["content-length"]?.toLongOrNull() ?: return null
        if (length <= 0 || length > MAX_FORM) return null
        val body = ByteArray(length.toInt())
        var read = 0
        try {
            while (read < body.size) {
                val count = input.read(body, read, body.size - read)
                if (count < 0) break
                read += count
            }
        } catch (ignored: Exception) {
            return null
        }
        if (read < body.size) return null
        val text = String(body, 0, read, Charsets.UTF_8)
        for (pair in text.split('&')) {
            val equal = pair.indexOf('=')
            if (equal > 0 && pair.substring(0, equal) == key) {
                return try {
                    URLDecoder.decode(pair.substring(equal + 1), "UTF-8")
                } catch (ignored: Exception) {
                    null
                }
            }
        }
        return null
    }

    private fun loginPage(error: String): String {
        val html = readAsset("login.html")
            ?: "<!doctype html><html><body><form method=post action=/unlock>" +
                "<input name=pass><button>Open</button></form></body></html>"
        return html.replace("__TITLE__", htmlEscape(pageTitle(context)))
            .replace("__TV__", htmlEscape(tvName(context)))
            .replace("__ERROR__", htmlEscape(error))
    }

    private fun tokenCookie(): String =
        "Set-Cookie: $TOKEN_COOKIE=${PhotoStore.token(context)}; " +
            "Path=/; HttpOnly; SameSite=Strict; Max-Age=31536000\r\n"

    private fun writeRedirect(out: OutputStream, location: String, extraHeaders: String) {
        val body = "<!doctype html><meta charset=\"utf-8\">" +
            "<a href=\"" + htmlEscape(location) + "\">Open photos</a>"
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.0 303 See Other\r\n" +
            "Location: $location\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "X-Frame-Options: DENY\r\n" +
            "Referrer-Policy: no-referrer\r\n" +
            extraHeaders +
            "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    /** Absolute root URL, so a browser never sees a bare relative redirect. */
    private fun absoluteRoot(headers: Map<String, String>): String =
        headers["host"]
            ?.takeIf { it.isNotEmpty() }
            ?.let { "http://$it/" }
            ?: "http://${address() ?: "127.0.0.1"}:$port/"

    private fun handleUpload(input: InputStream, out: OutputStream, path: String,
                             headers: Map<String, String>) {
        val rawName = queryParam(path, "name")
        if (rawName.isNullOrEmpty()) {
            writeResponse(out, 400, "text/plain", "missing name")
            return
        }
        val name = safeName(rawName)
        if (name == null) {
            writeResponse(out, 400, "text/plain", "unsupported file type")
            return
        }

        val length = headers["content-length"]?.toLongOrNull() ?: 0L
        if (length <= 0 || length > MAX_UPLOAD) {
            writeResponse(out, 413, "text/plain", "file too large")
            return
        }

        if (!uploadPermit.tryAcquire()) {
            writeResponse(out, 503, "text/plain", "another upload is running")
            return
        }
        try {
            val dir = PhotoStore.uploadDir(context)
            if (!dir.exists() && !dir.mkdirs()) {
                writeResponse(out, 507, "text/plain", "cannot create folder")
                return
            }
            val existing = dir.listFiles()?.filter { it.isFile } ?: emptyList()
            val used = existing.sumOf { it.length() }
            if (existing.size >= MAX_UPLOAD_FILES || used + length > MAX_UPLOAD_TOTAL) {
                writeResponse(out, 507, "text/plain", "slideshow folder is full")
                return
            }
            if (dir.usableSpace - length < MIN_FREE_BYTES) {
                writeResponse(out, 507, "text/plain", "not enough free space")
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
            if (!cleanUpload(target)) {
                target.delete()
                PhotoStore.audit(context, "upload rejected ${target.name}")
                writeResponse(out, 415, "text/plain", "not an image")
                return
            }

            PhotoStore.invalidate()
            PhotoStore.addToSelection(context, target.absolutePath)
            PhotoStore.audit(context, "upload ${target.name}")
            writeResponse(out, 200, "text/plain", "ok")
        } finally {
            uploadPermit.release()
        }
    }

    /**
     * Decode and re-encode the upload. This rejects malformed images and strips
     * EXIF and other metadata before the file is shown.
     */
    private fun cleanUpload(target: File): Boolean {
        val bitmap = PhotoStore.decode(
            context,
            target.absolutePath,
            UPLOAD_MAX_EDGE,
            UPLOAD_MAX_EDGE,
            Bitmap.Config.ARGB_8888
        ) ?: return false
        val format = if (target.name.endsWith(".png", ignoreCase = true)) {
            Bitmap.CompressFormat.PNG
        } else {
            Bitmap.CompressFormat.JPEG
        }
        val saved = runCatching {
            FileOutputStream(target).use { out ->
                bitmap.compress(format, if (format == Bitmap.CompressFormat.PNG) 100 else 90, out)
            }
        }.getOrDefault(false)
        bitmap.recycle()
        return saved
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

    /** Debug lines go to logcat only when the page setting is on. */
    private fun logDebug(message: () -> String) {
        if (PhotoStore.debugLogs(context)) Log.d(TAG, message())
    }

    /** Turns the request log on or off. Off is the default. */
    private fun handleDebug(out: OutputStream, path: String) {
        val on = when (queryParam(path, "on")) {
            "1" -> true
            "0" -> false
            else -> {
                writeResponse(out, 400, "text/plain", "missing on")
                return
            }
        }
        PhotoStore.setDebugLogs(context, on)
        if (on) Log.d(TAG, "debug logs on")
        PhotoStore.audit(context, "debug ${if (on) "on" else "off"}")
        writeResponse(out, 200, "text/plain", if (on) "on" else "off")
    }

    /** Turns one MediaStore bucket on or off for the slideshow. */
    private fun handleFolder(out: OutputStream, path: String) {
        val name = queryParam(path, "name")
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it.length <= 120 }
        if (name == null) {
            writeResponse(out, 400, "text/plain", "missing folder")
            return
        }
        val on = queryParam(path, "on") != "0"
        PhotoStore.setFolder(context, name, on)
        PhotoStore.audit(context, "folder ${if (on) "on" else "off"} $name")
        writeResponse(out, 200, "text/plain", "ok")
    }

    private fun foldersJson(): String =
        PhotoStore.folderStates(context).joinToString(prefix = "[", postfix = "]") { folder ->
            "{\"name\":\"${jsonEscape(folder.name)}\",\"on\":${folder.on}}"
        }

    private fun handleSelect(out: OutputStream, path: String) {
        val id = resolve(queryParam(path, "name"))
        if (id == null) {
            writeResponse(out, 404, "text/plain", "not found")
            return
        }
        val selected = queryParam(path, "on") != "0"
        PhotoStore.setSelected(context, id, selected)
        writeResponse(out, 200, "text/plain", "ok")
    }

    private fun handleDelete(out: OutputStream, path: String) {
        val file = resolveUpload(queryParam(path, "name"))
        if (file == null) {
            PhotoStore.audit(context, "delete refused")
            writeResponse(out, 403, "text/plain", "only uploaded photos can be deleted")
            return
        }
        val absolute = file.absolutePath
        val deleted = file.delete()
        if (deleted) {
            PhotoStore.forget(context, absolute)
            PhotoStore.invalidate()
            PhotoStore.audit(context, "delete ${file.name}")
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
        val id = resolve(queryParam(path, "name"))
        if (id == null) {
            writeResponse(out, 404, "text/plain", "not found")
            return
        }
        val photo = PhotoStore.entry(context, id)
        if (photo == null) {
            writeResponse(out, 404, "text/plain", "not found")
            return
        }
        val tag = "\"" + photo.version.toString(16) + "\""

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
            val bitmap = PhotoStore.decode(context, id, THUMB_SIZE, THUMB_SIZE)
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
        val selected = PhotoStore.selected(context).toSet()
        return PhotoStore.entries(context).joinToString(prefix = "[", postfix = "]") { photo ->
            "{\"name\":\"${jsonEscape(photo.name)}\"," +
                "\"selected\":${photo.id in selected}," +
                "\"del\":${photo.deletable}," +
                "\"v\":${photo.version}}"
        }
    }

    private fun resolve(name: String?): String? =
        name
            ?.let { baseName(it) }
            ?.let { base -> PhotoStore.entries(context).firstOrNull { it.name == base }?.id }

    /** Only files in the app-private upload folder can be deleted from the page. */
    private fun resolveUpload(name: String?): File? =
        name
            ?.let { baseName(it) }
            ?.takeIf { it.isNotEmpty() }
            ?.let { base ->
                PhotoStore.uploadDir(context).listFiles()
                    ?.firstOrNull { it.isFile && it.name == base }
            }

    private fun page(photoCount: Int): String {
        val url = localUrl(context) ?: "the TV address"
        val html = readAsset("index.html")
            ?: "<!doctype html><html><body><h1>TV Photos</h1><p>" +
                htmlEscape(url) + "</p></body></html>"
        return html.replace("__TITLE__", htmlEscape(pageTitle(context)))
            .replace("__CREDIT__", "")
            .replace("__URL__", htmlEscape(url))
            .replace("__COUNT__", photoCount.toString())
    }

    private fun readAsset(name: String): String? = runCatching {
        context.assets.open(name).use { it.readBytes().toString(Charsets.UTF_8) }
    }.getOrNull()

    companion object {
        /** Set while a settings screen is open, so the idle timer stays quiet. */
        @Volatile
        @JvmStatic
        var holdSlideshow = false

        /** First choice. The port actually used is kept in prefs, so a TV keeps its own port. */
        const val DEFAULT_PORT = 8488

        private const val MAX_UPLOAD = 30L * 1024 * 1024
        private const val UPLOAD_MAX_EDGE = 4096

        /** Keep the page usable on a 1 GB TV, and stop a single client from filling it. */
        private const val MAX_UPLOAD_FILES = 500
        private const val MAX_UPLOAD_TOTAL = 1L * 1024 * 1024 * 1024
        private const val MIN_FREE_BYTES = 256L * 1024 * 1024

        /** Bounds on the request parser and the accept loop. */
        private const val MAX_LINE = 8 * 1024
        private const val MAX_HEADERS = 100
        private const val MAX_CONNECTIONS = 16
        private const val BACKLOG = 50
        private const val REQUEST_TIMEOUT_MS = 30_000

        /** The unlock form is tiny. A slow wrong guess costs a short pause. */
        private const val MAX_FORM = 2048
        private const val AUTH_FAIL_DELAY_MS = 250L

        /** Name of the cookie that holds the token after the first QR visit. */
        private const val TOKEN_COOKIE = "foyer_token"

        private const val TAG = "Foyer"

        /** Spaces, en dashes, underscores and repeats all count as one separator. */
        private val SEPARATORS = Regex("[^a-z0-9]+")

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
            val socket = server.openSocket() ?: return
            server.running = true
            Thread({ server.accept(socket) }, "photo-http").apply {
                isDaemon = true
                start()
            }
        }

        private fun jsonEscape(value: String): String {
            val out = StringBuilder(value.length + 8)
            for (character in value) {
                when (character) {
                    '\\' -> out.append("\\\\")
                    '"' -> out.append("\\\"")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    else -> if (character < ' ') {
                        out.append(String.format(Locale.US, "\\u%04x", character.code))
                    } else {
                        out.append(character)
                    }
                }
            }
            return out.toString()
        }

        private fun htmlEscape(value: String): String = value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

        private fun unique(dir: File, name: String): File {
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val extension = if (dot > 0) name.substring(dot) else ""
            return generateSequence(0) { it + 1 }
                .map { index -> File(dir, if (index == 0) name else "$base-$index$extension") }
                .first { !it.exists() }
        }

        private fun baseName(raw: String): String =
            raw.substring(maxOf(raw.lastIndexOf('/'), raw.lastIndexOf('\\')) + 1)

        private fun safeName(raw: String): String? {
            val name = baseName(raw).replace(Regex("[^A-Za-z0-9._-]"), "_")
            val lower = name.lowercase(Locale.US)
            return when {
                lower.endsWith(".png") || lower.endsWith(".jpg") ||
                    lower.endsWith(".jpeg") -> name
                lower.endsWith(".webp") || lower.endsWith(".bmp") ->
                    name.substringBeforeLast('.') + ".jpg"
                else -> null
            }
        }

        private fun queryParam(path: String, key: String): String? =
            path.substringAfter('?', "")
                .split('&')
                .asSequence()
                .map { it.substringBefore('=') to it.substringAfter('=', "") }
                .firstOrNull { (name, _) -> name == key }
                ?.second
                ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }

        private fun readLine(input: InputStream): String? {
            val buffer = ByteArrayOutputStream()
            var value = input.read()
            while (value != -1 && value != '\n'.code) {
                if (value != '\r'.code) {
                    if (buffer.size() >= MAX_LINE) throw LineTooLong()
                    buffer.write(value)
                }
                value = input.read()
            }
            if (value == -1 && buffer.size() == 0) return null
            return buffer.toString(Charsets.UTF_8.name())
        }

        private fun writeResponse(out: OutputStream, code: Int, type: String, body: String,
                                  extraHeaders: String = "") {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val head = StringBuilder()
            head.append("HTTP/1.0 $code ${reason(code)}\r\n")
                .append("Content-Type: $type\r\n")
                .append("Content-Length: ${bytes.size}\r\n")
                .append("Cache-Control: no-store\r\n")
                .append("X-Content-Type-Options: nosniff\r\n")
                .append("X-Frame-Options: DENY\r\n")
                .append("Referrer-Policy: no-referrer\r\n")
            if (type.startsWith("text/html")) {
                head.append("Content-Security-Policy: default-src 'self'; ")
                    .append("img-src 'self' data:; style-src 'self' 'unsafe-inline'; ")
                    .append("script-src 'self'; connect-src 'self'; ")
                    .append("frame-ancestors 'none'; base-uri 'none'; form-action 'self'\r\n")
            }
            head.append(extraHeaders)
            head.append("Connection: close\r\n\r\n")
            out.write(head.toString().toByteArray(Charsets.UTF_8))
            out.write(bytes)
            out.flush()
        }

        private fun reason(code: Int): String = when (code) {
            200 -> "OK"
            304 -> "Not Modified"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            415 -> "Unsupported Media Type"
            431 -> "Request Header Fields Too Large"
            500 -> "Internal Server Error"
            503 -> "Service Unavailable"
            507 -> "Insufficient Storage"
            else -> "OK"
        }

        fun address(): String? = runCatching {
            Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { !it.isLoopback && it.isUp }
                .flatMap { Collections.list(it.inetAddresses) }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull()

        /** Full address of the page, for the QR code on the TV. It carries the token. */
        fun localUrl(context: Context): String? {
            val ip = address() ?: return null
            val currentPort = instance?.port ?: DEFAULT_PORT
            return "http://$ip:$currentPort/?k=${PhotoStore.token(context)}"
        }

        /** Name of the TV, for the page title. "Living Room TV" becomes "Living Room". */
        fun tvName(context: Context): String {
            val stored = runCatching {
                Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
            }.getOrNull()
            return (stored?.takeIf { it.isNotBlank() }
                ?: Build.MODEL?.takeIf { it.isNotBlank() }
                ?: "TV")
                .trim()
                .removeSuffix(" TV")
                .removeSuffix(" tv")
                .trim()
                .ifEmpty { "TV" }
        }

        /** Heading for the QR screen, for example "Photos on the Bedroom TV". */
        fun qrHeading(context: Context): String {
            val name = tvName(context)
            return if (name == "TV") "Photos on the TV" else "Photos on the $name TV"
        }

        fun pageTitle(context: Context): String = "My ${tvName(context)} TV Photos"
    }
}
