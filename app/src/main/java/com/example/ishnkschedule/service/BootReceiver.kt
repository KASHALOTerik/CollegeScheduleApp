package com.example.ishnkschedule.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.ishnkschedule.alarm.AlarmScheduler
import com.example.ishnkschedule.widget.WidgetUpdateReceiver

/**
 * После перезагрузки устройства:
 * 1) запускает периодический тик виджета (~60 с);
 * 2) восстанавливает будильники напоминаний на сегодня.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        try {
            WidgetUpdateReceiver.scheduleTicker(context)
            AlarmScheduler.rescheduleForToday(context)
        } catch (e: Exception) {
            Log.w("BootReceiver", "boot restore failed", e)
        }
    }
}