package com.example.ishnkschedule.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.example.ishnkschedule.R
import com.example.ishnkschedule.model.minutesToHHmm
import com.example.ishnkschedule.ui.MainActivity

/**
 * Показывает уведомление-напоминание «Пара N через 15 минут».
 * Тап открывает приложение на нужную дату.
 */
class NotificationReceiver : BroadcastReceiver() {

    companion object {
        const val EXTRA_DATE_ISO = "date_iso"
        const val EXTRA_PAIR_NUMBER = "pair_number"
        private const val CHANNEL_ID = "reminders"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val dateIso = intent.getStringExtra(EXTRA_DATE_ISO) ?: return
        val pairNumber = intent.getIntExtra(EXTRA_PAIR_NUMBER, 0)
        if (pairNumber <= 0) return

        ensureChannel(context)

        val title = context.getString(R.string.notify_title, roman(pairNumber))
        val timeHint = ScheduleTimeLocator.firstStartMinute(context, dateIso)
            ?.let { minutesToHHmm(it) } ?: ""
        val text = if (timeHint.isEmpty()) {
            context.getString(R.string.notify_body)
        } else {
            context.getString(R.string.notify_body_time, timeHint)
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_DATE_ISO, dateIso)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = android.app.PendingIntent.getActivity(
            context, pairNumber, openIntent, android.app.PendingIntent.FLAG_IMMUTABLE)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setDefaults(android.app.Notification.DEFAULT_ALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(pairNumber, notification)
    }

    private fun roman(n: Int): String = when (n) {
        1 -> "I"; 2 -> "II"; 3 -> "III"; 4 -> "IV"; 5 -> "V"
        else -> n.toString()
    }

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply { description = context.getString(R.string.channel_desc) }
        nm.createNotificationChannel(channel)
    }
}

/** Время первой пары дня — для текста уведомления. */
object ScheduleTimeLocator {
    fun firstStartMinute(context: Context, dateIso: String): Int? =
        com.example.ishnkschedule.cache.ScheduleCache.load(context, dateIso)
            ?.minByOrNull { it.startTimeMin }?.startTimeMin
}