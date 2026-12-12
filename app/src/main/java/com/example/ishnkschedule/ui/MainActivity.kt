package com.example.ishnkschedule.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.viewpager2.widget.ViewPager2
import com.example.ishnkschedule.R
import com.example.ishnkschedule.cache.ScheduleCache
import com.example.ishnkschedule.widget.WidgetUpdateReceiver
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Главный экран: ViewPager2 с страницами-днями ([DayPageFragment]).
 * Переключение дней — нативный свайп пейджера; здесь только верхняя дата,
 * кнопки «Сегодня» / настройки и обработка даты из уведомления/виджета.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DATE_ISO = "date_iso"
        private const val REQUEST_CODE_NOTIFICATIONS = 101
    }

    private lateinit var pager: ViewPager2
    private lateinit var dateLabel: TextView
    private val adapter by lazy { DayPagerAdapter(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Разрешение на уведомления (Android 13+). Без него напоминания молча не показываются.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_CODE_NOTIFICATIONS)
        }

        pager = findViewById(R.id.pager)
        dateLabel = findViewById(R.id.date_label)
        pager.adapter = adapter
        // Страницы всегда подгружаются по краям, чтобы свайп был плавным.
        pager.offscreenPageLimit = 1

        // Перевод дня — нативный свайп; заголовок обновляем на смене страницы.
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                dateLabel.text = prettyDate(adapter.dateAtPosition(position))
            }
        })

        // Каждое открытие приложения гарантирует, что 60-секундный тикер виджета
        // запущен (иначе после установки без перезагрузки счётчик «до звонка» стоит).
        runCatching { WidgetUpdateReceiver.scheduleTicker(applicationContext) }

        findViewById<TextView>(R.id.btn_today).setOnClickListener { jumpToToday() }
        findViewById<ImageButton>(R.id.btn_settings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        // Дата из уведомления/виджета → прыжок к этому дню; по умолчанию — сегодня.
        val initial = intent.getStringExtra(EXTRA_DATE_ISO) ?: ScheduleCache.todayIso()
        pager.setCurrentItem(adapter.positionOf(initial), false)
        jumpToTodayIfNeeded(initial)
    }

    private fun jumpToToday() {
        pager.setCurrentItem(DayPagerAdapter.TODAY_INDEX, true)
    }

    /** Если в intent пришла дата — показать её; если это «сегодня» — просто центрируем пейджер. */
    private fun jumpToTodayIfNeeded(initialIso: String) {
        if (initialIso == ScheduleCache.todayIso()) {
            // Убедимся, что сегодня действительно на экране (могло прийти до setCurrentItem).
            pager.post { pager.setCurrentItem(DayPagerAdapter.TODAY_INDEX, false) }
        }
    }

    /** «9 декабря 2026, среда». */
    private fun prettyDate(dateIso: String): String {
        val cal = ScheduleCache.parseDateIso(dateIso) ?: return dateIso
        val fmt = SimpleDateFormat("d MMMM yyyy, EEEE", Locale("ru"))
        return fmt.format(cal.time)
    }
}