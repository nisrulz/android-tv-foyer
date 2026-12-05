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
import android.graphics.drawable.Drawable

/**
 * One launchable app.
 *
 * [banner] is the app's own `android:banner` (16:9). It is already on the
 * device, so the launcher ships no brand art. Null means [icon] is the fallback.
 */
internal class AppEntry(
    val component: ComponentName,
    val label: String,
    val icon: Drawable,
    val banner: Drawable?
) {
    val packageName: String get() = component.packageName
}
