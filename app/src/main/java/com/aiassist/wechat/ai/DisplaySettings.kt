package com.aiassist.wechat.ai

import android.content.Context

object DisplaySettings {
    private const val PREFS = "display_settings"

    const val EMOTION  = "show_emotion"
    const val TIMELINE = "show_timeline"
    const val WARNING  = "show_warning"
    const val ANALYSIS = "show_analysis"
    const val TIMING   = "show_timing"
    const val DRAFT    = "show_draft"
    const val CHAT_PROFILE = "show_chat_profile"
    const val FEEDBACK = "show_reply_feedback"

    private val defaults = mapOf(
        EMOTION to false,
        TIMELINE to false,
        DRAFT to false,
        CHAT_PROFILE to false,
        FEEDBACK to false
    )

    fun get(ctx: Context, key: String): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(key, defaults[key] ?: true)

    fun set(ctx: Context, key: String, value: Boolean) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(key, value).apply()
}
