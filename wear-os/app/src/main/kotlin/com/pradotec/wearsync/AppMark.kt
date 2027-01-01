package com.pradotec.wearsync

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/**
 * An app told apart by a white drawing on one colour. Some watches, OnePlus's among them, show only this small icon of a
 * notification, and Android paints it in a single colour: the real icon would become a white disc.
 */
class AppMark(val drawing: Bitmap, val color: Int) {
    companion object {
        private const val SIZE = 128
        private const val EDGE = 6
        /** How far from the middle a drawing goes, out of 1. OnePlus's watch shows only a circle in the middle, of about 0.55 by its owner's drawing. */
        private const val REACH = 0.45f
        /** Share of the icon that a drawing covers. */
        private val COVER = 0.05f..0.62f

        fun letter(name: String, color: Int): AppMark {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE; textSize = 52f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
            val drawing = createBitmap(SIZE, SIZE)
            Canvas(drawing).drawText(name.firstOrNull()?.uppercase() ?: "?", SIZE / 2f, SIZE / 2f - (paint.ascent() + paint.descent()) / 2, paint)
            return AppMark(drawing, readable(color))
        }

        /** Null when nothing stands out in the icon. */
        fun from(icon: Bitmap): AppMark? {
            val pixels = IntArray(SIZE * SIZE)
            icon.scale(SIZE, SIZE).getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
            val (alpha, color) = separate(pixels) ?: return null
            val seen = alpha.indices.filter { alpha[it] > 0.3f }
            val box = Rect(seen.minOf { it % SIZE }, seen.minOf { it / SIZE }, seen.maxOf { it % SIZE } + 1, seen.maxOf { it / SIZE } + 1)
            val whole = Bitmap.createBitmap(IntArray(alpha.size) { Color.argb((alpha[it] * 255).toInt(), 255, 255, 255) }, SIZE, SIZE, Bitmap.Config.ARGB_8888)
            val reach = seen.maxOf { hypot(it % SIZE + 0.5f - box.exactCenterX(), it / SIZE + 0.5f - box.exactCenterY()) }
            val scale = REACH * SIZE / 2 / reach
            val (width, height) = box.width() * scale to box.height() * scale
            val drawing = createBitmap(SIZE, SIZE)
            Canvas(drawing).drawBitmap(whole, box, RectF((SIZE - width) / 2, (SIZE - height) / 2, (SIZE + width) / 2, (SIZE + height) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            return AppMark(drawing, readable(color))
        }

        /** What is drawn, from 0 to 1 for each pixel, and the colour that stands for the app. */
        internal fun separate(pixels: IntArray): Pair<FloatArray, Int>? {
            val inside = BooleanArray(pixels.size) { isInside(it % SIZE, it / SIZE) }
            val background = background(pixels)
            val pale = low(background) > 217
            if (!pale) {
                // Most icons are white on a colour, often a gradient.
                val white = FloatArray(pixels.size) { if (inside[it]) step(low(pixels[it]), 158f, 230f) else 0f }
                if (covers(white, inside)) return white to common(pixels.filterIndexed { i, _ -> inside[i] && white[i] < 0.05f })
            }
            val other = FloatArray(pixels.size) { if (inside[it]) step(distance(pixels[it], background), 46f, 107f) else 0f }
            if (!covers(other, inside)) return null
            val dark = high(background) < 64
            return other to if (pale || dark) common(pixels.filterIndexed { i, _ -> other[i] > 0.9f }) else background
        }

        /** The App Store draws a bright edge around some icons, and their corners are round. */
        private fun isInside(x: Int, y: Int): Boolean {
            val radius = 28f
            val (low, high) = EDGE + radius to SIZE - 1 - EDGE - radius
            return hypot(x - x.toFloat().coerceIn(low, high), y - y.toFloat().coerceIn(low, high)) <= radius
        }

        private fun background(pixels: IntArray): Int {
            val ring = (20 until 108).flatMap { listOf(10 * SIZE + it, (SIZE - 11) * SIZE + it, it * SIZE + 10, it * SIZE + SIZE - 11) }.map { pixels[it] }
            fun middle(channel: (Int) -> Int) = ring.map(channel).sorted()[ring.size / 2]
            return Color.rgb(middle(Color::red), middle(Color::green), middle(Color::blue))
        }

        /** The mean of the most frequent hue, or of everything in an icon without colour. */
        private fun common(pixels: List<Int>): Int {
            if (pixels.isEmpty()) return Color.DKGRAY
            val hsv = FloatArray(3)
            val hues = pixels.filter { high(it) - low(it) > 50 }.groupBy { Color.colorToHSV(it, hsv); (hsv[0] / 30).toInt() }
            val kept = hues.values.maxByOrNull(List<Int>::size)?.takeIf { it.size * 10 > pixels.size } ?: pixels
            return Color.rgb(kept.map(Color::red).average().toInt(), kept.map(Color::green).average().toInt(), kept.map(Color::blue).average().toInt())
        }

        /** Dark enough for white to be seen on it, and lighter than the black of the watch. */
        internal fun readable(color: Int): Int {
            var (red, green, blue) = listOf(Color.red(color), Color.green(color), Color.blue(color)).map { it / 255f }
            fun light(value: Float) = value.pow(2.2f)
            while (1.05f / (0.2126f * light(red) + 0.7152f * light(green) + 0.0722f * light(blue) + 0.05f) < 2.2f) {
                red *= 0.95f
                green *= 0.95f
                blue *= 0.95f
            }
            if (maxOf(red, green, blue) < 0.2f) {
                red += 0.15f
                green += 0.15f
                blue += 0.15f
            }
            return Color.rgb((red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())
        }

        private fun covers(alpha: FloatArray, inside: BooleanArray) = alpha.sum() / inside.count { it } in COVER

        private fun step(value: Int, from: Float, to: Float): Float {
            val part = ((value - from) / (to - from)).coerceIn(0f, 1f)
            return part * part * (3 - 2 * part)
        }

        private fun low(color: Int) = minOf(Color.red(color), Color.green(color), Color.blue(color))
        private fun high(color: Int) = maxOf(Color.red(color), Color.green(color), Color.blue(color))
        private fun distance(a: Int, b: Int) = maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))
    }
}
