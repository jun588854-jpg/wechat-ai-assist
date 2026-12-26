package com.aiassist.wechat.ai

import android.content.Context
import com.aiassist.wechat.BuildConfig
import org.json.JSONArray
import org.json.JSONObject

/** Feedback stores labels only, never screenshots, chat text or generated replies. */
object ReplyPreferences {
    val ratings = listOf("好用", "不自然", "理解错了")
    private fun prefs(context: Context) = context.getSharedPreferences("reply_preferences", Context.MODE_PRIVATE)
    private fun profileKey(context: Context, name: String) = "${name}_${ProfileStore.getCurrentId(context)}"
    fun getRequirement(context: Context): String =
        prefs(context).getString(profileKey(context, "requirement"), "").orEmpty()
    fun setRequirement(context: Context, text: String) {
        prefs(context).edit().putString(profileKey(context, "requirement"),
            text.trim().take(ReplyContract.MAX_REQUIREMENT)).apply()
    }
    fun isFeelingExpressionEnabled(context: Context): Boolean =
        prefs(context).getBoolean(profileKey(context, "feeling_expression"), false)
    fun setFeelingExpressionEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(profileKey(context, "feeling_expression"), enabled).apply()
    }
    private fun feedback(context: Context): JSONArray = runCatching {
        JSONArray(prefs(context).getString("ratings", "[]"))
    }.getOrDefault(JSONArray())
    fun rating(context: Context, id: String): String? {
        val data = feedback(context)
        return (0 until data.length()).map { data.getJSONObject(it) }
            .firstOrNull { it.optString("id") == id }?.optString("rating")
    }
    @Synchronized fun rate(context: Context, id: String, rating: String) {
        require(rating in ratings)
        val old = feedback(context)
        val data = JSONArray().put(JSONObject().put("id", id).put("rating", rating)
            .put("version", BuildConfig.VERSION_NAME).put("model", "ark"))
        (0 until old.length()).map { old.getJSONObject(it) }
            .filter { it.optString("id") != id }.take(199).forEach { data.put(it) }
        prefs(context).edit().putString("ratings", data.toString()).apply()
    }
    fun summary(context: Context): String {
        val data = feedback(context)
        val counts = ratings.associateWith { label ->
            (0 until data.length()).count { data.getJSONObject(it).optString("rating") == label }
        }
        return "聊天军师 ${BuildConfig.VERSION_NAME} 反馈统计（最近 ${data.length()} 次，本机）\n" +
            counts.entries.joinToString("\n") { "${it.key}：${it.value}" }
    }
    fun clearFeedback(context: Context) { prefs(context).edit().remove("ratings").apply() }
}
