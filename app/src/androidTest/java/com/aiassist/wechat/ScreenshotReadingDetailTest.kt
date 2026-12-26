package com.aiassist.wechat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aiassist.wechat.ai.ScreenshotReadingDetail
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class ScreenshotReadingDetailTest {
    private fun encode(bitmap: Bitmap): String = ByteArrayOutputStream().use {
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP)
    }

    @Test fun cropPreservesBottomInsteadOfTop() {
        val bitmap = Bitmap.createBitmap(100, 240, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.RED)
            for (y in 120 until 240) for (x in 0 until 100) bitmap.setPixel(x, y, Color.BLUE)
            val bytes = Base64.decode(ScreenshotReadingDetail.bottom(encode(bitmap))!!, Base64.DEFAULT)
            val crop = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            try {
                assertEquals(100, crop.width)
                assertEquals(120, crop.height)
                assertTrue(Color.blue(crop.getPixel(50, 60)) > 240)
                assertTrue(Color.red(crop.getPixel(50, 60)) < 15)
            } finally { crop.recycle() }
        } finally { bitmap.recycle() }
    }

    @Test fun invalidOrLandscapeInputFallsBackToOriginal() {
        assertNull(ScreenshotReadingDetail.bottom("not an image"))
        val bitmap = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        try { assertNull(ScreenshotReadingDetail.bottom(encode(bitmap))) }
        finally { bitmap.recycle() }
    }
}
