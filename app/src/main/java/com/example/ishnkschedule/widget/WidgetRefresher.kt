package com.example.ishnkschedule.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import com.example.ishnkschedule.R
import com.example.ishnkschedule.cache.AppPrefs
import com.example.ishnkschedule.cache.ScheduleCache
import com.example.ishnkschedule.ui.MainActivity
import com.example.ishnkschedule.model.Lesson
import com.example.ishnkschedule.model.LessonStatus
import com.example.ishnkschedule.model.minutesToHHmm
import java.util.Calendar

/**
 * Единая логика отрисовки виджета: вычисляет «следующая пара / идёт сейчас»,
 * остаток времени и первую пару завтра — из кэша (сеть не будит).
 */
object WidgetRefresher {

    private const val TAG = "WidgetRefresher"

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

    private fun render(context: Context, mgr: AppWidgetManager, widgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_view)

        val todayIso = ScheduleCache.todayIso()
        val tomorrowIso = ScheduleCache.plusOneDay(todayIso)
        val ownSubgroup = AppPrefs.ownSubgroup(context)

        val lessonsToday = ScheduleCache.load(context, todayIso).orEmpty()
        val relevantToday = lessonsToday.filter { it.isRelevant(ownSubgroup) }

        val nowCal = Calendar.getInstance()
        val nowSecOfDay = nowCal.get(Calendar.HOUR_OF_DAY) * 3600 +
            nowCal.get(Calendar.MINUTE) * 60 + nowCal.get(Calendar.SECOND)

        // Ищем «идущую сейчас» Relevant-пару, иначе следующую будущую.
        val currentPair = relevantToday.find {
            l -> nowSecOfDay >= l.startTimeMin * 60 && nowSecOfDay < l.endTimeMin * 60 }
        val nextPair = if (currentPair != null) currentPair else
            relevantToday.firstOrNull { it.startTimeMin * 60 > nowSecOfDay }

        when {
            currentPair != null -> {
                views.setTextViewText(R.id.widget_time, minutesToHHmm(currentPair.startTimeMin))
                views.setTextViewText(R.id.widget_subject,
                    prefix(currentPair, ownSubgroup) + " · идёт сейчас")
                setCountdown(views, currentPair.endTimeMin * 60 - nowSecOfDay)
                views.setTextViewText(R.id.widget_state, "до конца пары")
            }
            nextPair != null -> {
                views.setTextViewText(R.id.widget_time, minutesToHHmm(nextPair.startTimeMin))
                views.setTextViewText(R.id.widget_subject, prefix(nextPair, ownSubgroup))
                setCountdown(views, nextPair.startTimeMin * 60 - nowSecOfDay)
                views.setTextViewText(R.id.widget_state, "до начала")
            }
            else -> {
                // пар сегодня больше нет (все Future-пары исчерпаны или день пуст)
                views.setTextViewText(R.id.widget_time, "")
                views.setTextViewText(R.id.widget_subject, "На сегодня занятий нет")
                setCountdown(views, 0)
                views.setTextViewText(R.id.widget_state, "")
            }
        }

        // Завтра — первая пара. Если кэша на завтра нет (загрузка идёт), строку прячем.
        val lessonsTomorrow = ScheduleCache.load(context, tomorrowIso)
        if (lessonsTomorrow == null) {
            views.setViewVisibility(R.id.widget_tomorrow, android.view.View.GONE)
        } else {
            val firstTomorrow = lessonsTomorrow.filter { it.isRelevant(ownSubgroup) }.minByOrNull { it.pairNumber }
            if (firstTomorrow != null) {
                views.setTextViewText(R.id.widget_tomorrow,
                    context.getString(R.string.widget_tomorrow_first,
                        minutesToHHmm(firstTomorrow.startTimeMin), prefix(firstTomorrow, ownSubgroup)))
            } else {
                views.setTextViewText(R.id.widget_tomorrow,
                    context.getString(R.string.widget_tomorrow_none))
            }
            views.setViewVisibility(R.id.widget_tomorrow, android.view.View.VISIBLE)
        }

        // Тап по виджету открывает приложение на расписании сегодняшнего дня.
        val openToday = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_DATE_ISO, todayIso)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        views.setOnClickPendingIntent(
            R.id.widget_root,
            PendingIntent.getActivity(context, 0, openToday,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))

        mgr.updateAppWidget(widgetId, views)
    }

    /** «Предмет — подгр. N» (или просто предмет для общей пары). */
    private fun prefix(lesson: Lesson, ownSubgroup: Int): String {
        val sub = lesson.subgroups.firstOrNull { !it.common && it.number == ownSubgroup }
        val base = if (lesson.topic.isNotBlank() && lesson.subject.isNotBlank())
            "${lesson.subject} · ${lesson.topic}" else lesson.subject
        return if (sub != null) "$base — подгр. ${sub.number}" else base
    }

    /** Остаток в секундах -> «Ч:ММ:СС» или «−Н/Д». */
    private fun setCountdown(views: RemoteViews, secondsLeft: Int) {
        if (secondsLeft <= 0) {
            views.setTextViewText(R.id.widget_countdown, "0:00:00")
            return
        }
        val h = secondsLeft / 3600
        val m = (secondsLeft % 3600) / 60
        val s = secondsLeft % 60
        views.setTextViewText(R.id.widget_countdown, "%d:%02d:%02d".format(h, m, s))
    }

    /** Пара считается полезной для пользователя: непустая и (общая или своя подгруппа). */
    private fun Lesson.isRelevant(ownSubgroup: Int): Boolean =
        subject.isNotBlank() && subgroups.any { it.common || it.number == ownSubgroup }
}