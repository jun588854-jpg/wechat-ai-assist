package com.aiassist.wechat.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Profile(
    val id: String,
    val name: String,
    val mbti: MbtiType? = null,
    val stage: PursuitStage = PursuitStage.UNSPECIFIED
)

object ProfileStore {
    private const val KEY_LIST = "profiles"
    private const val KEY_CURRENT = "current_profile_id"

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences("profile_store", Context.MODE_PRIVATE)

    fun getAll(context: Context): List<Profile> {
        val raw = prefs(context).getString(KEY_LIST, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                Profile(
                    id    = obj.getString("id"),
                    name  = obj.getString("name"),
                    mbti  = MbtiType.entries.firstOrNull { it.name == obj.optString("mbti") },
                    stage = PursuitStage.entries.firstOrNull { it.name == obj.optString("stage") } ?: PursuitStage.UNSPECIFIED
                )
            }
        } catch (e: Exception) { emptyList() }
    }

    fun save(context: Context, profile: Profile) {
        val list = getAll(context).toMutableList()
        val idx = list.indexOfFirst { it.id == profile.id }
        if (idx >= 0) list[idx] = profile else list.add(profile)
        persist(context, list)
    }

    fun delete(context: Context, id: String) {
        persist(context, getAll(context).filter { it.id != id })
        if (getCurrentId(context) == id) prefs(context).edit().remove(KEY_CURRENT).apply()
    }

    fun getCurrentId(context: Context): String? = prefs(context).getString(KEY_CURRENT, null)

    fun setCurrentId(context: Context, id: String) {
        prefs(context).edit().putString(KEY_CURRENT, id).apply()
    }

    fun clearCurrentId(context: Context) {
        prefs(context).edit().remove(KEY_CURRENT).apply()
    }

    fun getCurrent(context: Context): Profile? {
        val id = getCurrentId(context) ?: return null
        return getAll(context).find { it.id == id }
    }

    fun newId(): String = java.util.UUID.randomUUID().toString()

    private fun persist(context: Context, list: List<Profile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("mbti", p.mbti?.name ?: JSONObject.NULL)
                put("stage", p.stage.name)
            })
        }
        prefs(context).edit().putString(KEY_LIST, arr.toString()).apply()
    }
}
