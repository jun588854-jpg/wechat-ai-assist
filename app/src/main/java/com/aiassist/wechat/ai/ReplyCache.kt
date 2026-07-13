package com.aiassist.wechat.ai

object ReplyCache {
    @Volatile var replies: List<String> = emptyList()
        private set
    @Volatile private var chatKey: String = ""
    @Volatile private var generatedAt: Long = 0L

    fun isValidFor(key: String) =
        replies.isNotEmpty() &&
        chatKey == key &&
        System.currentTimeMillis() - generatedAt < 120_000L

    fun store(key: String, list: List<String>) {
        chatKey = key
        replies = list
        generatedAt = System.currentTimeMillis()
    }

    fun clear() {
        replies = emptyList()
        chatKey = ""
        generatedAt = 0L
    }
}
