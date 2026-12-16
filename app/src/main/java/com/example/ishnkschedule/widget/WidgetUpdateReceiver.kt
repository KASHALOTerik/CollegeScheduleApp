package com.example.ishnkschedule.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.example.ishnkschedule.alarm.AlarmScheduler
import com.example.ishnkschedule.cache.AppPrefs
import com.example.ishnkschedule.cache.ScheduleCache
import com.example.ishnkschedule.net.FeedbackQueue
import com.example.ishnkschedule.net.ScheduleFetcher
import com.example.ishnkschedule.parse.DayPageParser

/**
 * Минутный тик виджета.
 *
 * Экономия батареи и нагрузки на сайт:
 * - будильник неточный и не «wakeup» — спящий телефон не будит;
 * - при выключенном экране ничего не делаем;
 * - до 5:00 и после конца последней пары ночной виджет рисуется один раз,
 *   а не каждую минуту;
 * - расписание перекачивается не чаще раза в час (при ошибке — пауза 10 минут).
 */
class WidgetUpdateReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_WIDGET_TICK = "com.example.ishnkschedule.action.WIDGET_TICK"
        private const val NIGHT_KEY = "widget_night_date"
        private const val EMPTY_KEY = "widget_empty_date"
        private const val FETCH_ATTEMPT_KEY = "widget_fetch_attempt"
        private const val FETCH_RETRY_MS = 10 * 60_000L
        private const val DAY_START_MIN = 5 * 60

        /** Установить периодический тик раз в 60 секунд (не будит спящий телефон). */
        fun scheduleTicker(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = PendingIntent.getBroadcast(
                context, 1001,
                Intent(context, WidgetUpdateReceiver::class.java).apply { action = ACTION_WIDGET_TICK },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            am.setInexactRepeating(
                AlarmManager.RTC,
                System.currentTimeMillis() + 60_000L,
                60_000L, pi)
        }

        /** Убрать тик (при удалении/необходимости). */
        fun cancelTicker(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(PendingIntent.getBroadcast(
                context, 1001,
                Intent(context, WidgetUpdateReceiver::class.java).apply { action = ACTION_WIDGET_TICK },
                PendingIntent.FLAG_IMMUTABLE))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_WIDGET_TICK) return

        // Экран выключен — виджет не виден, обновлять нечего.
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm?.isInteractive != true) return

        val nowMin = ScheduleCache.currentMinuteOfDay()
        val todayIso = ScheduleCache.todayIso()
        val lessonsToday = ScheduleCache.load(context, todayIso)

        // Нет кэша на сегодня — один запрос, дальше тик продолжит работу.
        if (lessonsToday == null) {
            fetchIfAllowed(context, todayIso)
            return
        }

        val endToday = WidgetRefresher.activeEndMinute(context)

        // Ночь до 5:00.
        if (nowMin < DAY_START_MIN) {
            renderNightOnce(context, todayIso)
            return
        }

        // После последней пары — тоже ночной режим, но рисуем его один раз.
        if (endToday != null && nowMin > endToday) {
            val target = ScheduleCache.plusOneDay(todayIso)
            if (ScheduleCache.load(context, target) == null) fetchIfAllowed(context, target)
            renderNightOnce(context, todayIso)
            return
        }

        // Пар на сегодня нет: показать «занятий нет» один раз и не крутить виджет весь день.
        if (endToday == null) {
            if (!ScheduleCache.isFresh(context, todayIso)) fetchIfAllowed(context, todayIso)
            renderEmptyOnce(context, todayIso)
            return
        }

        // Дневное окно: обычная отрисовка и раз в час обновление с сайта.
        AppPrefs.prefs(context).edit().remove(NIGHT_KEY).remove(EMPTY_KEY).apply()
        WidgetRefresher.refreshAll(context)
        if (!AlarmScheduler.scheduledFor(context, todayIso)) {
            AlarmScheduler.rescheduleForToday(context)
        }
        if (!ScheduleCache.isFresh(context, todayIso)) {
            fetchIfAllowed(context, todayIso)
        }
    }

    /** Ночной виджет перерисовываем максимум один раз за ночь. */
    private fun renderNightOnce(context: Context, todayIso: String) {
        val prefs = AppPrefs.prefs(context)
        if (prefs.getString(NIGHT_KEY, null) == todayIso) return
        WidgetRefresher.refreshAll(context)
        prefs.edit().putString(NIGHT_KEY, todayIso).apply()
    }

    /** «Занятий нет» — тоже один раз в день, чтобы не крутить виджет впустую. */
    private fun renderEmptyOnce(context: Context, todayIso: String) {
        val prefs = AppPrefs.prefs(context)
        if (prefs.getString(EMPTY_KEY, null) == todayIso) return
        WidgetRefresher.refreshAll(context)
        prefs.edit().putString(EMPTY_KEY, todayIso).apply()
    }

    /** Скачать день, но не чаще раза в 10 минут при неудачах. */
    private fun fetchIfAllowed(context: Context, dateIso: String) {
        // Загружаем с сайта только в окне 10:00–20:00; вне окна — ничего не качаем.
        if (!AppPrefs.isWithinFetchWindow()) return
        val prefs = AppPrefs.prefs(context)
        val last = prefs.getLong(FETCH_ATTEMPT_KEY, 0L)
        if (System.currentTimeMillis() - last < FETCH_RETRY_MS) return
        prefs.edit().putLong(FETCH_ATTEMPT_KEY, System.currentTimeMillis()).apply()
        val appCtx = context.applicationContext
        Thread { fetchAndCache(appCtx, dateIso) }.start()
    }

    private fun fetchAndCache(context: Context, dateIso: String) {
        try {
            val url = ScheduleFetcher.buildUrl(AppPrefs.groupSegment(context), dateIso)
            val html = ScheduleFetcher.fetchHtml(url) ?: return // нет сети — работаем из кэша
            val lessons = DayPageParser.parse(html)
            ScheduleCache.save(context, dateIso, lessons)
            // Сеть была живой — досылаем накопленную очередь обратной связи.
            FeedbackQueue.flush(context)
            WidgetRefresher.refreshAll(context)
            if (dateIso == ScheduleCache.todayIso()) {
                AlarmScheduler.rescheduleForToday(context)
            }
        } catch (e: Exception) {
            Log.w("WidgetUpdateReceiver", "fetch failed", e)
        }
    }
}
