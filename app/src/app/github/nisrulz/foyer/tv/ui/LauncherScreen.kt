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
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import app.github.nisrulz.foyer.tv.data.AppEntry

/**
 * The home screen view tree, built in code:
 *
 * wallpaper -> bottom scrim -> clock -> top buttons -> app row
 *
 * The activity owns lifecycle and actions. This class only draws and
 * forwards taps through the callbacks.
 */
internal class LauncherScreen(
    context: Context,
    private val onLaunch: (AppEntry) -> Unit,
    private val onSlideshow: () -> Unit,
    private val onMenu: () -> Unit
) : FrameLayout(context) {

    private val scale: Float = scaleFor(context)
    private val screenHeight: Int = resources.displayMetrics.heightPixels

    val wallpaper = WallpaperView(context)
    val clock = ClockView(context, scale)
    val apps: AppRowView

    init {
        setBackgroundColor(0xFF000000.toInt())
        clipChildren = false

        addView(wallpaper, LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        addView(buildScrim(), LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (screenHeight * 0.28f).toInt(),
            Gravity.BOTTOM))

        addView(clock, LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START))

        // The button row carries its own margins. Do not replace its params here.
        val actions = buildActionButtons()
        addView(actions, actions.layoutParams)

        val rowHeight = maxOf((screenHeight * 0.20f).toInt(), dp(context, 72))
        apps = AppRowView(context, rowHeight)
        apps.onLaunch(onLaunch)
        addView(apps, LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, rowHeight, Gravity.BOTTOM))
    }

    private fun buildScrim(): View {
        val scrim = View(context)
        scrim.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x00000000, 0x4D0F1115, 0xCC0F1115.toInt())
        )
        return scrim
    }

    private fun buildActionButtons(): View {
        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL

        val slideshowButton = actionButton("ic_slideshow", "Slideshow")
        slideshowButton.setOnClickListener { onSlideshow() }
        row.addView(slideshowButton, actionParams())

        val gear = actionButton("ic_transfer", "Transfer photos")
        gear.setOnClickListener { onMenu() }
        val gearParams = actionParams()
        gearParams.leftMargin = dp(context, 12)
        row.addView(gear, gearParams)

        val rowParams = LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END)
        rowParams.rightMargin = scaled(52)
        rowParams.topMargin = scaled(40)
        row.layoutParams = rowParams
        return row
    }

    private fun actionParams(): LinearLayout.LayoutParams {
        val size = scaled(56)
        return LinearLayout.LayoutParams(size, size)
    }

    /** dp scaled with the panel, so the buttons keep their weight on 4K. */
    private fun scaled(value: Number): Int = (dp(context, value) * scale).toInt()

    /** Vector icon in a transparent button. Focus tints the glyph, nothing else. */
    private fun actionButton(icon: String, description: String): ImageView {
        val button = ImageView(context)
        button.setImageDrawable(iconDrawable(icon))
        button.contentDescription = description
        button.scaleType = ImageView.ScaleType.FIT_CENTER
        button.setPadding(scaled(14), scaled(14), scaled(14), scaled(14))
        button.isFocusable = true
        button.isClickable = true
        button.background = circleDrawable(ICON_DISC)
        button.imageTintList = ColorStateList.valueOf(COLOR_TEXT)
        button.setOnFocusChangeListener { _, hasFocus ->
            // The disc shows the selection. The glyph stays white.
            (button.background as? GradientDrawable)
                ?.setColor(if (hasFocus) ICON_DISC_FOCUS else ICON_DISC)
        }
        return button
    }

    private companion object {
        /** 40% black. Dark enough for a white mark, still transparent on the photo. */
        private const val ICON_DISC = 0x66000000

        /** 80% accent blue for the selected button. */
        private const val ICON_DISC_FOCUS = 0xCC3D7EFF.toInt()
    }

    private fun iconDrawable(name: String): Drawable? {
        val id = resources.getIdentifier(name, "drawable", context.packageName)
        return if (id == 0) null else context.getDrawable(id)
    }
}
