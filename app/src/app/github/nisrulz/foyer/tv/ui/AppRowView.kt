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
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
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
    private val scroller = RowScroller(context)
    private var onLaunch: ((AppEntry) -> Unit)? = null
    private var shown: List<String> = emptyList()

    init {
        clipChildren = false
        setPadding(0, 0, 0, dp(context, EDGE_GAP))

        scroller.isHorizontalScrollBarEnabled = false
        scroller.isFocusable = false
        scroller.clipToPadding = false
        scroller.clipChildren = false
        scroller.overScrollMode = View.OVER_SCROLL_NEVER

        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.clipChildren = false
        row.setPadding(
            dp(context, SCREEN_GAP), dp(context, ROW_GAP),
            dp(context, SCREEN_GAP), dp(context, ROW_GAP))
        scroller.addView(row, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))

        addView(scroller, LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun onLaunch(listener: (AppEntry) -> Unit) {
        onLaunch = listener
    }

    fun show(entries: List<AppEntry>) {
        // An unchanged list keeps the views. A resume must not rebuild every icon.
        val signature = entries.map { it.component.flattenToString() }
        if (signature == shown && row.childCount > 0) {
            focusFirst()
            return
        }
        shown = signature
        row.removeAllViews()
        for (entry in entries) {
            row.addView(tile(entry))
        }
        // The last slot must not carry the negative idle margin: it would push
        // the tile past the measured content width and the scroll could not
        // reach its right edge.
        if (row.childCount > 0) {
            val last = row.getChildAt(row.childCount - 1)
            val params = last.layoutParams as LinearLayout.LayoutParams
            params.rightMargin = 0
        }
        // Scroll clearance: at the end the zoom needs the same air the padding gives.
        row.addView(clearance())
        focusFirst()
    }

    /** Invisible tail, so the last card can zoom without losing its ring. */
    private fun clearance(): View {
        val spacer = View(context)
        spacer.layoutParams = LinearLayout.LayoutParams(dp(context, SCREEN_GAP), 1)
        return spacer
    }

    fun focusFirst() {
        if (row.childCount > 0) row.getChildAt(0).requestFocus()
    }

    private fun tile(entry: AppEntry): View {
        val cardWidth = cardWidth()
        val cardHeight = cardHeight()
        val card = cardFor(entry, cardHeight)
        card.scaleX = IDLE_SCALE
        card.scaleY = IDLE_SCALE

        // The slot is the zoomed size. Focus scrolling works on layout bounds, so
        // a slot that matches the zoom keeps the ring on screen at both row ends.
        val slotWidth = (cardWidth * FOCUS_SCALE).toInt()
        val slotHeight = (cardHeight * FOCUS_SCALE).toInt()

        val host = FrameLayout(context)
        host.clipChildren = false
        host.addView(card, LayoutParams(cardWidth, cardHeight, Gravity.CENTER))

        val params = LinearLayout.LayoutParams(slotWidth, slotHeight)
        params.rightMargin = idleGap(slotWidth, cardWidth)
        host.layoutParams = params

        host.isFocusable = true
        host.isClickable = true
        host.contentDescription = entry.label
        host.setOnClickListener { onLaunch?.invoke(entry) }
        host.setOnFocusChangeListener { view, hasFocus ->
            select(view, card, hasFocus)
            if (hasFocus) keepClearance(view)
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
    private fun idleGap(slotWidth: Int, cardWidth: Int): Int =
        dp(context, 4) - (slotWidth - (cardWidth * IDLE_SCALE).toInt())

    /**
     * Focus scrolling stops as soon as a tile is visible, which can leave the
     * end cards flush with the screen edge and their ring clipped. Nudge the
     * row so the focused slot always keeps the screen gap on both sides.
     */
    private fun keepClearance(focused: View) {
        row.post {
            val margin = dp(context, SCREEN_GAP)
            var x = scroller.scrollX
            val visibleLeft = focused.left - x
            val visibleRight = focused.right - x
            if (visibleLeft < margin) x -= margin - visibleLeft
            if (visibleRight > scroller.width - margin) {
                x += visibleRight - (scroller.width - margin)
            }
            val max = (row.width - scroller.width).coerceAtLeast(0)
            scroller.smoothScrollTo(x.coerceIn(0, max), 0)
        }
    }

    /** Ring, lift and zoom on focus. Reverse all three on the way out. */
    private fun select(view: View, card: View, selected: Boolean) {
        card.foreground = focusFrame(context, selected)
        view.translationZ = if (selected) 1f else 0f
        val scale = if (selected) FOCUS_SCALE else IDLE_SCALE
        card.animate().scaleX(scale).scaleY(scale).setDuration(110).start()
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

    /**
     * One ring in the same blue as the top buttons. White would vanish on a
     * white banner, so the accent colour does the work on every card.
     */
    private fun focusFrame(context: Context, focused: Boolean): Drawable? {
        if (!focused) return null
        val drawable = squareDrawable(Color.TRANSPARENT)
        drawable.setStroke(dp(context, 4), COLOR_FOCUS)
        return drawable
    }

    /**
     * The stock scroller jumps just far enough to show a child, which fights the
     * clearance nudge and can swallow focus. Scrolling is ours alone.
     */
    private class RowScroller(context: Context) : HorizontalScrollView(context) {
        override fun requestChildRectangleOnScreen(
            child: View,
            rect: Rect,
            immediate: Boolean
        ): Boolean = false
    }

    private companion object {
        private const val IDLE_SCALE = 0.86f
        private const val FOCUS_SCALE = 1.12f

        /** Air around the whole screen content. */
        private const val SCREEN_GAP = 8

        /** Air between the strip and the screen edge. */
        private const val EDGE_GAP = 10

        /** Air above and below the resting cards, so the zoom has room. */
        private const val ROW_GAP = 10
    }
}
