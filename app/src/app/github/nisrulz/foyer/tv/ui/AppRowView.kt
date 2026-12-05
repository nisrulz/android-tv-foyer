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
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.github.nisrulz.foyer.tv.data.AppEntry

/**
 * The bottom app strip: one row, horizontal scroll only.
 *
 * Each card is the app's own 16:9 TV banner, full bleed, square corners. A
 * missing banner falls back to the icon plus label. Idle cards shrink and sit
 * flush; the selected card grows past its neighbours and draws over them.
 */
internal class AppRowView(
    context: Context,
    private val rowHeight: Int
) : FrameLayout(context) {

    private val row = LinearLayout(context)
    private var onLaunch: ((AppEntry) -> Unit)? = null

    init {
        clipChildren = false
        setPadding(0, 0, 0, dp(context, EDGE_GAP))

        val scroller = HorizontalScrollView(context)
        scroller.isHorizontalScrollBarEnabled = false
        scroller.clipToPadding = false
        scroller.clipChildren = false
        scroller.overScrollMode = View.OVER_SCROLL_NEVER

        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.clipChildren = false
        row.setPadding(0, dp(context, ROW_GAP), 0, dp(context, ROW_GAP))
        scroller.addView(row, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))

        addView(scroller, LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun onLaunch(listener: (AppEntry) -> Unit) {
        onLaunch = listener
    }

    fun show(entries: List<AppEntry>) {
        row.removeAllViews()
        for (entry in entries) {
            row.addView(tile(entry))
        }
        focusFirst()
    }

    fun focusFirst() {
        if (row.childCount > 0) row.getChildAt(0).requestFocus()
    }

    private fun tile(entry: AppEntry): View {
        val cardWidth = cardWidth()
        val cardHeight = cardHeight()
        val card = cardFor(entry, cardHeight)

        val host = FrameLayout(context)
        host.addView(card, LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        host.scaleX = IDLE_SCALE
        host.scaleY = IDLE_SCALE

        val params = LinearLayout.LayoutParams(cardWidth, cardHeight)
        params.rightMargin = idleGap(cardWidth)
        host.layoutParams = params

        host.isFocusable = true
        host.isClickable = true
        host.contentDescription = entry.label
        host.setOnClickListener { onLaunch?.invoke(entry) }
        host.setOnFocusChangeListener { view, hasFocus ->
            select(view, card, hasFocus)
        }
        return host
    }

    /**
     * The zoomed card must fit between the two row gaps, or the row clips it on
     * the top and bottom edge. So the resting card is sized from the zoom.
     */
    private fun cardHeight(): Int = (availableHeight() / FOCUS_SCALE).toInt()

    private fun availableHeight(): Int =
        rowHeight - dp(context, EDGE_GAP) - 2 * dp(context, ROW_GAP)

    private fun cardWidth(): Int = (cardHeight() * 16f / 9f).toInt()

    private fun cardFor(entry: AppEntry, cardHeight: Int): View {
        val banner = entry.banner ?: return iconCard(entry, cardHeight)
        return bannerCard(banner)
    }

    /** Close the gap the idle scale opens, then leave a hair of air. */
    private fun idleGap(cardWidth: Int): Int =
        dp(context, 4) - (cardWidth * (1f - IDLE_SCALE)).toInt()

    /** Ring, lift and zoom on focus. Reverse all three on the way out. */
    private fun select(view: View, card: View, selected: Boolean) {
        card.foreground = focusFrame(context, selected)
        view.translationZ = if (selected) 1f else 0f
        val scale = if (selected) FOCUS_SCALE else IDLE_SCALE
        view.animate().scaleX(scale).scaleY(scale).setDuration(110).start()
    }

    /** Full-bleed card for apps that ship a 16:9 TV banner. */
    private fun bannerCard(banner: Drawable): View {
        val card = LinearLayout(context)
        card.orientation = LinearLayout.VERTICAL
        card.background = squareDrawable(COLOR_CARD)

        val image = ImageView(context)
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        image.setImageDrawable(banner)
        card.addView(image, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return card
    }

    /** Fallback for an app without a banner: its icon and name on the same card. */
    private fun iconCard(entry: AppEntry, cardHeight: Int): View {
        val card = LinearLayout(context)
        card.orientation = LinearLayout.VERTICAL
        card.gravity = Gravity.CENTER
        card.background = squareDrawable(COLOR_CARD)
        card.setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8))

        val iconPx = (cardHeight * 0.44f).toInt()
        val icon = ImageView(context)
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        icon.setImageDrawable(entry.icon)
        card.addView(icon, LinearLayout.LayoutParams(iconPx, iconPx))

        val label = TextView(context)
        label.text = entry.label
        label.setTextColor(COLOR_TEXT)
        label.setTextSize(12f)
        label.gravity = Gravity.CENTER
        label.includeFontPadding = false
        label.maxLines = 1
        label.ellipsize = TextUtils.TruncateAt.END
        val labelParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        labelParams.topMargin = dp(context, 4)
        card.addView(label, labelParams)
        return card
    }

    /** Thick white ring, drawn over the card so it marks the selected tile. */
    private fun focusFrame(context: Context, focused: Boolean): Drawable? {
        if (!focused) return null
        val drawable = squareDrawable(Color.TRANSPARENT)
        drawable.setStroke(dp(context, 4), Color.WHITE)
        return drawable
    }

    private companion object {
        private const val IDLE_SCALE = 0.86f
        private const val FOCUS_SCALE = 1.12f

        /** Air between the strip and the screen edge. */
        private const val EDGE_GAP = 10

        /** Air above and below the resting cards, so the zoom has room. */
        private const val ROW_GAP = 10
    }
}
