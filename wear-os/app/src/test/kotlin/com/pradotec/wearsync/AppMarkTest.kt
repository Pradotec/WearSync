package com.pradotec.wearsync

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class)
class AppMarkTest {
    private fun icon(background: Int, drawing: Int?) = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also { bitmap ->
        Canvas(bitmap).apply {
            drawColor(background)
            if (drawing != null) drawCircle(64f, 64f, 30f, Paint().apply { color = drawing })
        }
    }

    private fun check(background: Int, drawing: Int, expected: Int) {
        val mark = AppMark.from(icon(background, drawing))
        assertNotNull(mark)
        assertEquals(Color.WHITE, mark!!.drawing.getPixel(64, 64))
        assertEquals(0, Color.alpha(mark.drawing.getPixel(1, 1)))
        for (channel in listOf(Color::red, Color::green, Color::blue)) assertTrue("${Integer.toHexString(mark.color)}", kotlin.math.abs(channel(mark.color) - channel(expected)) < 6)
    }

    @Test
    fun `the drawing of an icon is white on the colour of the app`() {
        val blue = Color.rgb(20, 90, 220)
        check(blue, Color.WHITE, blue)
        check(Color.WHITE, blue, blue)
        check(Color.BLACK, blue, blue)
    }

    @Test
    fun `an icon where nothing stands out has none`() {
        assertNull(AppMark.from(icon(Color.RED, null)))
        assertNull(AppMark.from(icon(Color.WHITE, null)))
    }

    @Test
    fun `white is readable on the colour`() {
        assertTrue(Color.green(AppMark.readable(Color.YELLOW)) < 200)
        assertTrue(Color.red(AppMark.readable(Color.BLACK)) > 30)
    }
}
