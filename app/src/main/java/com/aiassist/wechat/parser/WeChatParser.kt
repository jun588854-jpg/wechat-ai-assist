package com.aiassist.wechat.parser

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

object WeChatParser {

    private const val TAG = "WeChatParser"

    data class ChatMessage(
        val sender: String,
        val content: String,
        val isSelf: Boolean
    )

    fun extractMessages(root: AccessibilityNodeInfo): List<ChatMessage> {
        val messages = mutableListOf<ChatMessage>()
        dumpNodeTree(root, 0)

        val listNode = findMessageListView(root)
        if (listNode != null) {
            Log.d(TAG, "找到消息列表容器: ${listNode.className} id=${listNode.viewIdResourceName}")
            traverseMessageList(listNode, messages)
        } else {
            Log.w(TAG, "未找到消息列表容器，执行全树遍历")
            fallbackCollectTexts(root, messages)
        }

        return messages
    }

    // 直接从事件源节点提取（事件源可能就是消息列表或某个消息项）
    fun extractFromNode(node: AccessibilityNodeInfo): List<ChatMessage> {
        val messages = mutableListOf<ChatMessage>()
        val id = node.viewIdResourceName ?: ""
        val cls = node.className?.toString() ?: ""

        return when {
            // 事件源就是消息列表容器
            WECHAT_LIST_IDS.any { id == it } || cls.contains("RecyclerView") || cls.contains("ListView") -> {
                Log.d(TAG, "事件源是消息列表，直接遍历子节点")
                dumpNodeTree(node, 0)
                traverseMessageList(node, messages)
                messages
            }
            // 事件源是某个消息 item，向上找列表容器
            else -> {
                val listNode = findMessageListView(node)
                if (listNode != null) {
                    Log.d(TAG, "从事件源找到消息列表: ${listNode.viewIdResourceName}")
                    dumpNodeTree(listNode, 0)
                    traverseMessageList(listNode, messages)
                } else {
                    // 直接遍历当前节点
                    dumpNodeTree(node, 0)
                    fallbackCollectTexts(node, messages)
                }
                messages
            }
        }
    }

    private val WECHAT_LIST_IDS = listOf(
        "com.tencent.mm:id/bp0",   // 8.0.72 ✅ 已确认
        "com.tencent.mm:id/b4z",
        "com.tencent.mm:id/b5a",
        "com.tencent.mm:id/az1",
        "com.tencent.mm:id/messages_list",
        "com.tencent.mm:id/chat_list"
    )

    private fun findMessageListView(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val knownIds = WECHAT_LIST_IDS
        for (id in knownIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            if (nodes.isNotEmpty()) return nodes[0]
        }
        return findByClassName(root, listOf("RecyclerView", "ListView"))
    }

    private fun findByClassName(node: AccessibilityNodeInfo, classNames: List<String>): AccessibilityNodeInfo? {
        val cls = node.className?.toString() ?: ""
        if (classNames.any { cls.contains(it) }) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findByClassName(child, classNames)
            if (found != null) return found
            child.recycle()
        }
        return null
    }

    private fun traverseMessageList(listNode: AccessibilityNodeInfo, result: MutableList<ChatMessage>) {
        for (i in 0 until listNode.childCount) {
            val child = listNode.getChild(i) ?: continue
            val msg = tryParseMessageNode(child)
            if (msg != null) result.add(msg)
            child.recycle()
        }
    }

    private fun tryParseMessageNode(node: AccessibilityNodeInfo): ChatMessage? {
        val texts = mutableListOf<String>()
        collectTexts(node, texts)
        if (texts.isEmpty()) return null

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.width() == 0 && bounds.height() == 0) return null

        val screenWidth = android.content.res.Resources.getSystem().displayMetrics.widthPixels
        val isSelf = bounds.centerX() > screenWidth / 2
        val content = texts.joinToString(" ")
        Log.d(TAG, "消息: isSelf=$isSelf content=$content")

        return ChatMessage(
            sender = if (isSelf) "我" else "对方",
            content = content,
            isSelf = isSelf
        )
    }

    private fun collectTexts(node: AccessibilityNodeInfo, result: MutableList<String>) {
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty()) result.add(text)
        val desc = node.contentDescription?.toString()?.trim()
        if (!desc.isNullOrEmpty() && desc != text) result.add(desc)
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectTexts(child, result)
            child.recycle()
        }
    }

    private fun fallbackCollectTexts(root: AccessibilityNodeInfo, result: MutableList<ChatMessage>) {
        val textNodes = mutableListOf<AccessibilityNodeInfo>()
        findAllTextViews(root, textNodes)

        val screenWidth = android.content.res.Resources.getSystem().displayMetrics.widthPixels
        val sorted = textNodes.sortedBy { node ->
            val b = Rect()
            node.getBoundsInScreen(b)
            b.top
        }
        for (node in sorted) {
            val text = node.text?.toString()?.trim() ?: continue
            if (text.isEmpty()) continue
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val isSelf = bounds.centerX() > screenWidth / 2
            result.add(ChatMessage(sender = if (isSelf) "我" else "对方", content = text, isSelf = isSelf))
        }
    }

    private fun findAllTextViews(node: AccessibilityNodeInfo, result: MutableList<AccessibilityNodeInfo>) {
        if (node.className?.contains("TextView") == true) {
            result.add(node)
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findAllTextViews(child, result)
        }
    }

    fun dumpToFile(node: AccessibilityNodeInfo?, writer: (String) -> Unit, depth: Int = 0) {
        if (node == null || depth > 6) return
        val indent = "  ".repeat(depth)
        val text = node.text?.toString() ?: ""
        val desc = node.contentDescription?.toString() ?: ""
        val id = node.viewIdResourceName ?: ""
        val cls = node.className ?: ""
        val bounds = Rect(); node.getBoundsInScreen(bounds)
        writer("$indent[$depth] cls=$cls id=$id text='$text' desc='$desc' bounds=$bounds")
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            dumpToFile(child, writer, depth + 1)
            child.recycle()
        }
    }

    fun dumpNodeTree(node: AccessibilityNodeInfo?, depth: Int) {
        if (node == null || depth > 10) return
        val indent = "  ".repeat(depth)
        val text = node.text?.toString() ?: ""
        val desc = node.contentDescription?.toString() ?: ""
        val id = node.viewIdResourceName ?: ""
        val cls = node.className ?: ""
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        Log.v(TAG, "${indent}[$depth] cls=$cls id=$id text=$text desc=$desc bounds=$bounds")
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            dumpNodeTree(child, depth + 1)
            child.recycle()
        }
    }
}
