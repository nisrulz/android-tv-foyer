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
import android.graphics.drawable.GradientDrawable

internal const val COLOR_TEXT = 0xFFF2F3F5.toInt()
internal const val COLOR_TEXT_DIM = 0xCCFFFFFF.toInt()
internal const val COLOR_HINT = 0xFF9EC1FF.toInt()
internal const val COLOR_CARD = 0xFF12151B.toInt()
internal const val COLOR_FOCUS = 0xFF3D7EFF.toInt()

/** 1.0 on a 1280x720 UI. Grows on bigger panels so text and padding match. */
internal fun scaleFor(context: Context): Float =
    (context.resources.displayMetrics.heightPixels / 720f).coerceIn(0.8f, 2.0f)

internal fun dp(context: Context, value: Number): Int =
    (value.toFloat() * context.resources.displayMetrics.density + 0.5f).toInt()

/** Square tile. The strip uses no corner radius. */
internal fun squareDrawable(color: Int): GradientDrawable {
    val drawable = GradientDrawable()
    drawable.shape = GradientDrawable.RECTANGLE
    drawable.cornerRadius = 0f
    drawable.setColor(color)
    return drawable
}

/** Rounded highlight for the two top buttons. */
internal fun roundedDrawable(context: Context, color: Int): GradientDrawable {
    val drawable = GradientDrawable()
    drawable.shape = GradientDrawable.RECTANGLE
    drawable.cornerRadius = dp(context, 12).toFloat()
    drawable.setColor(color)
    return drawable
}
