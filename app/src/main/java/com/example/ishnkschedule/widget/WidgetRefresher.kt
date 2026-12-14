package com.example.ishnkschedule.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import com.example.ishnkschedule.R
import com.example.ishnkschedule.cache.AppPrefs
import com.example.ishnkschedule.cache.ScheduleCache
import com.example.ishnkschedule.model.Lesson
import com.example.ishnkschedule.model.displaySubject
import com.example.ishnkschedule.model.formatTeacherName
import com.example.ishnkschedule.model.isRelevantFor
import com.example.ishnkschedule.model.minutesToHHmm
import com.example.ishnkschedule.model.pairNumberLabel
import com.example.ishnkschedule.model.SubgroupLesson
import com.example.ishnkschedule.ui.MainActivity
import java.util.Calendar

/**
 * Единая логика отрисовки виджета (только из кэша, без сети).
 *
 * Днём: подпись «Ближайшая следующая пара», время следующей пары сегодня,
 * подгруппа/аудитория и преподаватель по переключателям из настроек, отсчёт или
 * обычные часы, текущая пара (предмет + номер), первая пара завтра.
 * Ночью (до 5:00 и после конца последней пары): первая пара ближайшего учебного
 * дня + пометка «обновление с 5:00», без подписи, отсчёта и строки текущей пары.
 */
object WidgetRefresher {

    private const val TAG = "WidgetRefresher"
    private const val DAY_START_MIN = 5 * 60

    /** Сколько дней вперёд искать учебный день при клике на виджет (включая стартовый). */
    private const val SCHOOL_DAY_SEARCH_DAYS = 14

    /** Перерисовать все установленные экземпляры виджета. */
    fun refreshAll(context: Context) {
        try {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(
                ComponentName(context, ScheduleWidgetProvider::class.java))
            for (id in ids) render(context, mgr, id)
        } catch (e: Exception) {
            Log.w(TAG, "refreshAll failed", e)
        }
    }

    /**
     * Минута окончания последней нужной пары сегодня или null, если пар нет/нет кэша.
     * По ней определяется, до какого момента виджет продолжает обновляться.
     */
    fun activeEndMinute(context: Context): Int? {
        val lessons = ScheduleCache.load(context, ScheduleCache.todayIso()).orEmpty()
        val relevant = lessons.filter { it.isRelevantFor(AppPrefs.ownSubgroup(context)) }
        return relevant.maxOfOrNull { it.endTimeMin }
    }

    /** Собрать RemoteViews по текущему времени и кэшу (без привязки к экземпляру). */
    fun buildViews(context: Context): RemoteViews {
        // Светлая/тёмная раскладка выбирается по сохранённому режиму темы приложения.
        // В каждой раскладке фон карточки зашит literalом — это единственный способ
        // переопределить фон, который лаунчер перерисовывает сам: публичного API
        // смены фона у RemoteViews нет (setViewBackground скрыт).
        val isDark = AppPrefs.getNightMode(context) == AppCompatDelegate.MODE_NIGHT_YES
        val views = RemoteViews(
            context.packageName,
            if (isDark) R.layout.widget_view_dark else R.layout.widget_view_light)

        val todayIso = ScheduleCache.todayIso()
        val tomorrowIso = ScheduleCache.plusOneDay(todayIso)
        val ownSubgroup = AppPrefs.ownSubgroup(context)
        val useFullSubject = AppPrefs.useFullSubject(context)

        val nowCal = Calendar.getInstance()
        val nowMin = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
        val nowSecOfDay = nowMin * 60 + nowCal.get(Calendar.SECOND)

        val lessonsToday = ScheduleCache.load(context, todayIso).orEmpty()
        val relevantToday = lessonsToday.filter { it.isRelevantFor(ownSubgroup) }
        val endToday = relevantToday.maxOfOrNull { it.endTimeMin }

        // Ночь: до 5:00 или после последней пары (если пары сегодня вообще были).
        val night = nowMin < DAY_START_MIN || (endToday != null && nowMin > endToday)

        if (night) {
            renderNight(context, views, todayIso, tomorrowIso, ownSubgroup, useFullSubject, nowMin)
        } else {
            renderDay(context, views, todayIso, tomorrowIso, relevantToday, ownSubgroup,
                useFullSubject, nowMin, nowSecOfDay)
        }
        applyThemeColors(context, views)
        return views
    }

    private fun render(context: Context, mgr: AppWidgetManager, widgetId: Int) {
        mgr.updateAppWidget(widgetId, buildViews(context))
    }

    /** Обычный режим: следующая пара сегодня + текущая + первая завтра. */
    private fun renderDay(
        context: Context,
        views: RemoteViews,
        todayIso: String,
        tomorrowIso: String,
        relevantToday: List<Lesson>,
        ownSubgroup: Int,
        useFullSubject: Boolean,
        nowMin: Int,
        nowSecOfDay: Int
    ) {
        // Подпись режима видна только днём.
        views.setTextViewText(R.id.widget_caption, context.getString(R.string.widget_caption_next))
        views.setViewVisibility(R.id.widget_caption, View.VISIBLE)

        val nextPair = relevantToday
            .filter { it.startTimeMin * 60 > nowSecOfDay }
            .minByOrNull { it.startTimeMin }
        val currentLesson = relevantToday.firstOrNull {
            it.startTimeMin * 60 <= nowSecOfDay && it.endTimeMin * 60 > nowSecOfDay
        }

        if (nextPair != null) {
            views.setTextViewText(R.id.widget_time, minutesToHHmm(nextPair.startTimeMin))
            views.setTextViewText(R.id.widget_subject, nextPair.displaySubject(useFullSubject))
            setNextInfoRows(context, views, nextPair, ownSubgroup)
            setCountdownRow(context, views, nextPair.startTimeMin * 60 - nowSecOfDay, nowMin)
        } else {
            // Пар на сегодня нет (или все — чужая подгруппа).
            views.setTextViewText(R.id.widget_time, "")
            views.setTextViewText(R.id.widget_subject,
                context.getString(R.string.widget_no_lessons_short))
            setNextInfoRows(context, views, null, ownSubgroup)
            setCountdownRow(context, views, 0, nowMin)
        }

        // Текущая пара: предмет + номер (переключатель w_current_subject).
        val showCurrent = AppPrefs.wCurrentSubject(context) && currentLesson != null
        if (showCurrent) {
            val lesson = currentLesson!!
            val numLabel = pairNumberLabel(lesson.pairNumber, AppPrefs.pairNumberFormat(context))
            views.setTextViewText(R.id.widget_current, context.getString(
                R.string.widget_current_pair,
                lesson.displaySubject(useFullSubject), numLabel))
        } else {
            views.setTextViewText(R.id.widget_current, "")
            views.setViewVisibility(R.id.widget_current, View.GONE)
        }

        // Завтра — первая пара. Строку показываем всегда: нет кэша → «неизвестно»,
        // пустой день → «занятий нет».
        val lessonsTomorrow = ScheduleCache.load(context, tomorrowIso)
        if (lessonsTomorrow == null) {
            views.setTextViewText(R.id.widget_tomorrow,
                context.getString(R.string.widget_tomorrow_unknown))
        } else {
            val firstTomorrow = lessonsTomorrow.filter { it.isRelevantFor(ownSubgroup) }
                .minByOrNull { it.pairNumber }
            if (firstTomorrow != null) {
                views.setTextViewText(R.id.widget_tomorrow,
                    context.getString(R.string.widget_tomorrow_first,
                        minutesToHHmm(firstTomorrow.startTimeMin),
                        firstTomorrow.displaySubject(useFullSubject)))
            } else {
                views.setTextViewText(R.id.widget_tomorrow,
                    context.getString(R.string.widget_tomorrow_none))
            }
        }
        views.setViewVisibility(R.id.widget_tomorrow, View.VISIBLE)

        setOpenIntent(context, views, todayIso)
    }

    /**
     * Ночь: показываем первую пару ближайшего учебного дня (до 5:00 — сегодняшнего,
     * после последней пары — завтрашнего) и честную пометку «обновление с 5:00».
     */
    private fun renderNight(
        context: Context,
        views: RemoteViews,
        todayIso: String,
        tomorrowIso: String,
        ownSubgroup: Int,
        useFullSubject: Boolean,
        nowMin: Int
    ) {
        // Подписи и текущей пары ночью нет.
        views.setTextViewText(R.id.widget_caption, "")
        views.setViewVisibility(R.id.widget_caption, View.GONE)

        val targetIso = if (nowMin < DAY_START_MIN) todayIso else tomorrowIso
        val lessons = ScheduleCache.load(context, targetIso)
        val first = lessons.orEmpty()
            .filter { it.isRelevantFor(ownSubgroup) }
            .minByOrNull { it.startTimeMin }

        when {
            first != null -> {
                views.setTextViewText(R.id.widget_time, minutesToHHmm(first.startTimeMin))
                views.setTextViewText(R.id.widget_subject, first.displaySubject(useFullSubject))
                setNextInfoRows(context, views, first, ownSubgroup)
            }
            lessons == null -> {
                views.setTextViewText(R.id.widget_time, "")
                views.setTextViewText(R.id.widget_subject,
                    context.getString(R.string.widget_tomorrow_unknown))
                setNextInfoRows(context, views, null, ownSubgroup)
            }
            else -> {
                views.setTextViewText(R.id.widget_time, "")
                views.setTextViewText(R.id.widget_subject,
                    context.getString(R.string.widget_no_lessons_short))
                setNextInfoRows(context, views, null, ownSubgroup)
            }
        }

        // Отсчёта ночью нет — только честная пометка, когда начнётся обновление.
        views.setTextViewText(R.id.widget_countdown, "")
        views.setViewVisibility(R.id.widget_countdown, View.GONE)
        views.setTextViewText(R.id.widget_state, context.getString(R.string.widget_state_night))
        views.setTextViewText(R.id.widget_current, "")
        views.setViewVisibility(R.id.widget_current, View.GONE)
        views.setViewVisibility(R.id.widget_tomorrow, View.GONE)

        setOpenIntent(context, views, targetIso)
    }

    private fun setOpenIntent(context: Context, views: RemoteViews, dateIso: String) {
        val open = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_DATE_ISO, resolveSchoolDay(context, dateIso))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        views.setOnClickPendingIntent(
            R.id.widget_root,
            PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    /**
     * Ближайший учебный день, начиная с [startIso]: первый день в кэше, где есть пара,
     * полезная пользователю (сегодняшние занятия кончились или выходной → открываем
     * ближайший учебный день вместо пустого). Если ничего не найдено — возвращаем
     * стартовый день.
     */
    private fun resolveSchoolDay(context: Context, startIso: String): String {
        val ownSubgroup = AppPrefs.ownSubgroup(context)
        var day = startIso
        repeat(SCHOOL_DAY_SEARCH_DAYS) {
            val lessons = ScheduleCache.load(context, day)
            if (lessons != null && lessons.any { it.isRelevantFor(ownSubgroup) }) return day
            day = ScheduleCache.plusOneDay(day)
        }
        return startIso
    }

    /**
     * Строки «подгруппа + аудитория» и «преподаватель» для [lesson] по переключателям
     * w_next_info / w_next_teacher. Имя преподавателя форматируется по выбранному
     * в настройках формату ([AppPrefs.KEY_NAME_FORMAT]).
     */
    private fun setNextInfoRows(
        context: Context,
        views: RemoteViews,
        lesson: Lesson?,
        ownSubgroup: Int
    ) {
        val sg = lesson?.let { pickSubgroup(it, ownSubgroup) }

        // Подгруппа + аудитория.
        if (AppPrefs.wNextInfo(context) && sg != null) {
            val parts = mutableListOf<String>()
            if (!sg.common) parts.add(context.getString(R.string.subgroup_label, sg.number))
            if (sg.room.isNotBlank()) parts.add(context.getString(R.string.room_label, sg.room))
            if (parts.isNotEmpty()) {
                views.setTextViewText(R.id.widget_room_sub, parts.joinToString(" · "))
                views.setViewVisibility(R.id.widget_room_sub, View.VISIBLE)
            } else {
                views.setTextViewText(R.id.widget_room_sub, "")
                views.setViewVisibility(R.id.widget_room_sub, View.GONE)
            }
        } else {
            views.setTextViewText(R.id.widget_room_sub, "")
            views.setViewVisibility(R.id.widget_room_sub, View.GONE)
        }

        // Преподаватель.
        if (AppPrefs.wNextTeacher(context) && sg?.teacher.isNullOrBlank().not()) {
            val name = formatTeacherName(sg!!.teacher, AppPrefs.nameFormat(context))
            views.setTextViewText(R.id.widget_teacher, name)
            views.setViewVisibility(R.id.widget_teacher,
                if (name.isBlank()) View.GONE else View.VISIBLE)
        } else {
            views.setTextViewText(R.id.widget_teacher, "")
            views.setViewVisibility(R.id.widget_teacher, View.GONE)
        }
    }

    /** Подгруппа пользователя; для общей пары — сам факт «все вместе» без номера. */
    private fun pickSubgroup(lesson: Lesson, ownSubgroup: Int): SubgroupLesson? =
        lesson.subgroups.firstOrNull { !it.common && it.number == ownSubgroup }
            ?: lesson.subgroups.firstOrNull { it.common }
            ?: lesson.subgroups.firstOrNull()

    /**
     * Строка отсчёта или обычные часы. w_countdown вкл (по умолчанию) — «через N ч/мин»
     * + состояние «до HH:MM»; выкл — те же места показывают текущее время.
     */
    private fun setCountdownRow(context: Context, views: RemoteViews, secondsLeft: Int, nowMin: Int) {
        val wCountdown = AppPrefs.wCountdown(context)
        if (wCountdown && secondsLeft > 0) {
            val h = secondsLeft / 3600
            val m = (secondsLeft % 3600) / 60
            views.setTextViewText(R.id.widget_countdown,
                if (h > 0) context.getString(R.string.w_countdown_hm, h, m)
                else context.getString(R.string.w_countdown_m, m))
            views.setViewVisibility(R.id.widget_state, View.VISIBLE)
        } else {
            // Выключен отсчёт — показываем текущее время (обновляется вместе с виджетом).
            views.setTextViewText(R.id.widget_countdown, "%02d:%02d".format(nowMin / 60, nowMin % 60))
            views.setViewVisibility(R.id.widget_state, View.GONE)
        }
    }

    /**
     * Явно задаём цвета текста из палитры приложения. Лаунчер отрисовывает
     * RemoteViews по СВОЕЙ теме/конфигурации и не знает про ночной режим приложения,
     * поэтому ссылки на ресурсы в XML ненадёжны: при несовпадении тем получаем белый
     * текст на светлом фоне. Программные значения доезжают до лаунчера числами и не
     * пересчитываются по его конфигурации. themeContext ниже резолвит цвета уже под
     * сохранённую тему приложения — детерминированно для любого лаунчера.
     *
     * Фон карточки задаётся не здесь: публичного API смены фона у RemoteViews нет,
     * он зашит literalом в каждой из двух раскладок (buildViews выбирает нужную).
     */
    private fun applyThemeColors(context: Context, views: RemoteViews) {
        val resCtx = themeContext(context)
        fun color(id: Int) = ContextCompat.getColor(resCtx, id)
        views.setTextColor(R.id.widget_time, color(R.color.text_primary))
        views.setTextColor(R.id.widget_subject, color(R.color.text_primary))
        views.setTextColor(R.id.widget_caption, color(R.color.text_dim))
        views.setTextColor(R.id.widget_room_sub, color(R.color.text_dim))
        views.setTextColor(R.id.widget_teacher, color(R.color.text_dim))
        views.setTextColor(R.id.widget_current, color(R.color.text_dim))
        views.setTextColor(R.id.widget_state, color(R.color.text_dim))
        views.setTextColor(R.id.widget_tomorrow, color(R.color.text_dim))
        views.setTextColor(R.id.widget_countdown, color(R.color.accent))
    }

    /**
     * Контекст с конфигурацией ресурсов под тему приложения (учёт values-night),
     * независимый от того, какая тема стоит у лаунчера/системы.
     */
    private fun themeContext(context: Context): Context {
        val override = Configuration(context.resources.configuration)
        override.uiMode = if (AppPrefs.getNightMode(context) == AppCompatDelegate.MODE_NIGHT_YES)
            Configuration.UI_MODE_NIGHT_YES
        else
            Configuration.UI_MODE_NIGHT_NO
        return context.createConfigurationContext(override)
    }
}