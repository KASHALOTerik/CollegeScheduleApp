package com.example.ishnkschedule.alarm

import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.ishnkschedule.cache.AppPrefs

/**
 * Разрешение на точные будильники (Android 12+).
 * Без него напоминания всё равно работают, но система может сдвигать их во времени.
 */
object ExactAlarmPermission {

    fun isGranted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(AlarmManager::class.java) ?: return true
        return am.canScheduleExactAlarms()
    }

    /** Один раз при первом запуске: если разрешения нет — открыть системный экран. */
    fun requestOnce(context: Context) {
        if (isGranted(context)) return
        if (AppPrefs.exactAlarmAsked(context)) return
        AppPrefs.setExactAlarmAsked(context, true)
        openSettings(context)
    }

    /** Системный экран «Будильники и напоминания» для нашего приложения. */
    fun openSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        try {
            context.startActivity(Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            try {
                context.startActivity(Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                // Ничего: напоминания продолжат работать в неточном режиме.
            }
        }
    }
}
