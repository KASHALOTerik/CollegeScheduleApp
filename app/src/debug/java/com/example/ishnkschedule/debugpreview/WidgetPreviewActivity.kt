package com.example.ishnkschedule.debugpreview

import android.app.Activity
import android.os.Bundle
import com.example.ishnkschedule.widget.WidgetRefresher

/**
 * Только для отладки: показывает RemoteViews виджета как обычный экран.
 * Нужен на эмуляторе без лаунчера, чтобы проверить разметку и привязку данных.
 */
class WidgetPreviewActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val views = WidgetRefresher.buildViews(this)
        setContentView(views.apply(this, null))
    }
}
