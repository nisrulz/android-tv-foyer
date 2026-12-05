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

package app.github.nisrulz.foyer.tv.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Build
import java.util.HashSet

/**
 * Reads the launchable apps from the package manager and sorts them for the row.
 *
 * The order is: normal apps first, then the Play Store, then Settings. Inside a
 * group the most launched app comes first, then the name.
 */
internal class AppCatalog(
    private val context: Context,
    private val usage: (String) -> Int
) {

    private val pm: PackageManager = context.packageManager

    /** The package list changes rarely, so a resume does not reload every icon. */
    private var cached: List<AppEntry> = emptyList()
    private var cachedAt = 0L

    fun load(): List<AppEntry> {
        val now = System.currentTimeMillis()
        val age = now - cachedAt
        if (age >= 0 && age < CACHE_MS) return cached
        // Leanback is the TV category. Some boxes only register the phone one.
        val resolved = query(Intent.CATEGORY_LEANBACK_LAUNCHER)
            .ifEmpty { query(Intent.CATEGORY_LAUNCHER) }
        val list = (entries(resolved) + listOfNotNull(settingsTile())).sortedWith(order())
        cached = list
        cachedAt = now
        return list
    }

    private fun entries(resolved: List<ResolveInfo>): List<AppEntry> {
        val found = ArrayList<AppEntry>()
        val seen = HashSet<String>()
        for (info in resolved) {
            val activity = info.activityInfo ?: continue
            val packageName = activity.packageName ?: continue
            if (packageName == context.packageName) continue
            val component = ComponentName(packageName, activity.name)
            if (!seen.add(component.flattenToString())) continue
            found.add(
                AppEntry(
                    component,
                    info.loadLabel(pm).toString(),
                    info.loadIcon(pm),
                    bannerOf(activity)
                )
            )
        }
        return found
    }

    /** Normal apps, then Play Store, then Settings. Most used first inside a group. */
    private fun order(): Comparator<AppEntry> =
        compareBy<AppEntry> { tailRank(it) }
            .thenByDescending { usage(it.component.flattenToString()) }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label }

    private fun query(category: String): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_MAIN)
        intent.addCategory(category)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            pm.queryIntentActivities(intent, 0)
        }
    }

    /** 0 for a normal app, 1 for the Play Store, 2 for Settings. */
    private fun tailRank(entry: AppEntry): Int {
        return when (entry.packageName) {
            "com.android.vending" -> 1
            "com.android.tv.settings" -> 2
            else -> 0
        }
    }

    /** The settings app has no launcher icon on this TV, so add one. */
    private fun settingsTile(): AppEntry? {
        val component = ComponentName(
            "com.android.tv.settings", "com.android.tv.settings.MainSettings")
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getActivityInfo(component, PackageManager.ComponentInfoFlags.of(0))
            } else {
                pm.getActivityInfo(component, 0)
            }
            AppEntry(component, "Settings", info.loadIcon(pm), bannerOf(info))
        } catch (ignored: Exception) {
            null
        }
    }

    /** The activity banner wins, then the application banner. Never upscale junk. */
    private fun bannerOf(activity: ActivityInfo): Drawable? {
        return try {
            val banner = activity.loadBanner(pm) ?: activity.applicationInfo?.loadBanner(pm)
            if (banner != null && banner.intrinsicWidth >= 32 && banner.intrinsicHeight >= 16) {
                banner
            } else {
                null
            }
        } catch (ignored: Exception) {
            null
        }
    }

    private companion object {
        /** One package query per minute. A resume is much more frequent than an install. */
        private const val CACHE_MS = 60000L
    }
}
