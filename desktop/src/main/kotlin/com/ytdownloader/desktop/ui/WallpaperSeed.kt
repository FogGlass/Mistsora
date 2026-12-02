package com.ytdownloader.desktop.ui

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Monet-style accent seed taken from the current desktop wallpaper.
 *
 * Windows keeps a JPEG copy for the active theme at
 * `%APPDATA%\Microsoft\Windows\Themes\TranscodedWallpaper`, so no screenshot or WinRT call
 * is needed.
 *
 * The previous version scored every sample by `saturation * 0.75 + brightness * 0.25` and
 * kept the single best pixel. One high-chroma detail — a logo, a lit window, a traffic
 * light — was enough to decide the whole palette, and a wallpaper change could flip the
 * accent to an unrelated hue. This version quantises the samples into eight 45° hue
 * buckets, keeps a saturation-weighted mean colour per bucket, and picks the bucket that
 * covers the most colourful area, which is the dominant hue rather than the loudest pixel.
 *
 * Only clearly chromatic pixels vote: greys, whites and blacks carry no hue and would
 * otherwise drag the average toward mud. A monochrome wallpaper therefore yields the mean
 * neutral tone instead of an invented hue, and a missing/unreadable file yields null so the
 * caller can fall back to the default violet.
 *
 * No Compose types are used here on purpose: the routine is plain AWT so it can be
 * exercised from a bare JVM without loading the UI toolchain.
 */
object WallpaperSeed {

    /** Number of hue buckets; each one spans 360/8 = 45 degrees. */
    const val HUE_BUCKETS = 8

    /** Samples per axis. 48x48 keeps a 4K decode cheap while still covering the frame. */
    private const val SAMPLE_GRID = 48

    /** Below this saturation a pixel is considered grey and does not vote for a hue. */
    private const val MIN_CHROMA = 0.18f

    /** Near-black pixels have an unstable hue, so they are excluded as well. */
    private const val MIN_VALUE = 0.12f

    /**
     * Accent colours are clamped into a legible band: the UI paints this colour on dark
     * surfaces, so a very dark seed would make the accent unreadable, and a pastel seed
     * (saturation near zero) reads as "no accent at all".
     */
    private const val MIN_ACCENT_SATURATION = 0.45f
    private const val MIN_ACCENT_BRIGHTNESS = 0.45f
    private const val MAX_ACCENT_BRIGHTNESS = 0.80f

    /** Seed for the current desktop wallpaper, as packed `0xRRGGBB`, or null. */
    fun load(): Int? {
        val appData = System.getenv("APPDATA") ?: return null
        val source = File(appData, "Microsoft/Windows/Themes/TranscodedWallpaper")
        if (!source.isFile) return null
        return runCatching { ImageIO.read(source)?.let(::seedFromImage) }.getOrNull()
    }

    /** Dominant-hue seed of [image] as packed `0xRRGGBB`, or null if it has no pixels. */
    fun seedFromImage(image: BufferedImage): Int? {
        val stepX = (image.width / SAMPLE_GRID).coerceAtLeast(1)
        val stepY = (image.height / SAMPLE_GRID).coerceAtLeast(1)

        val counts = IntArray(HUE_BUCKETS)
        // Per bucket: summed saturation (the weight) and saturation-weighted RGB sums.
        val weight = DoubleArray(HUE_BUCKETS)
        val reds = DoubleArray(HUE_BUCKETS)
        val greens = DoubleArray(HUE_BUCKETS)
        val blues = DoubleArray(HUE_BUCKETS)

        var neutralCount = 0
        var neutralRed = 0L
        var neutralGreen = 0L
        var neutralBlue = 0L

        val hsb = FloatArray(3)
        for (row in 0 until SAMPLE_GRID) {
            val y = (row * stepY).coerceIn(0, image.height - 1)
            for (column in 0 until SAMPLE_GRID) {
                val x = (column * stepX).coerceIn(0, image.width - 1)
                val rgb = image.getRGB(x, y)
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                java.awt.Color.RGBtoHSB(r, g, b, hsb)
                val saturation = hsb[1]
                if (saturation < MIN_CHROMA || hsb[2] < MIN_VALUE) {
                    neutralCount++
                    neutralRed += r
                    neutralGreen += g
                    neutralBlue += b
                    continue
                }
                val bucket = (hsb[0] * HUE_BUCKETS).toInt().coerceIn(0, HUE_BUCKETS - 1)
                val share = saturation.toDouble()
                counts[bucket]++
                weight[bucket] += share
                reds[bucket] += r * share
                greens[bucket] += g * share
                blues[bucket] += b * share
            }
        }

        // Area decides, with saturation breaking ties between buckets of similar size.
        var best = -1
        var bestScore = 0.0
        for (bucket in 0 until HUE_BUCKETS) {
            if (counts[bucket] == 0) continue
            val score = counts[bucket] * (weight[bucket] / counts[bucket])
            if (score > bestScore) {
                bestScore = score
                best = bucket
            }
        }

        if (best >= 0) {
            val w = weight[best]
            return refined(
                (reds[best] / w).toInt().coerceIn(0, 255),
                (greens[best] / w).toInt().coerceIn(0, 255),
                (blues[best] / w).toInt().coerceIn(0, 255),
            )
        }

        if (neutralCount == 0) return null
        // A monochrome wallpaper gets a monochrome accent. Boosting its saturation here
        // would invent a hue: an exactly grey colour has hue 0, so the boost would render
        // every black-and-white wallpaper red.
        return neutral(
            (neutralRed / neutralCount).toInt().coerceIn(0, 255),
            (neutralGreen / neutralCount).toInt().coerceIn(0, 255),
            (neutralBlue / neutralCount).toInt().coerceIn(0, 255),
        )
    }

    /** Pulls a chromatic [r]/[g]/[b] into the legible accent band while keeping its hue. */
    private fun refined(r: Int, g: Int, b: Int): Int {
        val hsb = FloatArray(3)
        java.awt.Color.RGBtoHSB(r, g, b, hsb)
        val saturation = hsb[1].coerceAtLeast(MIN_ACCENT_SATURATION)
        val brightness = hsb[2].coerceIn(MIN_ACCENT_BRIGHTNESS, MAX_ACCENT_BRIGHTNESS)
        return java.awt.Color.HSBtoRGB(hsb[0], saturation, brightness) and 0xFFFFFF
    }

    /** Same band for a grey seed, but saturation is left alone so it stays neutral. */
    private fun neutral(r: Int, g: Int, b: Int): Int {
        val hsb = FloatArray(3)
        java.awt.Color.RGBtoHSB(r, g, b, hsb)
        val brightness = hsb[2].coerceIn(MIN_ACCENT_BRIGHTNESS, MAX_ACCENT_BRIGHTNESS)
        return java.awt.Color.HSBtoRGB(hsb[0], hsb[1], brightness) and 0xFFFFFF
    }
}
