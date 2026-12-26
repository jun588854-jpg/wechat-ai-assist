package com.aiassist.wechat.ai

import android.content.Context
import org.json.JSONArray

object FeedbackStore {
    private fun prefs(context: Context) = context.getSharedPreferences("favorites", Context.MODE_PRIVATE)
    fun all(context: Context): List<String> = runCatching {
        val array = JSONArray(prefs(context).getString("items", "[]"))
        List(array.length()) { array.getString(it) }
    }.getOrDefault(emptyList())

    fun save(context: Context, reply: String) {
        val items = (listOf(reply) + all(context)).distinct().take(100)
        prefs(context).edit().putString("items", JSONArray(items).toString()).apply()
    }

    fun clear(context: Context) = prefs(context).edit().clear().apply()
}
