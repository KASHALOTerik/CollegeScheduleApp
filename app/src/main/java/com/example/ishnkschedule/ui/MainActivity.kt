package com.example.ishnkschedule.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.ishnkschedule.R
import com.example.ishnkschedule.cache.AppPrefs
import com.example.ishnkschedule.cache.ScheduleCache
import com.example.ishnkschedule.model.Lesson
import com.example.ishnkschedule.model.LessonStatus
import com.example.ishnkschedule.model.hasOwnSubgroup
import com.example.ishnkschedule.model.minutesToHHmm
import com.example.ishnkschedule.model.status
import com.example.ishnkschedule.net.ScheduleFetcher
import com.example.ishnkschedule.parse.DayPageParser
import com.example.ishnkschedule.widget.WidgetRefresher
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/**
 * Главный экран: расписание на один день с навигацией по датам.
 * Стратегия загрузки: network-first — сразу рисуем из кэша (если есть),
 * затем в фоне докачиваем актуальную версию с сайта и перезаписываем UI.
 */
class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DATE_ISO = "date_iso"
        private const val REQUEST_CODE_NOTIFICATIONS = 101
    }

    private lateinit var dateLabel: TextView
    private lateinit var lessonList: LinearLayout
    private lateinit var emptyView: TextView
    private lateinit var progress: ProgressBar
    private lateinit var scroll: ScrollView

    /** Currently displayed ISO date. */
    private var currentDateIso: String = ScheduleCache.todayIso()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Разрешение на уведомления (Android 13+). Без него напоминания молча не показываются.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_CODE_NOTIFICATIONS)
        }

        dateLabel = findViewById(R.id.date_label)
        lessonList = findViewById(R.id.lesson_list)
        emptyView = findViewById(R.id.empty_view)
        progress = findViewById(R.id.progress)
        scroll = findViewById(R.id.scroll)

        // Перевод дня свайпом: флип влево → следующий день, вправо → предыдущий.
        val swipeThresholdPx = 72 * resources.displayMetrics.density.toInt()
        val daySwipeDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                val startX = e1?.x ?: return false
                val startY = e1.y
                val dx = e2.x - startX
                val dy = abs(e2.y - startY)
                // Горизонтальный и достаточный по длине свайп.
                if (abs(dx) < swipeThresholdPx || abs(dx) <= dy) return false
                shiftDay(if (dx > 0) -1 else 1)
                return true
            }
        })
        scroll.setOnTouchListener { _, event -> daySwipeDetector.onTouchEvent(event) }

        // Navigation buttons.
        findViewById<ImageButton>(R.id.btn_prev_day).setOnClickListener { shiftDay(-1) }
        findViewById<ImageButton>(R.id.btn_next_day).setOnClickListener { shiftDay(1) }
        findViewById<TextView>(R.id.btn_today).setOnClickListener { showDate(ScheduleCache.todayIso()) }
        findViewById<ImageButton>(R.id.btn_settings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        val initial = intent.getStringExtra(EXTRA_DATE_ISO) ?: ScheduleCache.todayIso()
        showDate(initial)
    }

    /** Switch the visible date and load that day's schedule. */
    private fun shiftDay(delta: Int) {
        val cal = ScheduleCache.parseDateIso(currentDateIso) ?: return
        cal.add(Calendar.DAY_OF_MONTH, delta)
        showDate(formatIso(cal))
    }

    /** Load + render [dateIso]. */
    private fun showDate(dateIso: String) {
        currentDateIso = dateIso
        dateLabel.text = prettyDate(dateIso)

        val cached = ScheduleCache.load(this, dateIso)
        if (cached != null) {
            renderLessons(cached)
        } else {
            lessonList.removeAllViews()
            emptyView.visibility = View.GONE
            progress.visibility = View.VISIBLE
        }

        // Background fetch: network first, fallback to whatever is in cache.
        Thread {
            val url = ScheduleFetcher.buildUrl(AppPrefs.groupSegment(this), dateIso)
            val html = ScheduleFetcher.fetchHtml(url)
            runOnUiThread {
                if (html != null) {
                    val lessons = DayPageParser.parse(html)
                    ScheduleCache.save(this, dateIso, lessons)
                    renderLessons(lessons)
                    WidgetRefresher.refreshAll(applicationContext)
                    if (dateIso == ScheduleCache.todayIso()) {
                        // Rebuild reminder alarms for the freshly loaded day.
                        com.example.ishnkschedule.alarm.AlarmScheduler.rescheduleForToday(this)
                    }
                } else if (cached != null) {
                    // Network failed but we have a cache — keep rendering it silently.
                    emptyView.visibility = View.GONE
                } else {
                    progress.visibility = View.GONE
                    lessonList.removeAllViews()
                    emptyView.text = getString(R.string.load_error)
                    emptyView.visibility = View.VISIBLE
                }
            }
        }.start()
    }

    /** Render the day's lessons into [lessonList]. */
    private fun renderLessons(lessons: List<Lesson>) {
        progress.visibility = View.GONE

        val nowMin = ScheduleCache.currentMinuteOfDay()
        val ownSubgroup = AppPrefs.ownSubgroup(this)

        lessonList.removeAllViews()
        emptyView.visibility = if (lessons.isEmpty()) View.VISIBLE else View.GONE
        if (lessons.isEmpty()) {
            emptyView.text = getString(R.string.empty_day)
            return
        }

        for (lesson in lessons.sortedBy { it.pairNumber }) {
            val row = layoutInflater.inflate(R.layout.item_lesson, lessonList, false)
            bindRow(row, lesson, ownSubgroup, nowMin)
            lessonList.addView(row)
        }
    }

    /** Fill one [R.layout.item_lesson] view. */
    private fun bindRow(row: View, lesson: Lesson, ownSubgroup: Int, nowMin: Int) {
        val timeView = row.findViewById<TextView>(R.id.lesson_time)
        val pairView = row.findViewById<TextView>(R.id.lesson_pair)
        val subjectView = row.findViewById<TextView>(R.id.lesson_subject)
        val topicView = row.findViewById<TextView>(R.id.lesson_topic)
        val subGroupContainer = row.findViewById<LinearLayout>(R.id.lesson_subgroups)
        val statusView = row.findViewById<TextView>(R.id.lesson_status)

        // Время пары с указанием конца: «08:30 – 09:50».
        timeView.text = "${minutesToHHmm(lesson.startTimeMin)} – ${minutesToHHmm(lesson.endTimeMin)}"
        pairView.text = romanPairNumber(lesson.pairNumber) + " пара"
        subjectView.text = lesson.subject
        topicView.text = lesson.topic
        topicView.visibility = if (lesson.topic.isBlank()) View.GONE else View.VISIBLE

        val st = lesson.status(nowMin)
        val accent = androidx.core.content.ContextCompat.getColor(this, R.color.accent)
        val cardBg = androidx.core.content.ContextCompat.getColor(this, R.color.card_bg)

        // Status styling.
        when (st) {
            LessonStatus.PAST -> row.alpha = 0.55f
            LessonStatus.CURRENT -> {
                statusView.text = getString(R.string.status_current)
                statusView.setBackgroundColor(accent)
                row.setBackgroundColor(cardBg)
            }
            LessonStatus.FUTURE -> {}
        }

        // Subgroup rows: common lesson drawn differently from subGroupN rows.
        for (sg in lesson.subgroups.sortedBy { it.number }) {
            val sgRow = layoutInflater.inflate(R.layout.item_subgroup, subGroupContainer, false)
            val sgText = sgRow.findViewById<TextView>(R.id.subgroup_text)
            sgRow.tag = null

            // Общая пара тоже показывает преподавателя и аудиторию (если они есть).
            sgText.text = buildList {
                add(if (sg.common) getString(R.string.subgroup_common) else "Подгр. ${sg.number}")
                if (sg.teacher.isNotBlank()) add(sg.teacher)
                if (sg.room.isNotBlank()) add("ауд. ${sg.room}")
            }.joinToString(" · ")

            // Highlight own subgroup.
            if (!sg.common && sg.number == ownSubgroup) {
                sgText.setTextColor(accent)
                sgRow.setBackgroundColor(cardBg)
            }

            subGroupContainer.addView(sgRow)
        }
    }

    private fun romanPairNumber(n: Int): String = when (n) {
        1 -> "I"; 2 -> "II"; 3 -> "III"; 4 -> "IV"; 5 -> "V"
        else -> n.toString()
    }

    /** "9 декабря 2026, среда". */
    private fun prettyDate(dateIso: String): String {
        val cal = ScheduleCache.parseDateIso(dateIso) ?: return dateIso
        val fmt = SimpleDateFormat("d MMMM yyyy, EEEE", Locale("ru"))
        return fmt.format(cal.time)
    }

    private fun formatIso(cal: Calendar): String =
        "%04d-%02d-%02d".format(Locale.US, cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
}