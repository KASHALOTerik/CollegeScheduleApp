package com.example.ishnkschedule.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.ishnkschedule.alarm.AlarmScheduler
import com.example.ishnkschedule.cache.ScheduleCache
import com.example.ishnkschedule.widget.WidgetRefresher
import com.example.ishnkschedule.widget.WidgetUpdateReceiver

/**
 * Восстановление после системных событий:
 * - перезагрузка телефона;
 * - обновление приложения;
 * - смена времени, даты или часового пояса.
 * Во всех случаях заново запускаем тикер виджета и напоминания на сегодня.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED -> {
                try {
                    WidgetUpdateReceiver.scheduleTicker(context)
                    AlarmScheduler.rescheduleForToday(context)
                    WidgetRefresher.refreshAll(context)
                    Thread { ScheduleCache.pruneOld(context) }.start()
                } catch (e: Exception) {
                    Log.w("BootReceiver", "restore failed", e)
                }
            }
        }
    }
}
