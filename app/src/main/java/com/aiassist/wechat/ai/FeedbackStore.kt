package com.aiassist.wechat.ai

import android.content.Context
import android.content.SharedPreferences

object FeedbackStore {
    private var prefs: SharedPreferences? = null

    private fun p(context: Context): SharedPreferences =
        prefs ?: context.applicationContext
            .getSharedPreferences("feedback_examples", Context.MODE_PRIVATE)
            .also { prefs = it }

    private fun key(stage: PursuitStage, mbti: MbtiType) = "${stage.name}_${mbti.name}"

    fun save(context: Context, reply: String, stage: PursuitStage, mbti: MbtiType) {
        val list = get(context, stage, mbti).toMutableList()
        if (reply !in list) {
            list.add(0, reply)
            if (list.size > 8) list.removeAt(list.size - 1)
        }
        p(context).edit().putString(key(stage, mbti), list.joinToString("|||")).apply()
    }

    fun get(context: Context, stage: PursuitStage, mbti: MbtiType): List<String> {
        val stored = p(context).getString(key(stage, mbti), "") ?: return emptyList()
        return if (stored.isBlank()) emptyList()
        else stored.split("|||").filter { it.isNotBlank() }
    }
}
