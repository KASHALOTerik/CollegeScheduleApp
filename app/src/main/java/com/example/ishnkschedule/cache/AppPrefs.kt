package com.example.ishnkschedule.cache

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.example.ishnkschedule.model.StudyGroup

/**
 * Настройки приложения (SharedPreferences).
 * - segment группы (по умолчанию «550» = РМ-26),
 * - своя подгруппа (по умолчанию 1),
 * - за сколько минут напоминать (по умолчанию 5; поле в UI появится позже),
 * - показывать полное название предмета (по умолчанию нет; поле появится позже).
 */
object AppPrefs {

    private const val FILE = "ishnk_prefs"
    const val KEY_GROUP_SEGMENT = "group_segment"
    const val KEY_OWN_SUBGROUP = "own_subgroup"
    const val KEY_REMINDER_LEAD_MIN = "reminder_lead_min"
    const val KEY_USE_FULL_SUBJECT = "use_full_subject"
    const val KEY_EXACT_ALARM_ASKED = "exact_alarm_asked"
    const val KEY_ALARMS_DATE = "alarms_date"

    /** Тема оформления: MODE_NIGHT_YES / MODE_NIGHT_NO (AppCompatDelegate). */
    const val KEY_NIGHT_MODE = "night_mode"

    /** Значение по умолчанию: напоминание за 5 минут до пары. */
    const val DEFAULT_REMINDER_LEAD_MIN = 5

    fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Сегмент группы в URL расписания. */
    fun groupSegment(context: Context): String =
        prefs(context).getString(KEY_GROUP_SEGMENT, "550") ?: "550"

    fun setGroupSegment(context: Context, value: String) {
        prefs(context).edit().putString(KEY_GROUP_SEGMENT, value.trim()).apply()
    }

    /**
     * Заготовка выбора группы по названию: текущая группа как объект каталога.
     * Пока в настройках вводится сегмент URL, но остальной код может работать
     * с этим методом, когда появится список групп.
     */
    fun selectedGroup(context: Context): StudyGroup {
        val segment = groupSegment(context)
        return GroupCatalog.byId(segment) ?: StudyGroup(id = segment, title = segment)
    }

    fun setSelectedGroup(context: Context, group: StudyGroup) {
        setGroupSegment(context, group.id)
    }

    /** Номер «своей» подгруппы (1 или 2). */
    fun ownSubgroup(context: Context): Int =
        prefs(context).getInt(KEY_OWN_SUBGROUP, 1)

    fun setOwnSubgroup(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_OWN_SUBGROUP, value).apply()
    }

    /** За сколько минут до начала пары показывать напоминание (по умолчанию 5). */
    fun reminderLeadMinutes(context: Context): Int =
        prefs(context).getInt(KEY_REMINDER_LEAD_MIN, DEFAULT_REMINDER_LEAD_MIN)
            .coerceIn(1, 120)

    fun setReminderLeadMinutes(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_REMINDER_LEAD_MIN, value.coerceIn(1, 120)).apply()
    }

    /** Показывать полное название предмета из <small> (по умолчанию короткое). */
    fun useFullSubject(context: Context): Boolean =
        prefs(context).getBoolean(KEY_USE_FULL_SUBJECT, false)

    fun setUseFullSubject(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_USE_FULL_SUBJECT, value).apply()
    }

    /** Спрашивали ли уже разрешение на точные будильники. */
    fun exactAlarmAsked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXACT_ALARM_ASKED, false)

    fun setExactAlarmAsked(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_EXACT_ALARM_ASKED, value).apply()
    }

    /**
     * Текущая тема оформления. По умолчанию — тёмная (MODE_NIGHT_YES),
     * независимо от системной настройки ночного режима.
     */
    fun getNightMode(context: Context): Int =
        prefs(context).getInt(KEY_NIGHT_MODE, AppCompatDelegate.MODE_NIGHT_YES)

    /** Сохранить тему оформления ([AppCompatDelegate.MODE_NIGHT_YES] / MODE_NIGHT_NO). */
    fun setNightMode(context: Context, mode: Int) {
        prefs(context).edit().putInt(KEY_NIGHT_MODE, mode).apply()
    }
}
