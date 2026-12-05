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
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.github.nisrulz.foyer.tv.util.Greeting
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Greeting, thin clock, date and the one line hint.
 *
 * The clock has no card. It reads straight off the wallpaper, so the text
 * carries its own shadow.
 */
internal class ClockView(context: Context, private val scale: Float) : LinearLayout(context) {

    private val greeting: TextView
    private val time: TextView
    private val date: TextView
    private val hint: TextView

    /** Built once. The clock ticks every 15 s, so new formatters each tick is waste. */
    private val dateFormat = SimpleDateFormat(DATE_PATTERN, Locale.getDefault())
    private val timeFormat = SimpleDateFormat(TIME_PATTERN, Locale.getDefault())
    private val amPmFormat = SimpleDateFormat(AM_PM_PATTERN, Locale.getDefault())

    init {
        orientation = VERTICAL
        setPadding(
            (dp(context, 56) * scale).toInt(),
            (dp(context, 40) * scale).toInt(),
            dp(context, 24),
            dp(context, 24)
        )

        greeting = textView(15f * scale, COLOR_TEXT_DIM).apply {
            setShadowLayer(12f * scale, 0f, 2f * scale, 0xE6000000.toInt())
        }
        addView(greeting)

        time = textView(62f * scale, COLOR_TEXT).apply {
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setShadowLayer(16f * scale, 0f, 3f * scale, 0xE6000000.toInt())
        }
        val timeParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        timeParams.topMargin = dp(context, 2)
        addView(time, timeParams)

        date = textView(16f * scale, COLOR_TEXT_DIM).apply {
            setShadowLayer(12f * scale, 0f, 2f * scale, 0xE6000000.toInt())
        }
        val dateParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        dateParams.topMargin = dp(context, 4)
        addView(date, dateParams)

        hint = textView(13f * scale, COLOR_HINT).apply {
            setShadowLayer(12f, 0f, 2f, 0xE6000000.toInt())
            visibility = View.GONE
        }
        val hintParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        hintParams.topMargin = dp(context, 8)
        addView(hint, hintParams)
    }

    fun render(now: Date) {
        greeting.text = Greeting.of(hourOf(now))
        time.text = clockText(now)
        date.text = dateFormat.format(now)
    }

    fun showHint(message: String?) {
        hint.text = message
        hint.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun hourOf(now: Date): Int =
        Calendar.getInstance().apply { time = now }.get(Calendar.HOUR_OF_DAY)

    /** "11:51" big, "AM" small, both on the same baseline. */
    private fun clockText(now: Date): CharSequence {
        val suffix = amPmFormat.format(now)
        val text = SpannableStringBuilder(timeFormat.format(now))
        text.append(" ").append(suffix)
        val suffixStart = text.length - suffix.length
        text.setSpan(
            RelativeSizeSpan(AM_PM_SCALE),
            suffixStart,
            text.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return text
    }

    private fun textView(size: Float, color: Int): TextView {
        val view = TextView(context)
        view.setTextSize(size)
        view.setTextColor(color)
        return view
    }

    private companion object {
        private const val TIME_PATTERN = "h:mm"
        private const val AM_PM_PATTERN = "a"
        private const val DATE_PATTERN = "EEEE, d MMMM"
        private const val AM_PM_SCALE = 0.32f
    }
}
