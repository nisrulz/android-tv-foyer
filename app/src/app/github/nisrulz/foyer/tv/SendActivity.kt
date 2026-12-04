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
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * One large code that opens the photo page on a phone or laptop.
 * Stays on screen until Back is pressed; the launcher holds its idle timer meanwhile.
 */
class SendActivity : Activity() {

    private lateinit var count: TextView
    private lateinit var urlText: TextView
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
    }

    override fun onPause() {
        super.onPause()
        PhotoServer.holdSlideshow = false
    }

    private fun buildUi() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(COLOR_BACKGROUND)
        root.setPadding(dp(32), dp(24), dp(32), dp(14))

        val title = TextView(this)
        title.text = PhotoServer.qrHeading(this)
        title.setTextSize(26f)
        title.setTextColor(COLOR_TEXT)
        title.gravity = Gravity.CENTER
        title.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        root.addView(title, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.gravity = Gravity.CENTER
        panel.setPadding(dp(20), dp(12), dp(20), dp(12))

        val background = GradientDrawable()
        background.shape = GradientDrawable.RECTANGLE
        background.cornerRadius = dp(20).toFloat()
        background.setColor(COLOR_PANEL)
        panel.background = background

        val panelParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        panelParams.topMargin = dp(10)
        root.addView(panel, panelParams)

        val heading = TextView(this)
        heading.text = "Send photos from your phone or laptop"
        heading.setTextSize(17f)
        heading.setTextColor(COLOR_TEXT)
        heading.gravity = Gravity.CENTER
        panel.addView(heading, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        qr = ImageView(this)
        qr.scaleType = ImageView.ScaleType.FIT_CENTER
        qr.setBackgroundColor(Color.WHITE)
        qr.setPadding(dp(QR_PADDING_DP), dp(QR_PADDING_DP),
            dp(QR_PADDING_DP), dp(QR_PADDING_DP))
        val qrPixels = qrSize()
        val qrParams = LinearLayout.LayoutParams(qrPixels, qrPixels)
        qrParams.topMargin = dp(12)
        panel.addView(qr, qrParams)

        val steps = TextView(this)
        steps.text = "Use the same Wi-Fi as this TV.\n" +
                "Scan the code with the camera.\n" +
                "Pick photos and tap Send."
        steps.setTextSize(13f)
        steps.setTextColor(COLOR_TEXT_DIM)
        steps.gravity = Gravity.CENTER
        steps.setLineSpacing(dp(3).toFloat(), 1f)
        val stepsParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        stepsParams.topMargin = dp(12)
        panel.addView(steps, stepsParams)

        urlText = TextView(this)
        urlText.setTextSize(15f)
        urlText.setTextColor(0xFFFFA24C.toInt())
        urlText.letterSpacing = 0.04f
        urlText.gravity = Gravity.CENTER
        urlText.typeface = Typeface.MONOSPACE
        urlText.setPadding(dp(14), dp(6), dp(14), dp(6))

        val pill = GradientDrawable()
        pill.shape = GradientDrawable.RECTANGLE
        pill.cornerRadius = dp(10).toFloat()
        pill.setColor(0x22FF9F43)
        urlText.background = pill
        val urlParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        urlParams.topMargin = dp(10)
        panel.addView(urlText, urlParams)

        val footer = LinearLayout(this)
        footer.orientation = LinearLayout.HORIZONTAL
        footer.gravity = Gravity.CENTER_VERTICAL
        val footerParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        footerParams.topMargin = dp(10)

        count = TextView(this)
        count.setTextSize(13f)
        count.setTextColor(COLOR_TEXT_DIM)
        footer.addView(count, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val back = TextView(this)
        back.text = "Press Back to return home"
        back.setTextSize(13f)
        back.setTextColor(COLOR_TEXT_DIM)
        footer.addView(back)

        root.addView(footer, footerParams)

        setContentView(root)
    }

    private fun refresh() {
        val url = PhotoServer.localUrl()
        qr.setImageBitmap(url?.let { qrBitmap(it, qrSize()) })
        urlText.text = url ?: ""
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

    /** Fits the code to a short panel; keeps 232 dp on a normal TV. */
    private fun qrSize(): Int {
        val height = resources.displayMetrics.heightPixels
        return minOf(dp(QR_DP), (height * 0.46f).toInt())
    }

    private fun dp(value: Number): Int =
        (value.toFloat() * resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        private const val COLOR_BACKGROUND = 0xFF0F1115.toInt()
        private const val COLOR_PANEL = 0xFF15181E.toInt()
        private const val COLOR_TEXT = 0xFFF2F3F5.toInt()
        private const val COLOR_TEXT_DIM = 0xFF8B919C.toInt()

        /** Largest size of the code, in dp. The real size also respects the panel height. */
        private const val QR_DP = 232
        private const val QR_PADDING_DP = 10
    }
}
