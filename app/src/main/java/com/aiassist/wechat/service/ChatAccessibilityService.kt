package com.aiassist.wechat.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.aiassist.wechat.parser.WeChatParser
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChatAccessibilityService : AccessibilityService() {

    private val TAG = "WechatAIService"
    companion object {
        var isRunning = false
        var latestMessages: List<WeChatParser.ChatMessage> = emptyList()
            private set
        private var serviceInstance: ChatAccessibilityService? = null
        var pendingPaste: String? = null

        fun injectText(text: String) {
            pendingPaste = text
            serviceInstance?.doInjectText(text)
        }
    }

    private val logFile by lazy {
        File(filesDir, "wechat_debug.txt").also { it.createNewFile() }
    }

    private fun writeLog(msg: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        logFile.appendText("[$time] $msg\n")
        Log.d(TAG, msg)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isRunning = true

        // 动态追加 flag，保留 XML 中已有配置
        val info = serviceInfo
        info.flags = info.flags or
                AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        serviceInfo = info

        serviceInstance = this
        startService(android.content.Intent(this, com.aiassist.wechat.overlay.FloatingWindowService::class.java))
        writeLog("=== 无障碍服务已启动 ===")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg != "com.tencent.mm") return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val cls = event.className?.toString() ?: ""
                writeLog("页面切换: $cls")
                if (cls.contains("ChattingUI")) {
                    lastBp0ChildCount = -1
                    onEnterChat()
                }
                captureFromSource(event)
                captureFromRoot()
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                captureFromSource(event)
                checkEventTextForNewMessage(event)
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                handleInputTextChanged(event)
            }
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                // 输入框获得焦点时，若剪贴板有待注入内容则自动粘贴
                val src = event.source ?: return
                val cls = src.className?.toString() ?: ""
                if (cls.contains("EditText") && pendingPaste != null) {
                    val text = pendingPaste!!
                    pendingPaste = null
                    val args = android.os.Bundle().apply {
                        putCharSequence(
                            android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                            text
                        )
                    }
                    val ok = src.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    writeLog("自动注入 '$text' 结果: $ok id=${src.viewIdResourceName}")
                }
                src.recycle()
            }
            else -> {}
        }
    }

    // 监听输入框文字变化，检测发送消息
    private var lastInputText = ""
    private var currentChatKey = ""

    private fun handleInputTextChanged(event: AccessibilityEvent) {
        val src = event.source ?: return
        val cls = src.className?.toString() ?: ""
        src.recycle()
        if (!cls.contains("EditText")) return

        val texts = event.text
        val currentText = texts?.joinToString("") { it.toString() }?.trim() ?: ""

        if (lastInputText.isNotEmpty() && currentText.isEmpty()) {
            // 文字从有到无 = 消息已发出
            val sentMsg = lastInputText
            lastInputText = ""

            val chatKey = currentChatKey.ifEmpty {
                WeChatNotificationService.lastActiveChatKey ?: "未知"
            }

            // 记录到通知服务的上下文缓冲
            val msg = WeChatNotificationService.WeChatMessage(
                sender = "我",
                content = sentMsg,
                chatKey = chatKey
            )
            WeChatNotificationService.messageBuffer.addLast(msg)
            val buf = WeChatNotificationService.chatBuffers.getOrPut(chatKey) { ArrayDeque(30) }
            if (buf.size >= 30) buf.removeFirst()
            buf.addLast(msg)

            writeLog("📤 [$chatKey] 我: $sentMsg")
        } else if (currentText.isNotEmpty()) {
            lastInputText = currentText
        }
    }

    // 尝试从窗口列表中读取聊天对象名称
    fun detectCurrentChatName(): String? {
        val wins = windows ?: return null
        val candidates = mutableListOf<String>()

        for (win in wins) {
            val root = win.root ?: continue
            val cls = root.className?.toString() ?: ""

            val texts = mutableListOf<String>()
            collectAllTexts(root, texts)
            if (texts.isNotEmpty()) {
                writeLog("窗口[$cls] texts=$texts")
            }
            root.recycle()

            // 过滤有效候选：非纯数字、非时间、非系统文字、长度合理
            texts.forEach { t ->
                if (t.isNotBlank() && t.length in 1..30 &&
                    !t.all { c -> c.isDigit() || c == ':' } &&
                    !setOf("返回", "更多", "发现", "通讯录", "我", "微信", "AI", "AI 正在生成回复...", "点按相应功能即可开始使用：", "无障碍功能菜单").contains(t) &&
                    !t.startsWith("Android") && !t.startsWith("WLAN") &&
                    !t.matches(Regex("\\d{1,2}:\\d{2}"))
                ) {
                    candidates.add(t)
                }
            }
        }

        writeLog("聊天名候选: $candidates")
        // 取第一个非空候选（通常是聊天标题）
        return candidates.firstOrNull()
    }

    private fun collectAllTexts(node: android.view.accessibility.AccessibilityNodeInfo, result: MutableList<String>) {
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { result.add(it) }
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { result.add(it) }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectAllTexts(child, result)
            child.recycle()
        }
    }

    // 进入聊天页面时，用已有的通知上下文生成初始建议
    private var lastChatOpenTime = 0L

    private fun onEnterChat() {
        val now = System.currentTimeMillis()
        if (now - lastChatOpenTime < 5000) return
        lastChatOpenTime = now

        // 识别当前聊天对象
        val chatName = detectCurrentChatName()
            ?: WeChatNotificationService.lastActiveChatKey
            ?: WeChatNotificationService.messageBuffer.lastOrNull()?.chatKey
            ?: "未知联系人"
        currentChatKey = chatName
        lastInputText = ""  // 重置输入状态
        writeLog("进入聊天: $chatName")

        com.aiassist.wechat.ai.AIReplyEngine.currentChatName = chatName

        writeLog("[$chatName] 就绪，等待手动触发AI")
    }

    // 通过 bp0 childCount 变化检测新消息（微信前台时不发通知，用这个捕获）
    private var lastBp0ChildCount = -1
    private var lastAiTriggerTime = 0L

    private fun checkEventTextForNewMessage(event: AccessibilityEvent) {
        val src = event.source ?: return
        val srcId = src.viewIdResourceName ?: ""
        val childCount = src.childCount
        src.recycle()

        // 只处理消息列表的内容变化事件
        if (!srcId.contains("bp0")) return

        // childCount 增加 = 新消息到达
        if (lastBp0ChildCount == -1) {
            lastBp0ChildCount = childCount
            return
        }

        if (childCount <= lastBp0ChildCount) {
            lastBp0ChildCount = childCount
            return
        }

        lastBp0ChildCount = childCount

        // 防抖：3 秒内不重复触发
        val now = System.currentTimeMillis()
        if (now - lastAiTriggerTime < 3000) return
        lastAiTriggerTime = now

        writeLog("📨 检测到新消息 childCount: $childCount")
    }

    // 方案一：直接从事件源节点向下遍历（不向上找根，绕过微信屏蔽）
    private fun captureFromSource(event: AccessibilityEvent) {
        val source = event.source ?: return
        val id = source.viewIdResourceName ?: ""
        val cls = source.className ?: ""
        Log.d(TAG, "事件源节点: cls=$cls id=$id childCount=${source.childCount}")

        // 直接从 source 向下解析（source 可能就是消息列表或其子节点）
        // 只在第一次遇到 bp0 时做详细 dump，避免刷屏
        val isMsgList = id.contains("bp0") || cls.contains("RecyclerView")
        if (isMsgList && source.childCount > 0) {
            writeLog("--- 开始解析消息列表 childCount=${source.childCount} ---")
            WeChatParser.dumpToFile(source, ::writeLog)
        }
        val messages = WeChatParser.extractFromNode(source)
        if (messages.isNotEmpty()) {
            latestMessages = messages
            writeLog("✅ source捕获 ${messages.size} 条消息:")
            messages.takeLast(5).forEach { writeLog("  [${it.sender}] ${it.content}") }
        }
        source.recycle()
    }

    // 方案二：从 windows 列表遍历（API 21+）
    private fun captureFromRoot() {
        try {
            val wins = windows
            Log.d(TAG, "当前窗口数: ${wins?.size ?: 0}")
            wins?.forEach { win ->
                val root = win.root ?: return@forEach
                writeLog("窗口: pkg=${win.title} type=${win.type} rootCls=${root.className} childCount=${root.childCount}")
                if (root.childCount > 0) {
                    val messages = WeChatParser.extractMessages(root)
                    if (messages.isNotEmpty()) {
                        latestMessages = messages
                        writeLog("✅ windows捕获 ${messages.size} 条:")
                        messages.takeLast(5).forEach { writeLog("  [${it.sender}] ${it.content}") }
                    }
                }
                root.recycle()
            }
        } catch (e: Exception) {
            Log.e(TAG, "captureFromRoot 异常: ${e.message}")
        }
    }

    override fun onInterrupt() {
        isRunning = false
        Log.d(TAG, "无障碍服务中断")
    }

    private fun doInjectText(text: String) {
        try {
            // 先复制到剪贴板
            val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                    as android.content.ClipboardManager
            clipboard.setPrimaryClip(
                android.content.ClipData.newPlainText("reply", text)
            )
            writeLog("📋 已复制到剪贴板: $text")

            val wins = windows
            writeLog("注入时窗口数: ${wins?.size ?: 0}")
            if (wins == null) return

            for (win in wins) {
                val root = win.root ?: continue
                writeLog("  窗口: ${win.title} type=${win.type} pkg=${root.packageName}")
                val inputNode = findInputBox(root)
                if (inputNode != null) {
                    writeLog("  找到输入框: ${inputNode.viewIdResourceName} cls=${inputNode.className}")
                    // 先聚焦
                    inputNode.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_FOCUS)
                    // 粘贴
                    val pasted = inputNode.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_PASTE)
                    writeLog("  粘贴结果: $pasted")
                    inputNode.recycle()
                    root.recycle()
                    return
                }
                root.recycle()
            }
            writeLog("❌ 未找到输入框")
        } catch (e: Exception) {
            writeLog("注入异常: ${e.message}")
        }
    }

    private fun findInputBox(root: android.view.accessibility.AccessibilityNodeInfo): android.view.accessibility.AccessibilityNodeInfo? {
        val knownIds = listOf(
            "com.tencent.mm:id/al2",
            "com.tencent.mm:id/b1p",
            "com.tencent.mm:id/bkk",
            "com.tencent.mm:id/bn5",
            "com.tencent.mm:id/bof",
            "com.tencent.mm:id/aox"
        )
        for (id in knownIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            if (nodes.isNotEmpty()) {
                writeLog("  通过ID找到输入框: $id")
                return nodes[0]
            }
        }
        return findEditText(root)
    }

    private fun findEditText(node: android.view.accessibility.AccessibilityNodeInfo): android.view.accessibility.AccessibilityNodeInfo? {
        if (node.className?.contains("EditText") == true) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findEditText(child)
            if (found != null) return found
            child.recycle()
        }
        return null
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        serviceInstance = null
        Log.d(TAG, "无障碍服务销毁")
    }
}
