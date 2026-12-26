package com.aiassist.wechat.ai

internal class ScreenshotSession(private val limit: Int = 5) {
    private var owner: String? = null
    private val images = mutableListOf<String>()
    private val recentBatches = mutableListOf<List<String>>()

    @Synchronized fun clear() { images.clear(); recentBatches.clear(); owner = null }

    @Synchronized fun add(image: String, append: Boolean, profile: String): List<String> {
        require(image.isNotBlank()) { "图片为空，请重新选择" }
        require(image.length <= 3_000_000) { "图片过大，请裁剪聊天区域后重试" }
        // Selecting the same single image again is a refresh, not a new conversation.
        if (owner != profile || (!append && images != listOf(image))) { clear(); owner = profile }
        if (image !in images) {
            require(images.size < limit) { "本轮最多分析 $limit 张截图，请开始新一轮分析" }
            images.add(image)
            recentBatches.clear()
        }
        return images.toList()
    }

    @Synchronized fun snapshot(profile: String): List<String> {
        if (owner != profile) clear()
        return images.toList()
    }

    @Synchronized fun previousReplies(profile: String): List<String> {
        if (owner != profile) clear()
        return recentBatches.flatten()
    }

    @Synchronized fun rememberReplies(profile: String, sourceImages: List<String>, replies: List<String>) {
        if (owner != profile || images != sourceImages || images.isEmpty() || replies.isEmpty()) return
        recentBatches.add(replies.take(4).map { it.take(240) })
        while (recentBatches.size > 3) recentBatches.removeAt(0)
    }
}

internal object AnalysisPolicy {
    fun shouldRetry(status: Int) = status == 429 || status in 500..599

    fun errorMessage(status: Int, code: String): String = when {
        code.contains("ClosedEndpoint", ignoreCase = true) -> "接入点已停止，请在火山方舟控制台恢复或更换接入点。"
        status == 401 || status == 403 -> "鉴权失败，请检查你的 API Key 和模型权限。"
        status == 429 -> "AI 服务繁忙或额度受限，请稍后重试。"
        status == 413 -> "图片过大，请裁剪聊天区域后重试。"
        status in 500..599 -> "AI 服务暂时不可用，请稍后重试。"
        status == 400 || status == 404 -> "请检查模型 ID、接入点状态和图片理解能力。"
        else -> "AI 请求失败，请稍后重试。"
    } + "（HTTP $status）"

    fun stripReplyPrefix(line: String): String = line.trim()
        .replace(Regex("^[1-3][.、)）]\\s*"), "")
        .replace(Regex("^(自然承接|轻松幽默|温和推进|自然|幽默|建议[1-3])[:：]\\s*"), "")
        .trim().trim('"', '“', '”')

    fun sampleSize(width: Int, height: Int, maxSide: Int = 2400): Int {
        require(width > 0 && height > 0)
        var sample = 1
        while (maxOf(width, height) / sample > maxSide * 2 ||
            width.toLong() * height / sample / sample > 6_000_000L) sample *= 2
        return sample
    }
}
