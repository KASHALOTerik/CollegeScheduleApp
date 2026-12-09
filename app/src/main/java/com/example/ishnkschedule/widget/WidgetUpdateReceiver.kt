package com.example.ishnkschedule.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.ishnkschedule.alarm.AlarmScheduler
import com.example.ishnkschedule.cache.ScheduleCache
import com.example.ishnkschedule.net.ScheduleFetcher
import com.example.ishnkschedule.parse.DayPageParser

/**
 * Реагирует на периодический тик виджета и на BOOT:
 * 1) всегда перерисовывает виджеты (кэш, без сети);
 * 2) если кэша на сегодня нет — молча докачивает его в фоне;
 * 3) после загрузки пересобирает будильники напоминаний.
 */
class WidgetUpdateReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_WIDGET_TICK = "com.example.ishnkschedule.action.WIDGET_TICK"

        /** Установить периодический тик раз в 60 секунд (вызывается из BootReceiver). */
        fun scheduleTicker(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            val pi = android.app.PendingIntent.getBroadcast(
                context, 1001,
                Intent(context, WidgetUpdateReceiver::class.java).apply { action = ACTION_WIDGET_TICK },
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            // InexactRepeating — батарею не мучает; RTC Wakeup, чтобы будить устройство.
            am.setInexactRepeating(
                android.app.AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + 60_000L,
                60_000L, pi)
        }

        /** Убрать тик (при удалении/необходимости). */
        fun cancelTicker(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            am.cancel(android.app.PendingIntent.getBroadcast(
                context, 1001,
                Intent(context, WidgetUpdateReceiver::class.java).apply { action = ACTION_WIDGET_TICK },
                android.app.PendingIntent.FLAG_IMMUTABLE))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        // 1. Мгновенная перерисовка из кэша.
        WidgetRefresher.refreshAll(context)

        // 2. Фоновая подкачка, если кэш на сегодня отсутствует (сеть не на main thread).
        val todayIso = ScheduleCache.todayIso()
        if (!ScheduleCache.has(context, todayIso)) {
            Thread { fetchAndCache(context, todayIso) }.start()
        } else {
            // Кэш есть — обновим будильники на сегодня (например после смены дня).
            AlarmScheduler.rescheduleForToday(context)
        }
    }

    private fun fetchAndCache(context: Context, dateIso: String) {
        try {
            val html = ScheduleFetcher.fetchHtml(
                ScheduleFetcher.buildUrl(com.example.ishnkschedule.cache.AppPrefs.groupSegment(context), dateIso))
                ?: return // нет сети — виджет работает из кэша
            val lessons = DayPageParser.parse(html)
            ScheduleCache.save(context, dateIso, lessons)
            WidgetRefresher.refreshAll(context)
            AlarmScheduler.rescheduleForToday(context)
        } catch (e: Exception) {
            Log.w("WidgetUpdateReceiver", "fetch failed", e)
        }
    }
}