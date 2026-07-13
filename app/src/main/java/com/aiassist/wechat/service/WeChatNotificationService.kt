package com.aiassist.wechat.service

import android.app.Notification
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.aiassist.wechat.ai.AIReplyEngine
import com.aiassist.wechat.ai.ReplyCache
import com.aiassist.wechat.overlay.FloatingWindowService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class WeChatNotificationService : NotificationListenerService() {

    private val TAG = "WeChatNotifService"
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    data class WeChatMessage(
        val sender: String,
        val content: String,
        val chatKey: String,          // 联系人/群组唯一标识
        val timestamp: Long = System.currentTimeMillis()
    )

    companion object {
        var isRunning = false

        // 全局消息缓冲（保留向后兼容）
        val messageBuffer = ArrayDeque<WeChatMessage>(100)

        // 按聊天对象分组的消息缓冲，key = chatKey
        val chatBuffers = ConcurrentHashMap<String, ArrayDeque<WeChatMessage>>()

        // 最近活跃的聊天 key
        var lastActiveChatKey: String? = null

        fun getRecentContext(maxMessages: Int = 10): String =
            messageBuffer.takeLast(maxMessages)
                .joinToString("\n") { "[${it.sender}]: ${it.content}" }

        fun getContextForChat(chatName: String, maxMessages: Int = 10): String {
            // 先精确匹配，再模糊匹配
            val key = findChatKey(chatName) ?: return getRecentContext(maxMessages)
            return chatBuffers[key]?.takeLast(maxMessages)
                ?.joinToString("\n") { "[${it.sender}]: ${it.content}" } ?: ""
        }

        fun getLastMessageForChat(chatName: String): String? {
            val key = findChatKey(chatName) ?: return messageBuffer.lastOrNull()?.content
            return chatBuffers[key]?.lastOrNull()?.content
        }

        private fun findChatKey(chatName: String): String? {
            if (chatBuffers.containsKey(chatName)) return chatName
            // 模糊匹配：chatName 包含在 key 里或反之
            return chatBuffers.keys.firstOrNull { key ->
                key.contains(chatName, ignoreCase = true) ||
                chatName.contains(key, ignoreCase = true)
            }
        }

        fun getAllChats(): List<Pair<String, Int>> =
            chatBuffers.entries
                .sortedByDescending { it.value.lastOrNull()?.timestamp ?: 0 }
                .map { Pair(it.key, it.value.size) }
    }

    private val logFile by lazy {
        File(filesDir, "wechat_debug.txt").also { it.createNewFile() }
    }

    private fun writeLog(msg: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        logFile.appendText("[$time] $msg\n")
        Log.d(TAG, msg)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isRunning = true
        startService(Intent(this, FloatingWindowService::class.java))
        writeLog("=== 通知监听服务已启动 ===")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != "com.tencent.mm") return

        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return

        val title = extras.getString(Notification.EXTRA_TITLE) ?: return
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return

        if (title.isBlank() || text.isBlank()) return

        val (chatKey, sender, content) = parseWeChatNotification(title, text)
        if (content.isBlank()) return

        val msg = WeChatMessage(sender = sender, content = content, chatKey = chatKey)

        // 存入全局缓冲
        if (messageBuffer.size >= 100) messageBuffer.removeFirst()
        messageBuffer.addLast(msg)

        // 存入按聊天分组的缓冲
        val buf = chatBuffers.getOrPut(chatKey) { ArrayDeque(30) }
        if (buf.size >= 30) buf.removeFirst()
        buf.addLast(msg)

        lastActiveChatKey = chatKey
        AIReplyEngine.currentChatName = chatKey
        writeLog("📩 [$chatKey] [$sender] $content (共${buf.size}条)")

        silentlyPreGenerate(chatKey, content)
    }

    private fun silentlyPreGenerate(chatKey: String, latestMessage: String) {
        scope.launch {
            val context = chatBuffers[chatKey]?.takeLast(8)
                ?.joinToString("\n") { "[${it.sender}]: ${it.content}" } ?: ""
            val (replies, _) = AIReplyEngine.generateRepliesWithError(context, latestMessage)
            if (replies.isNotEmpty()) {
                ReplyCache.store(chatKey, replies)
                writeLog("🔮 [$chatKey] 静默预生成完成")
            }
        }
    }

    // 返回 Triple(chatKey, sender, content)
    private fun parseWeChatNotification(title: String, text: String): Triple<String, String, String> {
        val colonIdx = text.indexOf(": ")
        return if (colonIdx in 1..20) {
            // 群聊：title=群名, text="成员: 消息"
            val groupSender = text.substring(0, colonIdx)
            val groupContent = text.substring(colonIdx + 2)
            Triple(title, "$title · $groupSender", groupContent)
        } else {
            // 私聊：title=联系人名, text=消息
            Triple(title, title, text)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {}

    override fun onListenerDisconnected() {
        isRunning = false
        writeLog("通知监听服务断开")
    }
}
