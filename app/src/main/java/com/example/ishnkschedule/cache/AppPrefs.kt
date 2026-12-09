package com.example.ishnkschedule.cache

import android.content.Context

/**
 * Настройки приложения (SharedPreferences).
 * - segment группы (по умолчанию «550» = РМ-26),
 * - своя подгруппа (по умолчанию 1).
 */
object AppPrefs {

    private const val FILE = "ishnk_prefs"
    const val KEY_GROUP_SEGMENT = "group_segment"
    const val KEY_OWN_SUBGROUP = "own_subgroup"

    fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Сегмент группы в URL расписания. */
    fun groupSegment(context: Context): String =
        prefs(context).getString(KEY_GROUP_SEGMENT, "550") ?: "550"

    fun setGroupSegment(context: Context, value: String) {
        prefs(context).edit().putString(KEY_GROUP_SEGMENT, value.trim()).apply()
    }

    /** Номер «своей» подгруппы (1 или 2). */
    fun ownSubgroup(context: Context): Int =
        prefs(context).getInt(KEY_OWN_SUBGROUP, 1)

    fun setOwnSubgroup(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_OWN_SUBGROUP, value).apply()
    }
}