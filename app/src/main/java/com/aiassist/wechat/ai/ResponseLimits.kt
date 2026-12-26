package com.aiassist.wechat.ai

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

internal class ResponseTooLargeException : IOException()

internal object ResponseLimits {
    const val MAX_BYTES = 256 * 1024

    fun read(input: InputStream, limit: Int = MAX_BYTES): String {
        require(limit in 1..MAX_BYTES)
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size, limit - total + 1))
            if (count == -1) break
            total += count
            if (total > limit) throw ResponseTooLargeException()
            output.write(buffer, 0, count)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    fun completionError(reason: String, refused: Boolean): String? = when {
        refused || reason == "content_filter" -> "本次内容未能通过模型服务的安全检查，请调整截图或需求后重试。"
        reason == "length" -> "分析结果被截断，暂不显示不完整建议。请减少截图数量或裁剪聊天区域后重试。"
        reason.isNotBlank() && reason != "stop" -> "模型没有返回完整的文字建议，请重试或检查模型配置。"
        else -> null
    }
}
