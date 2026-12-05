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
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import android.widget.Toast

/**
 * One large code that opens the photo page on a phone or laptop.
 * Stays on screen until Back is pressed; the launcher holds its idle timer meanwhile.
 */
class SendActivity : Activity() {

    private lateinit var count: TextView
    private lateinit var urlText: TextView
    private lateinit var passText: TextView
    private lateinit var regen: TextView
    private lateinit var qr: ImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PhotoServer.start(this)
        buildUi()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        PhotoServer.holdSlideshow = true
        PhotoServer.start(this)
        refresh()
        regen.post { regen.requestFocus() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::regen.isInitialized) regen.requestFocus()
    }

    override fun onPause() {
        super.onPause()
        PhotoServer.holdSlideshow = false
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_BACKGROUND)
            setPadding(dp(32), dp(24), dp(32), dp(14))
        }

        root.addView(
            TextView(this).apply {
                text = PhotoServer.qrHeading(this@SendActivity)
                setTextSize(26f)
                setTextColor(COLOR_TEXT)
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            },
            matchWidth()
        )

        val main = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        root.addView(main, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { topMargin = dp(12) })

        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = panelBackground()
        }
        main.addView(left, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
        ))
        left.addView(Space(this), weightedSpace())

        qr = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.WHITE)
            setPadding(dp(QR_PADDING_DP), dp(QR_PADDING_DP),
                dp(QR_PADDING_DP), dp(QR_PADDING_DP))
        }
        val qrPixels = qrSize()
        left.addView(qr, LinearLayout.LayoutParams(qrPixels, qrPixels))
        left.addView(
            TextView(this).apply {
                text = "Scan with the camera"
                setTextSize(12f)
                setTextColor(COLOR_TEXT_DIM)
                gravity = Gravity.CENTER
            },
            matchWidth().apply { topMargin = dp(12) }
        )
        left.addView(Space(this), weightedSpace())

        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(16), dp(22), dp(16))
            background = panelBackground()
        }
        main.addView(right, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
        ).apply { leftMargin = dp(16) })
        right.addView(Space(this), weightedSpace())

        right.addView(
            TextView(this).apply {
                text = "Send photos from your phone or laptop"
                setTextSize(19f)
                setTextColor(COLOR_TEXT)
                gravity = Gravity.CENTER
            },
            matchWidth()
        )
        right.addView(
            TextView(this).apply {
                text = "Use the same Wi-Fi as this TV.\n" +
                    "Scan the code, or open the address and type the words.\n" +
                    "Pick photos and tap Send."
                setTextSize(13f)
                setTextColor(COLOR_TEXT_DIM)
                gravity = Gravity.CENTER
                setLineSpacing(dp(3).toFloat(), 1f)
            },
            matchWidth().apply { topMargin = dp(10) }
        )

        urlText = TextView(this).apply {
            setTextSize(15f)
            setTextColor(0xFFFFA24C.toInt())
            letterSpacing = 0.04f
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = pillBackground(0x22FF9F43)
        }
        right.addView(urlText, matchWidth().apply { topMargin = dp(16) })

        right.addView(
            TextView(this).apply {
                text = "PASSPHRASE"
                setTextSize(11f)
                setTextColor(COLOR_TEXT_DIM)
                gravity = Gravity.CENTER
                letterSpacing = 0.12f
            },
            matchWidth().apply { topMargin = dp(16) }
        )

        passText = TextView(this).apply {
            setTextSize(20f)
            setTextColor(0xFF9CC4FF.toInt())
            letterSpacing = 0.06f
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = pillBackground(0x224C8DFF)
        }
        right.addView(passText, matchWidth().apply { topMargin = dp(6) })

        regen = TextView(this).apply {
            text = "New passphrase"
            setTextSize(14f)
            setTextColor(COLOR_TEXT)
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = pillBackground(0x223A3F4A)
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setOnFocusChangeListener { view, hasFocus ->
                view.background = pillBackground(if (hasFocus) 0x554C8DFF else 0x223A3F4A)
                (view as TextView).setTextColor(if (hasFocus) Color.WHITE else COLOR_TEXT)
            }
            setOnClickListener { confirmRegenerate() }
        }
        right.addView(regen, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(18)
            gravity = Gravity.CENTER_HORIZONTAL
        })
        right.addView(Space(this), weightedSpace())

        count = TextView(this).apply {
            setTextSize(13f)
            setTextColor(COLOR_TEXT_DIM)
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        footer.addView(count, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ))
        footer.addView(
            TextView(this).apply {
                text = "Press Back to return home"
                setTextSize(13f)
                setTextColor(COLOR_TEXT_DIM)
            }
        )
        root.addView(footer, matchWidth().apply { topMargin = dp(10) })

        setContentView(root)
    }

    private fun matchWidth(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )

    private fun weightedSpace(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)

    private fun panelBackground(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(20).toFloat()
        setColor(COLOR_PANEL)
    }

    private fun pillBackground(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(10).toFloat()
        setColor(color)
    }

    private fun confirmRegenerate() {
        AlertDialog.Builder(this)
            .setTitle("New passphrase?")
            .setMessage("The current phone link and any open page will stop working.")
            .setNegativeButton("Cancel") { _, _ -> regen.requestFocus() }
            .setPositiveButton("New passphrase") { _, _ ->
                PhotoStore.regenerateToken(this)
                PhotoStore.audit(this, "passphrase regenerated")
                refresh()
                Toast.makeText(this, "New passphrase ready. Scan the code again.",
                    Toast.LENGTH_LONG).show()
                regen.requestFocus()
            }
            .show()
    }

    private fun refresh() {
        val url = PhotoServer.localUrl(this)
        qr.setImageBitmap(url?.let { qrBitmap(it, qrSize()) })
        urlText.text = url?.substringBefore("?") ?: ""
        passText.text = url?.let { PhotoStore.token(this) } ?: ""
        count.text = "${PhotoStore.images(this).size} photos on this TV"
    }

    private fun qrBitmap(text: String, pixels: Int): Bitmap {
        val code = QrCode.encode(text)
        val size = code.size
        val quiet = 4
        val modules = size + quiet * 2
        val scale = maxOf(1, pixels / modules)
        val total = modules * scale
        val bitmap = Bitmap.createBitmap(total, total, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        val offset = quiet * scale
        for (row in 0 until size) {
            for (column in 0 until size) {
                if (code.isDark(row, column)) {
                    val left = offset + column * scale
                    val top = offset + row * scale
                    for (y in 0 until scale) {
                        for (x in 0 until scale) {
                            bitmap.setPixel(left + x, top + y, Color.BLACK)
                        }
                    }
                }
            }
        }
        return bitmap
    }

    /** The left pane is about half the screen; keep the code large but inside it. */
    private fun qrSize(): Int {
        val width = resources.displayMetrics.widthPixels
        val height = resources.displayMetrics.heightPixels
        return minOf(dp(QR_DP), (height * 0.55f).toInt(), (width * 0.38f).toInt())
    }

    private fun dp(value: Number): Int =
        (value.toFloat() * resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        private const val COLOR_BACKGROUND = 0xFF0F1115.toInt()
        private const val COLOR_PANEL = 0xFF15181E.toInt()
        private const val COLOR_TEXT = 0xFFF2F3F5.toInt()
        private const val COLOR_TEXT_DIM = 0xFF8B919C.toInt()

        /** Largest size of the code, in dp. The real size also respects the pane. */
        private const val QR_DP = 300
        private const val QR_PADDING_DP = 10
    }
}
