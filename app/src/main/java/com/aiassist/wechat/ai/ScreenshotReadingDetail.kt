package com.aiassist.wechat.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream

/** Bottom detail remains in memory and belongs to the original screenshot. */
internal object ScreenshotReadingDetail {
    fun bottom(base64: String): String? {
        if (base64.length > 8 * 1024 * 1024) return null
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= bounds.outWidth) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            try {
                val top = bitmap.height / 2
                val crop = Bitmap.createBitmap(bitmap, 0, top, bitmap.width, bitmap.height - top)
                try {
                    ByteArrayOutputStream().use { output ->
                        if (!crop.compress(Bitmap.CompressFormat.JPEG, 90, output)) return null
                        Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                    }
                } finally { if (crop !== bitmap) crop.recycle() }
            } finally { bitmap.recycle() }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
