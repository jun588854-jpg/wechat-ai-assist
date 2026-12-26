package com.aiassist.wechat.ai

import android.content.Context
import android.content.SharedPreferences

object UserStyle {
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
}
