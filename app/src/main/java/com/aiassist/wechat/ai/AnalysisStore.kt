package com.aiassist.wechat.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object AnalysisStore {
    private const val MAX_PER_PROFILE = 30

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences("analysis_store", Context.MODE_PRIVATE)

    private fun key(profileId: String) = "records_${profileId.ifBlank { "default" }}"

    fun save(context: Context, record: AnalysisRecord) {
        val list = getByProfile(context, record.profileId).toMutableList()
        list.add(0, record)
        if (list.size > MAX_PER_PROFILE) list.subList(MAX_PER_PROFILE, list.size).clear()
        persist(context, record.profileId, list)
    }

    fun getByProfile(context: Context, profileId: String): List<AnalysisRecord> {
        val raw = prefs(context).getString(key(profileId), "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) { emptyList() }
    }

    fun deleteAll(context: Context, profileId: String) {
        prefs(context).edit().remove(key(profileId)).apply()
    }

    private fun persist(context: Context, profileId: String, list: List<AnalysisRecord>) {
        val arr = JSONArray().also { a -> list.forEach { a.put(toJson(it)) } }
        prefs(context).edit().putString(key(profileId), arr.toString()).apply()
    }

    private fun toJson(r: AnalysisRecord) = JSONObject().apply {
        put("id", r.id)
        put("profileId", r.profileId)
        put("timestamp", r.timestamp)
        put("emotion", r.emotion)
        put("analysis", r.analysis)
        put("warning", r.warning)
        put("timing", r.timing)
        put("replies", JSONArray().also { a -> r.replies.forEach { a.put(it) } })
    }

    private fun fromJson(obj: JSONObject): AnalysisRecord {
        val arr = obj.optJSONArray("replies") ?: JSONArray()
        return AnalysisRecord(
            id             = obj.getString("id"),
            profileId      = obj.optString("profileId", ""),
            timestamp      = obj.getLong("timestamp"),
            emotion        = obj.optString("emotion", ""),
            analysis       = obj.optString("analysis", ""),
            warning        = obj.optString("warning", ""),
            timing         = obj.optString("timing", ""),
            replies        = (0 until arr.length()).map { arr.getString(it) }
        )
    }
}
