package com.example.ishnkschedule.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.net.Uri
import android.os.Build
import com.example.ishnkschedule.cache.AppPrefs
import com.example.ishnkschedule.cache.ScheduleCache
import com.example.ishnkschedule.model.LessonStatus
import com.example.ishnkschedule.model.status
import java.util.Calendar

/**
 * Разовые точные будильники: за LEAD_MINUTES до начала каждой пары.
 * В каждый Intent кладутся extras «date_iso» (ISO-дата дня) и «pair_number»
 * (номер пары), по которым NotificationReceiver найдёт конкретную пару в кэше.
 * Ключи запланированных будильников хранятся в prefs (key "scheduled_alarms",
 * список «дата|пара»), чтобы их можно было точно отменить при пересчёте.
 */
object AlarmScheduler {

    const val ACTION_NOTIFICATION = "com.example.ishnkschedule.action.NOTIFICATION"
    private const val LEAD_MINUTES = 15

    /** Пересобрать будильники для сегодняшнего дня из кэша. */
    fun rescheduleForToday(context: Context) {
        cancelAll(context)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = alarmManager(context)
            if (!am.canScheduleExactAlarms()) return // без разрешения точных — тихо пропускаем
        }

        val today = ScheduleCache.todayIso()
        val lessons = ScheduleCache.load(context, today) ?: return
        val nowMin = ScheduleCache.currentMinuteOfDay()
        val calendarToday = ScheduleCache.parseDateIso(today) ?: return
        val scheduled = mutableListOf<String>()

        for (l in lessons) {
            if (l.status(nowMin) != LessonStatus.FUTURE) continue //_past/current — уже поздно
            if (l.subject.isBlank() || l.subgroups.isEmpty()) continue

            val alarmMinuteOfDay = l.startTimeMin - LEAD_MINUTES
            if (alarmMinuteOfDay < 0) continue
            calendarToday.set(Calendar.HOUR_OF_DAY, alarmMinuteOfDay / 60)
            calendarToday.set(Calendar.MINUTE, alarmMinuteOfDay % 60)
            if (calendarToday.timeInMillis <= System.currentTimeMillis()) continue

            setAlarm(context, calendarToday.timeInMillis, today, l.pairNumber)
            scheduled.add("$today|${l.pairNumber}")
        }

        AppPrefs.prefs(context).edit().putString("scheduled_alarms", scheduled.joinToString(",")).apply()
    }

    /** Отменить все будильники, которые мы ставили. */
    fun cancelAll(context: Context) {
        val am = alarmManager(context)
        val raw = AppPrefs.prefs(context).getString("scheduled_alarms", null).orEmpty()
        if (raw.isNotBlank()) {
            for (entry in raw.split(",")) {
                val parts = entry.split("|")
                if (parts.size != 2) continue
                try {
                    am.cancel(pendingIntent(context, parts[0], parts[1].toInt()))
                } catch (_: Exception) {}
            }
        }
        AppPrefs.prefs(context).edit().remove("scheduled_alarms").apply()
    }

    private fun alarmManager(context: Context): AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun setAlarm(context: Context, triggerAt: Long, dateIso: String, pairNumber: Int) {
        val am = alarmManager(context)
        val pi = pendingIntent(context, dateIso, pairNumber)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (e: SecurityException) {
            // нет SCHEDULE_EXACT_ALARM — падает на окно в 10 минут
            am.setWindow(AlarmManager.RTC_WAKEUP, triggerAt - 5 * 60_000L, 10 * 60_000L, pi)
        }
    }

    private fun pendingIntent(context: Context, dateIso: String, pairNumber: Int): PendingIntent {
        val intent = android.content.Intent(context, NotificationReceiver::class.java).apply {
            action = ACTION_NOTIFICATION
            data = Uri.parse("ishnk://alarm/$dateIso/$pairNumber")
            putExtra(NotificationReceiver.EXTRA_DATE_ISO, dateIso)
            putExtra(NotificationReceiver.EXTRA_PAIR_NUMBER, pairNumber)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeOf(dateIso, pairNumber),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun requestCodeOf(dateIso: String, pairNumber: Int): Int =
        (dateIso.hashCode() * 31 + pairNumber) and 0x7fffffff
}