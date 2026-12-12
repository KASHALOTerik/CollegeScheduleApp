package com.example.ishnkschedule.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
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
import kotlin.math.abs

/**
 * Одна страница дня в пейджере: грузит расписание [ARG_DATE_ISO] и рисует список пар.
 * Стратегия — network-first: сразу из кэша (если есть), затем фоновая докачка
 * с сайта; при успехе перерисовываем UI, обновляем виджеты и алармы для сегодняшнего дня.
 * В фоне предзагружаем соседние дни (±3) — свайпы дальше от «сегодня» мгновенные.
 */
class DayPageFragment : Fragment() {

    companion object {
        const val ARG_DATE_ISO = "date_iso"
        /** Сколько дней в каждую сторону от текущей дополнительно скачивать в фоне. */
        private const val PRELOAD_DAYS = 3
    }

    private lateinit var lessonList: LinearLayout
    private lateinit var emptyView: TextView
    private lateinit var progress: ProgressBar

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_day, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        lessonList = view.findViewById(R.id.lesson_list)
        emptyView = view.findViewById(R.id.empty_view)
        progress = view.findViewById(R.id.progress)

        loadDateIso(requireArguments().getString(ARG_DATE_ISO) ?: return)
    }

    /** Cache-first загрузка [dateIso] + фоновый network-фолбэк и предзагрузка соседей. */
    private fun loadDateIso(dateIso: String) {
        val cached = ScheduleCache.load(requireContext(), dateIso)
        if (cached != null) {
            renderLessons(cached)
        } else {
            lessonList.removeAllViews()
            emptyView.visibility = View.GONE
            progress.visibility = View.VISIBLE
        }

        val appCtx = requireContext().applicationContext
        Thread {
            preloadNeighbors(dateIso)

            val url = ScheduleFetcher.buildUrl(AppPrefs.groupSegment(requireContext()), dateIso)
            val html = ScheduleFetcher.fetchHtml(url)
            if (html != null) {
                val lessons = DayPageParser.parse(html)
                ScheduleCache.save(appCtx, dateIso, lessons)
                requireActivity().runOnUiThread {
                    if (!isAdded) return@runOnUiThread
                    renderLessons(lessons)
                    WidgetRefresher.refreshAll(appCtx)
                    if (dateIso == ScheduleCache.todayIso()) {
                        // Пересобираем напоминания только для реально сегодняшнего дня.
                        com.example.ishnkschedule.alarm.AlarmScheduler.rescheduleForToday(requireContext())
                    }
                }
            } else if (cached != null) {
                // Сеть упала, но кэш есть — молча оставляем его на экране.
                requireActivity().runOnUiThread {
                    if (!isAdded) return@runOnUiThread
                    emptyView.visibility = View.GONE
                }
            } else {
                requireActivity().runOnUiThread {
                    if (!isAdded) return@runOnUiThread
                    progress.visibility = View.GONE
                    lessonList.removeAllViews()
                    emptyView.text = getString(R.string.load_error)
                    emptyView.visibility = View.VISIBLE
                }
            }
        }.start()
    }

    /** Фоновая докачка ±[PRELOAD_DAYS] дней вокруг [dateIso] — без перерисовки UI. */
    private fun preloadNeighbors(dateIso: String) {
        val todayCal = ScheduleCache.parseDateIso(dateIso) ?: return
        val appCtx = requireContext().applicationContext
        for (delta in 1..PRELOAD_DAYS) {
            for (sign in listOf(-1, 1)) {
                val iso = addDays(todayCal, sign * delta)
                if (ScheduleCache.has(appCtx, iso)) continue // уже в кэше — не качаем
                fetchAndSave(iso)
            }
        }
    }

    private fun addDays(cal: java.util.Calendar, days: Int): String {
        val c = cal.clone() as java.util.Calendar
        c.add(java.util.Calendar.DAY_OF_MONTH, days)
        return "%04d-%02d-%02d".format(java.util.Locale.US, c.get(java.util.Calendar.YEAR),
            c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
    }

    private fun fetchAndSave(dateIso: String) {
        val url = ScheduleFetcher.buildUrl(AppPrefs.groupSegment(requireContext()), dateIso)
        val html = ScheduleFetcher.fetchHtml(url) ?: return
        ScheduleCache.save(requireContext().applicationContext, dateIso, DayPageParser.parse(html))
    }

    /** Рендерит список пар в [lessonList] (логика переехала из MainActivity). */
    private fun renderLessons(lessons: List<Lesson>) {
        progress.visibility = View.GONE

        val nowMin = ScheduleCache.currentMinuteOfDay()
        val ownSubgroup = AppPrefs.ownSubgroup(requireContext())

        lessonList.removeAllViews()
        emptyView.visibility = if (lessons.isEmpty()) View.VISIBLE else View.GONE
        if (lessons.isEmpty()) {
            emptyView.text = getString(R.string.empty_day)
            return
        }

        val sorted = lessons.sortedBy { it.pairNumber }
        // Сегодняшний день в формате YYYYMMDD — для сравнения с полями date у пар.
        val todayYmd = ScheduleCache.todayIso().replace("-", "").toInt()

        // Ближайшая ещё не начавшаяся пара дня — подсвечивается рамкой (см. bindRow:
        // рамка показывается только если пара реально из сегодняшнего дня).
        val nextPairIndex = sorted.indexOfFirst { it.status(nowMin) == LessonStatus.FUTURE }

        for ((index, lesson) in sorted.withIndex()) {
            val row = layoutInflater.inflate(R.layout.item_lesson, lessonList, false)
            bindRow(row, lesson, ownSubgroup, nowMin, todayYmd, index == nextPairIndex)
            lessonList.addView(row)

            // Перемена рисуется строго ПОСЛЕ пары, к которой привязан breakAfterMin.
            // Сайт отдаёт «перемена N мин» в карточке КАЖДОЙ пары, включая последнюю
            // за день — плашка после последней пары лишняя, поэтому режем по позиции:
            // рисуем только если это НЕ последняя пара дня (баг раунда №1).
            val gapMin = lesson.breakAfterMin ?: 0
            if (gapMin > 0 && index < sorted.lastIndex) {
                val plate = layoutInflater.inflate(R.layout.item_break, lessonList, false)
                plate.findViewById<TextView>(R.id.break_text).text =
                    getString(R.string.break_plate, gapMin)
                lessonList.addView(plate)
            }
        }
    }

    /** Заполняет одну карточку пары [R.layout.item_lesson]. */
    private fun bindRow(row: View, lesson: Lesson, ownSubgroup: Int, nowMin: Int, todayYmd: Int, isNextPair: Boolean) {
        val timeView = row.findViewById<TextView>(R.id.lesson_time)
        val pairView = row.findViewById<TextView>(R.id.lesson_pair)
        val subjectView = row.findViewById<TextView>(R.id.lesson_subject)
        val topicView = row.findViewById<TextView>(R.id.lesson_topic)
        val subGroupContainer = row.findViewById<LinearLayout>(R.id.lesson_subgroups)
        val statusView = row.findViewById<TextView>(R.id.lesson_status)

        // Время пары с указанием конца: «08:30 – 09:50».
        timeView.text = "${minutesToHHmm(lesson.startTimeMin)} – ${minutesToHHmm(lesson.endTimeMin)}"
        // Номер пары: римскими и обычными цифрами — «II пара · 2».
        pairView.text = getString(R.string.pair_label, romanPairNumber(lesson.pairNumber), lesson.pairNumber)
        subjectView.text = lesson.subject
        topicView.text = lesson.topic
        topicView.visibility = if (lesson.topic.isBlank()) View.GONE else View.VISIBLE

        val accent = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.accent)
        val dim = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.text_dim)
        val cardBg = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.card_bg)

        // Принадлежность дня важнее «времени суток»: статусы и рамка показываются только
        // для пар сегодняшнего дня. Прошлые дни — тусклые без всяких статусов.
        val st = lesson.status(nowMin)
        val isPastDay = lesson.date > 0 && lesson.date < todayYmd

        if (isPastDay) {
            row.alpha = 0.45f
        } else if (lesson.date == todayYmd) {
            when (st) {
                LessonStatus.PAST -> row.alpha = 0.55f
                LessonStatus.CURRENT -> {
                    statusView.text = getString(R.string.status_current)
                    statusView.setBackgroundColor(accent)
                }
                LessonStatus.FUTURE -> if (isNextPair) {
                    // Ближайшая пара дня — рамка акцентного цвета.
                    row.background = androidx.core.content.ContextCompat.getDrawable(
                        requireContext(), R.drawable.bg_card_highlight)
                }
            }
        } else {
            statusView.text = ""
            row.alpha = 1f
        }

        // Если в паре есть только чужая подгруппа (и она не общая) — приглушённое начертание.
        val belongsToMe = lesson.hasOwnSubgroup(ownSubgroup) || lesson.subgroups.any { it.common }
        if (!belongsToMe && st != LessonStatus.PAST) {
            subjectView.setTextColor(dim)
            topicView.setTextColor(dim)
        }

        // Строки подгрупп: общая пара отличается от строк «Подгр. N».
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
}