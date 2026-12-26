package com.aiassist.wechat

import android.content.Context

object AppearancePreferences {
    const val STYLE_CLASSIC = 0
    const val STYLE_AURORA = 1
    const val STYLE_ISOMETRIC = 2
    private fun prefs(context: Context) = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    fun textSize(context: Context): Float = prefs(context).getFloat("text_size", 13f).coerceIn(12f, 16f)
    fun setTextSize(context: Context, value: Float) {
        if (value.isFinite()) prefs(context).edit().putFloat("text_size", value.coerceIn(12f, 16f)).apply()
    }
    fun height(context: Context): Int = prefs(context).getInt("panel_height", 1).coerceIn(0, 2)
    fun setHeight(context: Context, value: Int) { prefs(context).edit().putInt("panel_height", value.coerceIn(0, 2)).apply() }
    fun heightFraction(context: Context): Double = listOf(0.56, 0.70, 0.82)[height(context)]
    fun style(context: Context): Int = prefs(context).getInt("interface_style", STYLE_CLASSIC)
        .coerceIn(STYLE_CLASSIC, STYLE_ISOMETRIC)
    fun setStyle(context: Context, value: Int) {
        prefs(context).edit().putInt("interface_style", value.coerceIn(STYLE_CLASSIC, STYLE_ISOMETRIC)).apply()
    }
    fun isAurora(context: Context): Boolean = style(context) == STYLE_AURORA
    fun isIsometric(context: Context): Boolean = style(context) == STYLE_ISOMETRIC
}
