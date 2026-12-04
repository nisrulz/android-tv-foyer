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

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Renders a QR code to a PNG so a decoder can check it.
 *
 * Compile with QrCode.kt, then run:
 *   kotlin -cp tools.jar app.github.nisrulz.foyer.tv.QrTest "http://192.168.0.10:8488"
 */
object QrTest {

    @JvmStatic
    fun main(args: Array<String>) {
        val text = args.getOrNull(0) ?: "http://192.168.0.10:8488"
        val code = QrCode.encode(text)
        val size = code.size
        val scale = 10
        val quiet = 4
        val total = (size + quiet * 2) * scale
        val image = BufferedImage(total, total, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until total) {
            for (x in 0 until total) {
                val moduleX = x / scale - quiet
                val moduleY = y / scale - quiet
                val dark = moduleX >= 0 && moduleY >= 0 && moduleX < size && moduleY < size &&
                        code.isDark(moduleY, moduleX)
                image.setRGB(x, y, if (dark) 0x000000 else 0xFFFFFF)
            }
        }
        val out = File(args.getOrNull(1) ?: "qr-test.png")
        ImageIO.write(image, "png", out)
        println("wrote ${out.absolutePath} size=$size version=${(size - 17) / 4}")
    }
}
