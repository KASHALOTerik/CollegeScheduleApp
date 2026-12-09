package com.example.ishnkschedule.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

/**
 * Виджет на главном экране: следующая пара + таймер до начала,
 * идёт сейчас — остаток до конца; ниже первая пара завтра.
 * Данные берёт ТОЛЬКО из кэша (см. WidgetRefresher).
 */
class ScheduleWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetRefresher.refreshAll(context)
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }

    /** Periodic TICK (см. app_widget_info): перерисовка без сети. */
    override fun onAppWidgetOptionsChanged(
        context: Context, appWidgetManager: AppWidgetManager,
        appWidgetId: Int, newOptions: Bundle?) {
        WidgetRefresher.refreshAll(context)
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
    }
}