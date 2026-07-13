package com.aiassist.wechat.ai

import android.content.Context
import android.content.SharedPreferences

object UserStyle {
    private const val MAX_AUTO = 15
    private const val SEP = "|||"

    private var prefs: SharedPreferences? = null

    private fun p(context: Context): SharedPreferences =
        prefs ?: context.applicationContext
            .getSharedPreferences("user_style", Context.MODE_PRIVATE)
            .also { prefs = it }

    // 手动样本（用户在 MainActivity 里输入）
    fun get(context: Context): String = p(context).getString("samples", "") ?: ""

    fun set(context: Context, samples: String) {
        p(context).edit().putString("samples", samples).apply()
    }

    // 自动学习样本（👍 收藏时追加）
    fun autoLearn(context: Context, reply: String) {
        val list = getAutoList(context).toMutableList()
        if (reply in list) return
        list.add(0, reply)
        if (list.size > MAX_AUTO) list.removeAt(list.size - 1)
        p(context).edit().putString("auto_samples", list.joinToString(SEP)).apply()
    }

    fun getAutoList(context: Context): List<String> {
        val raw = p(context).getString("auto_samples", "") ?: ""
        return if (raw.isBlank()) emptyList() else raw.split(SEP).filter { it.isNotBlank() }
    }

    fun clearAuto(context: Context) {
        p(context).edit().remove("auto_samples").apply()
    }

    // AI 使用：手动样本 + 自动学习样本合并
    fun getAll(context: Context): String {
        val manual = get(context)
        val auto = getAutoList(context)
        return buildString {
            if (manual.isNotBlank()) append(manual)
            if (auto.isNotEmpty()) {
                if (isNotEmpty()) append("\n")
                append(auto.joinToString("\n"))
            }
        }
    }
}
