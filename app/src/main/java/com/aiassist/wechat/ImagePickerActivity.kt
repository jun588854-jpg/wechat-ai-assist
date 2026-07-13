package com.aiassist.wechat

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.util.Log
import com.aiassist.wechat.ai.AIReplyEngine
import com.aiassist.wechat.overlay.FloatingWindowService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

class ImagePickerActivity : Activity() {

    companion object {
        private const val PICK_IMAGE = 1001
        const val EXTRA_ADD_CONTEXT = "add_context"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 如果是从分享进来的图片，直接处理
        val sharedUri = intent?.data
            ?: (intent?.getParcelableExtra<android.os.Parcelable>(Intent.EXTRA_STREAM) as? Uri)
        if (sharedUri != null) {
            FloatingWindowService.showLoading()
            processImage(sharedUri)
            return
        }

        // 否则弹出系统图片选择器
        val pick = Intent(Intent.ACTION_PICK).apply { type = "image/*" }
        startActivityForResult(pick, PICK_IMAGE)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_IMAGE && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                FloatingWindowService.showLoading()
                processImage(uri)
            } else {
                finish()
            }
        } else {
            finish()
        }
    }

    private fun processImage(uri: Uri) {
        val addToContext = intent.getBooleanExtra(EXTRA_ADD_CONTEXT, false)
        CoroutineScope(Dispatchers.IO).launch {
            val base64 = uriToBase64(uri)
            if (base64 == null) {
                withContext(Dispatchers.Main) {
                    FloatingWindowService.showError("图片读取失败，请重试")
                    finish()
                }
                return@launch
            }

            val (result, error) = AIReplyEngine.generateRepliesFromImage(base64, addToContext)

            withContext(Dispatchers.Main) {
                if (result != null) {
                    FloatingWindowService.show(result)
                } else {
                    FloatingWindowService.showError(error ?: "AI 分析失败，请重试")
                }
                finish()
            }
        }
    }

    private fun uriToBase64(uri: Uri): String? {
        return try {
            val inputStream = contentResolver.openInputStream(uri) ?: return null
            val original = BitmapFactory.decodeStream(inputStream)
            inputStream.close()

            Log.d("ImagePicker", "原始尺寸: ${original.width}x${original.height}")

            // 只限高度（最多 2400px），宽度保持原始保证文字清晰
            val maxH = 2400
            val scaled = if (original.height > maxH) {
                val ratio = maxH.toFloat() / original.height
                Bitmap.createScaledBitmap(
                    original,
                    (original.width * ratio).toInt(),
                    maxH,
                    true
                )
            } else original

            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
            val bytes = out.toByteArray()
            Log.d("ImagePicker", "压缩后: ${scaled.width}x${scaled.height}, ${bytes.size / 1024}KB")
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.e("ImagePicker", "图片处理失败: ${e.message}")
            null
        }
    }
}
