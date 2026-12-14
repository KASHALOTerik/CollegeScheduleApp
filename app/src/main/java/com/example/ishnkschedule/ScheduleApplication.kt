package com.example.ishnkschedule

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.example.ishnkschedule.cache.AppPrefs

/**
 * Точка входа приложения: применяет сохранённую тему оформления до создания активностей.
 * По умолчанию — тёмная тема (MODE_NIGHT_YES). Тема не следует системной,
 * пока пользователь явно не переключил её в настройках.
 */
class ScheduleApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        AppCompatDelegate.setDefaultNightMode(AppPrefs.getNightMode(this))
    }
}