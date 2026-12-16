package com.example.ishnkschedule.ui

import android.Manifest
import android.app.DatePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.viewpager2.widget.ViewPager2
import com.example.ishnkschedule.BuildConfig
import com.example.ishnkschedule.R
import com.example.ishnkschedule.alarm.AlarmScheduler
import com.example.ishnkschedule.alarm.ExactAlarmPermission
import com.example.ishnkschedule.cache.AppPrefs
import com.example.ishnkschedule.cache.ScheduleCache
import com.example.ishnkschedule.model.LessonStatus
import com.example.ishnkschedule.model.status
import com.example.ishnkschedule.net.UpdateChecker
import com.example.ishnkschedule.widget.WidgetRefresher
import com.example.ishnkschedule.widget.WidgetUpdateReceiver
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Главный экран: ViewPager2 со страницами-днями ([DayPageFragment]).
 * Переключение дней — нативный свайп пейджера; здесь верхняя дата,
 * кнопки «Сегодня» / настройки, выбор даты, обработка даты из уведомления/виджета
 * и минутный пересчёт статусов. После полуночи «сегодня» переезжает на новый день.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DATE_ISO = "date_iso"
        private const val REQUEST_CODE_NOTIFICATIONS = 101
    }

    private lateinit var pager: ViewPager2
    private lateinit var dateLabel: TextView
    private lateinit var adapter: DayPagerAdapter

    /** «Сегодня» на момент последней проверки — чтобы заметить полночь. */
    private var currentTodayIso = ScheduleCache.todayIso()

    /** Пока адаптер пересоздаётся, коллбэк пейджера не должен менять заголовок. */
    private var rebasingPager = false

    private val minuteTicker = Handler(Looper.getMainLooper())
    private val minuteRunnable = object : Runnable {
        override fun run() {
            tick()
            minuteTicker.postDelayed(this, delayToNextMinute())
        }
    }

    private val settingsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            // Настройки могли сменить группу/подгруппу — пересоздаём страницы,
            // чтобы они перечитали кэш и настройки, не дожидаясь перезапуска.
            val viewedIso = adapter.dateAtPosition(pager.currentItem)
            rebasePager(viewedIso)
            WidgetRefresher.refreshAll(applicationContext)
            AlarmScheduler.rescheduleForToday(applicationContext)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Старые дни из кэша больше не нужны — чистим в фоне.
        Thread { ScheduleCache.pruneOld(applicationContext) }.start()

        // Разрешение на уведомления (Android 13+). Без него напоминания молча не показываются.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_CODE_NOTIFICATIONS)
        }

        // Разрешение на точные будильники: один раз при первом запуске + кнопка в настройках.
        ExactAlarmPermission.requestOnce(this)

        pager = findViewById(R.id.pager)
        dateLabel = findViewById(R.id.date_label)
        adapter = DayPagerAdapter(this)
        pager.adapter = adapter
        pager.offscreenPageLimit = 1

        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                if (rebasingPager) return
                val iso = adapter.dateAtPosition(position)
                dateLabel.text = labelFor(iso)
                // Соседние страницы создаются заранее и сеть не трогают;
                // видимой странице разрешаем докачать день.
                supportFragmentManager.fragments
                    .filterIsInstance<DayPageFragment>()
                    .firstOrNull { it.dateIso() == iso }
                    ?.onShown()
            }
        })

        // Каждое открытие приложения гарантирует, что тикер виджета запущен.
        runCatching { WidgetUpdateReceiver.scheduleTicker(applicationContext) }

        findViewById<TextView>(R.id.btn_today).setOnClickListener {
            checkDayChange()
            pager.setCurrentItem(DayPagerAdapter.TODAY_INDEX, true)
        }
        // «Ближайшая пара»: сегодняшняя ближайшая не начавшаяся пара; если их нет — завтра.
        findViewById<TextView>(R.id.btn_next_pair).setOnClickListener {
            val todayIso = ScheduleCache.todayIso()
            val nowMin = ScheduleCache.currentMinuteOfDay()
            val lessonsToday = ScheduleCache.load(this, todayIso)?.sortedBy { it.pairNumber }
                ?: emptyList()
            val hasFutureToday = lessonsToday.any { it.status(nowMin) == LessonStatus.FUTURE }
            showDate(if (hasFutureToday) todayIso else ScheduleCache.plusOneDay(todayIso), smooth = true)
        }
        findViewById<ImageButton>(R.id.btn_settings).setOnClickListener {
            settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
        }
        // Тап по дате — выбор дня без долгих свайпов.
        dateLabel.setOnClickListener { showDatePicker() }

        // Дата из уведомления/виджета → прыжок к этому дню; по умолчанию — сегодня.
        val initial = intent.getStringExtra(EXTRA_DATE_ISO) ?: currentTodayIso
        showDate(initial, smooth = false)

        // Автопроверка обновлений: только в окне 17:00–07:30 и не чаще раза в 24 часа
        // (AppPrefs.shouldAutoUpdateCheck), в фоне, чтобы не блокировать UI.
        if (AppPrefs.isWithinUpdatePromptWindow() && AppPrefs.shouldAutoUpdateCheck(this)) {
            AppPrefs.stampAutoUpdateCheck(this)
            Thread {
                runCatching { UpdateChecker.fetchLatest() }.getOrNull()?.let { remote ->
                    if (!UpdateChecker.isUpToDate(remote, BuildConfig.VERSION_CODE)) {
                        runOnUiThread { UpdateDialogs.showNewVersion(this, remote) }
                    }
                }
            }.start()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        checkDayChange()
        intent.getStringExtra(EXTRA_DATE_ISO)?.let { showDate(it) }
    }

    override fun onResume() {
        super.onResume()
        checkDayChange()
        dateLabel.text = labelFor(adapter.dateAtPosition(pager.currentItem))
        currentDayFragment()?.refreshStatuses()
        minuteTicker.removeCallbacks(minuteRunnable)
        minuteTicker.postDelayed(minuteRunnable, delayToNextMinute())
    }

    override fun onPause() {
        super.onPause()
        minuteTicker.removeCallbacks(minuteRunnable)
    }

    /** Открыт ли сейчас в пейджере день [dateIso] (для разрешения сетевой загрузки). */
    fun isCurrentDate(dateIso: String): Boolean {
        if (!::adapter.isInitialized || !::pager.isInitialized) return false
        return adapter.dateAtPosition(pager.currentItem) == dateIso
    }

    /** Раз в минуту: полночь и подписи «идёт сейчас» / рамка следующей пары. */
    private fun tick() {
        checkDayChange()
        currentDayFragment()?.refreshStatuses()
    }

    /**
     * Если наступил новый день:
     * - открыт сегодняшний день → переходим на новый сегодняшний;
     * - открыт любой другой день → остаёмся на нём.
     */
    private fun checkDayChange() {
        val nowIso = ScheduleCache.todayIso()
        if (nowIso == currentTodayIso) return

        val viewedIso = adapter.dateAtPosition(pager.currentItem)
        val wasToday = viewedIso == currentTodayIso
        currentTodayIso = nowIso
        rebasePager(if (wasToday) nowIso else viewedIso)

        AlarmScheduler.rescheduleForToday(applicationContext)
        WidgetRefresher.refreshAll(applicationContext)
    }

    /** Пересоздать адаптер (новые страницы перечитают кэш) и остаться на [dateIso]. */
    private fun rebasePager(dateIso: String) {
        rebasingPager = true
        adapter = DayPagerAdapter(this)
        pager.adapter = adapter
        pager.setCurrentItem(adapter.positionOf(dateIso), false)
        dateLabel.text = labelFor(dateIso)
        pager.post { rebasingPager = false }
    }

    private fun showDate(dateIso: String, smooth: Boolean = false) {
        pager.setCurrentItem(adapter.positionOf(dateIso), smooth)
        dateLabel.text = labelFor(dateIso)
    }

    private fun showDatePicker() {
        val current = ScheduleCache.parseDateIso(adapter.dateAtPosition(pager.currentItem))
            ?: Calendar.getInstance()
        DatePickerDialog(
            this,
            { _, year, month, day ->
                val c = Calendar.getInstance().apply {
                    set(Calendar.YEAR, year)
                    set(Calendar.MONTH, month)
                    set(Calendar.DAY_OF_MONTH, day)
                }
                showDate(ScheduleCache.isoOf(c))
            },
            current.get(Calendar.YEAR),
            current.get(Calendar.MONTH),
            current.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    private fun currentDayFragment(): DayPageFragment? =
        supportFragmentManager.fragments
            .filterIsInstance<DayPageFragment>()
            .firstOrNull { it.isResumed }

    /** «Сегодня, 9 декабря 2026, среда» / «Завтра, …» / просто дата.
     *  Префиксы «сегодня/завтра» отключаются в настройках (dh_today). */
    private fun labelFor(dateIso: String): String {
        val pretty = prettyDate(dateIso)
        if (!AppPrefs.dhToday(this)) return pretty
        return when (dateIso) {
            currentTodayIso -> getString(R.string.date_today, pretty)
            ScheduleCache.plusOneDay(currentTodayIso) -> getString(R.string.date_tomorrow, pretty)
            else -> pretty
        }
    }

    /** «9 декабря 2026, среда» — части собираются по переключателям настройки. */
    private fun prettyDate(dateIso: String): String {
        val cal = ScheduleCache.parseDateIso(dateIso) ?: return dateIso
        val locale = Locale("ru")
        val parts = mutableListOf<String>()
        if (AppPrefs.dhDate(this)) parts.add(SimpleDateFormat("d", locale).format(cal.time))
        if (AppPrefs.dhMonth(this)) parts.add(SimpleDateFormat("MMMM", locale).format(cal.time))
        if (AppPrefs.dhYear(this)) parts.add(cal.get(Calendar.YEAR).toString())
        val date = parts.joinToString(" ")
        val weekday =
            if (AppPrefs.dhWeekday(this)) SimpleDateFormat("EEEE", locale).format(cal.time) else ""
        val joined = listOf(date, weekday).filter { it.isNotBlank() }.joinToString(", ")
        // Если все части отключены — показываем полный заголовок по умолчанию.
        return if (joined.isBlank()) SimpleDateFormat("d MMMM yyyy, EEEE", locale).format(cal.time)
        else joined
    }

    private fun delayToNextMinute(): Long {
        val c = Calendar.getInstance()
        val passed = c.get(Calendar.SECOND) * 1000L + c.get(Calendar.MILLISECOND)
        return (60_000L - passed).coerceAtLeast(1_000L)
    }
}
