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
import com.example.ishnkschedule.model.isRelevantFor
import com.example.ishnkschedule.model.minutesToHHmm
import com.example.ishnkschedule.ui.MainActivity
import java.util.Calendar

/**
 * Единая логика отрисовки виджета (только из кэша, без сети).
 *
 * Днём: следующая ещё не начавшаяся пара сегодня + отсчёт + первая пара завтра.
 * Ночью (до 5:00 и после конца последней пары): первая пара ближайшего учебного
 * дня + пометка «обновление с 5:00», без ложного отсчёта.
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
        val relevant = lessons.filter { it.isRelevant(AppPrefs.ownSubgroup(context)) }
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
        val relevantToday = lessonsToday.filter { it.isRelevant(ownSubgroup) }
        val endToday = relevantToday.maxOfOrNull { it.endTimeMin }

        // Ночь: до 5:00 или после последней пары (если пары сегодня вообще были).
        val night = nowMin < DAY_START_MIN || (endToday != null && nowMin > endToday)

        if (night) {
            renderNight(context, views, todayIso, tomorrowIso, ownSubgroup, useFullSubject, nowMin)
        } else {
            renderDay(context, views, todayIso, tomorrowIso, relevantToday, ownSubgroup,
                useFullSubject, nowSecOfDay)
        }
        applyThemeColors(context, views)
        return views
    }

    private fun render(context: Context, mgr: AppWidgetManager, widgetId: Int) {
        mgr.updateAppWidget(widgetId, buildViews(context))
    }

    /** Обычный режим: следующая пара сегодня + первая завтра. */
    private fun renderDay(
        context: Context,
        views: RemoteViews,
        todayIso: String,
        tomorrowIso: String,
        relevantToday: List<Lesson>,
        ownSubgroup: Int,
        useFullSubject: Boolean,
        nowSecOfDay: Int
    ) {
        val nextPair = relevantToday
            .filter { it.startTimeMin * 60 > nowSecOfDay }
            .minByOrNull { it.startTimeMin }

        if (nextPair != null) {
            views.setTextViewText(R.id.widget_time, minutesToHHmm(nextPair.startTimeMin))
            views.setTextViewText(R.id.widget_subject,
                prefix(context, nextPair, ownSubgroup, useFullSubject))
            val d = details(context, nextPair, ownSubgroup)
            views.setTextViewText(R.id.widget_details, d)
            views.setViewVisibility(R.id.widget_details,
                if (d.isBlank()) View.GONE else View.VISIBLE)
            setCountdown(views, nextPair.startTimeMin * 60 - nowSecOfDay)
            views.setTextViewText(R.id.widget_state, context.getString(R.string.widget_state_before))
            views.setViewVisibility(R.id.widget_countdown, View.VISIBLE)
        } else {
            // Пар на сегодня нет (или все — чужая подгруппа).
            views.setTextViewText(R.id.widget_time, "")
            views.setTextViewText(R.id.widget_subject,
                context.getString(R.string.widget_no_lessons_short))
            views.setTextViewText(R.id.widget_details, "")
            views.setViewVisibility(R.id.widget_details, View.GONE)
            setCountdown(views, 0)
            views.setTextViewText(R.id.widget_state, "")
            views.setViewVisibility(R.id.widget_countdown, View.GONE)
        }

        // Завтра — первая пара. Строку показываем всегда: нет кэша → «неизвестно»,
        // пустой день → «занятий нет».
        val lessonsTomorrow = ScheduleCache.load(context, tomorrowIso)
        if (lessonsTomorrow == null) {
            views.setTextViewText(R.id.widget_tomorrow,
                context.getString(R.string.widget_tomorrow_unknown))
        } else {
            val firstTomorrow = lessonsTomorrow.filter { it.isRelevant(ownSubgroup) }
                .minByOrNull { it.pairNumber }
            if (firstTomorrow != null) {
                views.setTextViewText(R.id.widget_tomorrow,
                    context.getString(R.string.widget_tomorrow_first,
                        minutesToHHmm(firstTomorrow.startTimeMin),
                        prefix(context, firstTomorrow, ownSubgroup, useFullSubject)))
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
        val targetIso = if (nowMin < DAY_START_MIN) todayIso else tomorrowIso
        val lessons = ScheduleCache.load(context, targetIso)
        val first = lessons.orEmpty()
            .filter { it.isRelevant(ownSubgroup) }
            .minByOrNull { it.startTimeMin }

        when {
            first != null -> {
                views.setTextViewText(R.id.widget_time, minutesToHHmm(first.startTimeMin))
                views.setTextViewText(R.id.widget_subject,
                    prefix(context, first, ownSubgroup, useFullSubject))
                val d = details(context, first, ownSubgroup)
                views.setTextViewText(R.id.widget_details, d)
                views.setViewVisibility(R.id.widget_details,
                    if (d.isBlank()) View.GONE else View.VISIBLE)
            }
            lessons == null -> {
                views.setTextViewText(R.id.widget_time, "")
                views.setTextViewText(R.id.widget_subject,
                    context.getString(R.string.widget_tomorrow_unknown))
                views.setTextViewText(R.id.widget_details, "")
                views.setViewVisibility(R.id.widget_details, View.GONE)
            }
            else -> {
                views.setTextViewText(R.id.widget_time, "")
                views.setTextViewText(R.id.widget_subject,
                    context.getString(R.string.widget_no_lessons_short))
                views.setTextViewText(R.id.widget_details, "")
                views.setViewVisibility(R.id.widget_details, View.GONE)
            }
        }

        // Отсчёта ночью нет — только честная пометка, когда начнётся обновление.
        setCountdown(views, 0)
        views.setViewVisibility(R.id.widget_countdown, View.GONE)
        views.setTextViewText(R.id.widget_state, context.getString(R.string.widget_state_night))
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
            if (lessons != null && lessons.any { it.isRelevant(ownSubgroup) }) return day
            day = ScheduleCache.plusOneDay(day)
        }
        return startIso
    }

    /** «Предмет — подгр. N» (или просто предмет для общей пары). */
    private fun prefix(
        context: Context,
        lesson: Lesson,
        ownSubgroup: Int,
        useFullSubject: Boolean
    ): String {
        val sub = lesson.subgroups.firstOrNull { !it.common && it.number == ownSubgroup }
        val base = lesson.displaySubject(useFullSubject)
        return if (sub != null) context.getString(R.string.widget_subject_subgroup, base, sub.number)
        else base
    }

    /** «ауд. X · ФИО» для нужной подгруппы (или общей пары). */
    private fun details(context: Context, lesson: Lesson, ownSubgroup: Int): String {
        val sg = lesson.subgroups.firstOrNull { !it.common && it.number == ownSubgroup }
            ?: lesson.subgroups.firstOrNull { it.common }
            ?: lesson.subgroups.firstOrNull()
        val parts = mutableListOf<String>()
        if (sg?.room?.isNotBlank() == true) {
            parts.add(context.getString(R.string.room_label, sg.room))
        }
        if (sg?.teacher?.isNotBlank() == true) {
            parts.add(sg.teacher)
        }
        return parts.joinToString(" · ")
    }

    /** Остаток в секундах -> «Ч:ММ». */
    private fun setCountdown(views: RemoteViews, secondsLeft: Int) {
        if (secondsLeft <= 0) {
            views.setTextViewText(R.id.widget_countdown, "0:00")
            return
        }
        val h = secondsLeft / 3600
        val m = (secondsLeft % 3600) / 60
        // Секунды не показываем — достаточно часов и минут.
        views.setTextViewText(R.id.widget_countdown, "%d:%02d".format(h, m))
    }

    /** Пара считается полезной для пользователя: непустая и (общая или своя подгруппа). */
    private fun Lesson.isRelevant(ownSubgroup: Int): Boolean =
        subject.isNotBlank() && subgroups.any { it.common || it.number == ownSubgroup }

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
        views.setTextColor(R.id.widget_details, color(R.color.text_dim))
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
