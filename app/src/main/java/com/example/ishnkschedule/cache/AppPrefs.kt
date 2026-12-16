package com.example.ishnkschedule.cache

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.example.ishnkschedule.model.StudyGroup
import java.util.Calendar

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

    // --- Карточки пар (настройки карточек) ---
    /** Показывать время начала/конца пары. */
    const val KEY_CARD_TIME = "card_time"
    /** Показывать номер пары в названии («Номер 1 ·»). */
    const val KEY_CARD_PAIR_NO = "card_pair_no"
    /** Показывать аудиторию. */
    const val KEY_CARD_ROOM = "card_room"
    /** Показывать ФИО преподавателя (в подгруппах/паре). */
    const val KEY_CARD_TEACHER = "card_teacher"
    /** Показывать перепаузы/перемены. */
    const val KEY_CARD_BREAKS = "card_breaks"

    // --- Заголовок даты ---
    const val KEY_DH_YEAR = "dh_year"
    const val KEY_DH_WEEKDAY = "dh_weekday"
    const val KEY_DH_DATE = "dh_date"
    const val KEY_DH_MONTH = "dh_month"
    const val KEY_DH_TODAY = "dh_today"

    // --- Формат имени преподавателя: 0=Иванов И.И., 1=полное ФИО, 2=И. Иван Иванович ---
    const val KEY_NAME_FORMAT = "name_format"

    // --- Отображение номера пары: 0=римский, 1=арабский, 2=оба — «1/I» ---
    const val KEY_PAIR_NUMBER_FORMAT = "pair_number_format"

    // --- Виджет ---
    /** Следующая пара: подгруппа + аудитория (строка деталей). */
    const val KEY_W_NEXT_INFO = "w_next_info"
    /** Следующая пара: ФИО преподавателя (отдельная строка). */
    const val KEY_W_NEXT_TEACHER = "w_next_teacher"
    /** Текущая пара: предмет + номер. */
    const val KEY_W_CURRENT_SUBJECT = "w_current_subject"

    /** Значение по умолчанию: напоминание за 5 минут до пары. */
    const val DEFAULT_REMINDER_LEAD_MIN = 5

    fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // --- Автопроверка обновлений при запуске ---
    /** Интервал между автопроверками: 24 часа. */
    private const val AUTO_CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
    /** Метка времени последней автопроверки (мс); 0 — ещё не проверяли. */
    const val KEY_UPDATE_LAST_AUTO_CHECK_MS = "update_last_auto_check_ms"

    /** true, если с последней автопроверки прошло больше 24 часов. */
    fun shouldAutoUpdateCheck(context: Context): Boolean {
        val last = prefs(context).getLong(KEY_UPDATE_LAST_AUTO_CHECK_MS, 0L)
        return System.currentTimeMillis() - last >= AUTO_CHECK_INTERVAL_MS
    }

    /**
     * Помечает время автопроверки ДО запроса, а не после успеха.
     * При сбое сети приложение всё равно проверит снова через 24 часа,
     * а не будет долбить GitHub при каждом запуске до первого успеха.
     */
    fun stampAutoUpdateCheck(context: Context) {
        prefs(context).edit()
            .putLong(KEY_UPDATE_LAST_AUTO_CHECK_MS, System.currentTimeMillis())
            .apply()
    }

    // --- Окно автоматической загрузки расписания ---

    /** Первый час окна (включительно). */
    private const val FETCH_WINDOW_START_HOUR = 10
    /** Час, после которого окно закрывается (исключая этот час). */
    private const val FETCH_WINDOW_END_HOUR_EXCLUSIVE = 20

    /**
     * true, если сейчас между 10:00 и 20:00. Вне этого окна автоматические
     * запросы расписания к сайту не выполняются (ручное обновление в настройках
     * не ограничивается).
     */
    fun isWithinFetchWindow(): Boolean {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return hour in FETCH_WINDOW_START_HOUR until FETCH_WINDOW_END_HOUR_EXCLUSIVE
    }

    // --- Окно предложения обновить приложение ---

    /**
     * true, если сейчас в окне подсказки об обновлении: после 17:00 и до 07:30.
     * Вне окна автопроверка обновления при запуске не выполняется вовсе.
     */
    fun isWithinUpdatePromptWindow(): Boolean {
        val cal = Calendar.getInstance()
        val minutesOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return minutesOfDay >= 17 * 60 || minutesOfDay < 7 * 60 + 30
    }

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

    // --- Карточки пар (все по умолчанию включены) ---

    /** Показывать время начала/конца пары в карточке. */
    fun cardTime(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CARD_TIME, true)

    fun setCardTime(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_CARD_TIME, value).apply()
    }

    /** Показывать номер пары в карточке. */
    fun cardPairNo(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CARD_PAIR_NO, true)

    fun setCardPairNo(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_CARD_PAIR_NO, value).apply()
    }

    /** Показывать аудиторию в карточке. */
    fun cardRoom(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CARD_ROOM, true)

    fun setCardRoom(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_CARD_ROOM, value).apply()
    }

    /** Показывать ФИО преподавателя в карточке. */
    fun cardTeacher(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CARD_TEACHER, true)

    fun setCardTeacher(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_CARD_TEACHER, value).apply()
    }

    /** Показывать перепаузы в карточке. */
    fun cardBreaks(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CARD_BREAKS, true)

    fun setCardBreaks(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_CARD_BREAKS, value).apply()
    }

    // --- Заголовок даты (все по умолчанию включены; без слова «Сегодня» и т.п.) ---

    fun dhYear(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DH_YEAR, true)

    fun setDhYear(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_DH_YEAR, value).apply()
    }

    fun dhWeekday(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DH_WEEKDAY, true)

    fun setDhWeekday(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_DH_WEEKDAY, value).apply()
    }

    fun dhDate(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DH_DATE, true)

    fun setDhDate(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_DH_DATE, value).apply()
    }

    fun dhMonth(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DH_MONTH, true)

    fun setDhMonth(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_DH_MONTH, value).apply()
    }

    fun dhToday(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DH_TODAY, true)

    fun setDhToday(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_DH_TODAY, value).apply()
    }

    // --- Форматы имени и номера пары ---

    /** Формат имени преподавателя: 0/1/2 (см. KEY_NAME_FORMAT). */
    fun nameFormat(context: Context): Int =
        prefs(context).getInt(KEY_NAME_FORMAT, 0)

    fun setNameFormat(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_NAME_FORMAT, value.coerceIn(0, 2)).apply()
    }

    /** Формат отображения номера пары: 0/1/2 (см. KEY_PAIR_NUMBER_FORMAT). */
    fun pairNumberFormat(context: Context): Int =
        prefs(context).getInt(KEY_PAIR_NUMBER_FORMAT, 0)

    fun setPairNumberFormat(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_PAIR_NUMBER_FORMAT, value.coerceIn(0, 2)).apply()
    }

    // --- Виджет ---

    /** Следующая пара — подгруппа и аудитория. */
    fun wNextInfo(context: Context): Boolean =
        prefs(context).getBoolean(KEY_W_NEXT_INFO, true)

    fun setWNextInfo(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_W_NEXT_INFO, value).apply()
    }

    /** Следующая пара — ФИО преподавателя отдельной строкой. */
    fun wNextTeacher(context: Context): Boolean =
        prefs(context).getBoolean(KEY_W_NEXT_TEACHER, true)

    fun setWNextTeacher(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_W_NEXT_TEACHER, value).apply()
    }

    /** Текущая пара — предмет и номер. */
    fun wCurrentSubject(context: Context): Boolean =
        prefs(context).getBoolean(KEY_W_CURRENT_SUBJECT, true)

    fun setWCurrentSubject(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_W_CURRENT_SUBJECT, value).apply()
    }
}
