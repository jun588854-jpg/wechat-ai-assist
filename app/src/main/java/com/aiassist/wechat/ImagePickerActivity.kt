package com.aiassist.wechat

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import com.aiassist.wechat.ai.AIReplyEngine
import com.aiassist.wechat.ai.AnalysisPolicy
import com.aiassist.wechat.overlay.FloatingWindowService
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

class ImagePickerActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var pendingUri: Uri? = null
    private var analysisStarted = false
    private var optionsDialog: AlertDialog? = null

    companion object {
        private const val PICK_IMAGE = 1001
        const val EXTRA_ADD_CONTEXT = "add_context"
        private var activeProcessing: Job? = null
        val isProcessing: Boolean get() = activeProcessing?.isActive == true
        fun cancelAnalysis() { activeProcessing?.cancel() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AIReplyEngine.appContext = applicationContext
        if (!ArkSettings.hasSaved(this)) {
            Toast.makeText(this, "请先在设置中配置火山方舟", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        if (FloatingWindowService.instance == null) {
            Toast.makeText(this, "请先在应用内开启悬浮助手", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        if (savedInstanceState != null) {
            if (savedInstanceState.getBoolean("analysis_started")) {
                Toast.makeText(this, "分析已取消，请重新选择截图", Toast.LENGTH_SHORT).show()
                finish()
            } else savedInstanceState.getString("pending_uri")?.let { confirmAnalysis(Uri.parse(it)) }
            return
        }
        val sharedUri = intent?.data
            ?: (intent?.getParcelableExtra<android.os.Parcelable>(Intent.EXTRA_STREAM) as? Uri)
        if (sharedUri != null) {
            if (sharedUri.scheme != "content") { finish(); return }
            confirmAnalysis(sharedUri)
        }
        else startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }, PICK_IMAGE)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == PICK_IMAGE && resultCode == RESULT_OK && uri?.scheme == "content") confirmAnalysis(uri)
        else finish()
    }

    private fun confirmAnalysis(uri: Uri) {
        pendingUri = uri
        val prefs = getSharedPreferences("privacy", MODE_PRIVATE)
        val external = callingPackage != packageName && (intent?.data != null ||
            intent?.action == Intent.ACTION_SEND || intent?.hasExtra(Intent.EXTRA_STREAM) == true)
        val needsConsent = external || !prefs.getBoolean("screenshot_upload_consent", false)
        if (!needsConsent) { processImage(uri); return }
        optionsDialog = AlertDialog.Builder(this)
            .setTitle("截图分析授权")
            .setMessage("本轮截图、补充需求、回复偏好及语气样本会直接提交到火山方舟，可能产生多次模型调用费用。请先遮挡敏感信息。")
            .setPositiveButton("同意并分析") { _, _ ->
                if (!external) prefs.edit().putBoolean("screenshot_upload_consent", true).apply()
                processImage(uri)
            }
            .setNegativeButton("取消") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun processImage(uri: Uri) {
        if (isProcessing || AIReplyEngine.isRequesting) {
            Toast.makeText(this, "正在处理中，请稍候", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val addToContext = intent.action != Intent.ACTION_SEND && intent.data == null &&
            intent.getBooleanExtra(EXTRA_ADD_CONTEXT, false)
        analysisStarted = true
        FloatingWindowService.showLoading()
        activeProcessing = scope.launch {
            try {
                val base64 = withContext(Dispatchers.IO) { uriToBase64(uri) }
                ensureActive()
                if (base64 == null) {
                    FloatingWindowService.showError("图片无法读取或过大，请裁剪后重新选择")
                    return@launch
                }
                val (result, error) = AIReplyEngine.generateRepliesFromImage(base64, addToContext)
                if (result != null) FloatingWindowService.show(result)
                else FloatingWindowService.showError(error ?: "分析失败，请重试")
            } finally {
                finish()
            }
        }
    }

    private fun uriToBase64(uri: Uri): String? {
        var original: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = AnalysisPolicy.sampleSize(bounds.outWidth, bounds.outHeight)
            }
            original = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            val bitmap = original ?: return null
            val ratio = minOf(1f, 2400f / maxOf(bitmap.width, bitmap.height))
            scaled = if (ratio < 1f) Bitmap.createScaledBitmap(bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1), true) else bitmap
            val output = ByteArrayOutputStream()
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, 75, output)) return null
            if (output.size() > 2_000_000) {
                output.reset()
                if (!scaled.compress(Bitmap.CompressFormat.JPEG, 55, output)) return null
            }
            if (output.size() > 2_000_000) return null
            Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        } finally {
            if (scaled !== original) scaled?.recycle()
            original?.recycle()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending_uri", pendingUri?.toString())
        outState.putBoolean("analysis_started", analysisStarted)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        optionsDialog?.dismiss()
        scope.cancel()
        if (isChangingConfigurations && analysisStarted) FloatingWindowService.hide()
        super.onDestroy()
    }
}
