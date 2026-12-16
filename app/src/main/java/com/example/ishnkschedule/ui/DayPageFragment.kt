package com.example.ishnkschedule.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.example.ishnkschedule.R
import com.example.ishnkschedule.alarm.AlarmScheduler
import com.example.ishnkschedule.cache.AppPrefs
import com.example.ishnkschedule.cache.ScheduleCache
import com.example.ishnkschedule.model.Lesson
import com.example.ishnkschedule.model.LessonStatus
import com.example.ishnkschedule.model.displaySubject
import com.example.ishnkschedule.model.hasOwnSubgroup
import com.example.ishnkschedule.model.formatTeacherName
import com.example.ishnkschedule.model.minutesToHHmm
import com.example.ishnkschedule.model.romanPairNumber
import com.example.ishnkschedule.model.status
import com.example.ishnkschedule.net.FeedbackQueue
import com.example.ishnkschedule.net.ScheduleFetcher
import com.example.ishnkschedule.parse.DayPageParser
import com.example.ishnkschedule.widget.WidgetRefresher
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Одна страница дня в пейджере: грузит расписание [ARG_DATE_ISO] и рисует список пар.
 * Стратегия — cache-first: сразу показываем кэш, затем (если он старше часа)
 * фоновая докачка с сайта. В фоне дополнительно качаем только завтрашний день —
 * для виджета. Больше никаких «±3 дня»: это лишняя нагрузка на сайт колледжа.
 */
class DayPageFragment : Fragment() {

    companion object {
        const val ARG_DATE_ISO = "date_iso"

        /**
         * Один общий пул на все страницы: параллельные загрузки не плодят потоки.
         * Замки по «группа|день» не дают качать один и тот же день дважды:
         * второй ожидающий поток затем прочитает уже свежий кэш.
         */
        private val executor = Executors.newFixedThreadPool(2)
        private val locks = ConcurrentHashMap<String, Any>()
    }

    private lateinit var lessonList: LinearLayout
    private lateinit var emptyView: TextView
    private lateinit var progress: ProgressBar
    private lateinit var scroll: ScrollView

    /** Последние отрисованные пары — для пересчёта статусов без сети. */
    private var lastLessons: List<Lesson>? = null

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
        scroll = view.findViewById(R.id.scroll)

        loadDateIso(requireArguments().getString(ARG_DATE_ISO) ?: return)
    }

    /** Возврат в приложение / на страницу — пересчитываем «идёт сейчас» и рамку. */
    override fun onResume() {
        super.onResume()
        refreshStatuses()
    }

    /** Дата этой страницы (ISO). */
    fun dateIso(): String? = arguments?.getString(ARG_DATE_ISO)

    /** Страница стала видимой: если её день ещё не качался — загружаем. */
    fun onShown() {
        val iso = dateIso() ?: return
        if (!isAdded || view == null) return
        loadDateIso(iso)
    }

    /** Видима ли именно эта страница (а не соседняя, заранее созданная пейджером). */
    private fun isCurrentPage(): Boolean {
        val iso = dateIso() ?: return false
        return (activity as? MainActivity)?.isCurrentDate(iso) == true
    }

    /**
     * Пересчитать статусы по уже загруженному списку, не трогая сеть.
     * Позицию прокрутки сохраняем, чтобы экран не прыгал раз в минуту.
     */
    fun refreshStatuses() {
        val lessons = lastLessons ?: return
        if (!isAdded || view == null) return
        val y = scroll.scrollY
        renderLessons(lessons)
        scroll.post { scroll.scrollTo(0, y) }
    }

    /** Cache-first загрузка [dateIso] + фоновая докачка (не чаще TTL) и завтра. */
    private fun loadDateIso(dateIso: String) {
        val appCtx = requireContext().applicationContext
        val cached = ScheduleCache.load(appCtx, dateIso)
        if (cached != null) {
            renderLessons(cached)
        } else {
            lessonList.removeAllViews()
            emptyView.visibility = View.GONE
            progress.visibility = View.VISIBLE
        }

        // Всё, что нужно фону, захватываем ДО старта потока: после отрыва фрагмента
        // requireContext() бросил бы исключение.
        val segment = AppPrefs.groupSegment(appCtx)
        val activity = activity ?: return

        // Сеть трогает только видимая страница. Соседние страницы ViewPager2
        // создаёт заранее — они показывают кэш и не создают лишних запросов.
        if (!isCurrentPage()) return

        executor.execute {
            // Сетевой цикл прошёл — можно дослать накопленную очередь обратной связи.
            var fetched = false
            // Загружаем с сайта только в окне 10:00–20:00; вне окна не ходим на сервер.
            val inWindow = AppPrefs.isWithinFetchWindow()

            // 1. Текущий (открытый) день — первым.
            if (!ScheduleCache.isFresh(appCtx, dateIso)) {
                if (inWindow) {
                    fetchAndSave(appCtx, segment, dateIso)?.let { lessons ->
                        fetched = true
                        activity.runOnUiThread {
                            if (!isAdded || view == null) return@runOnUiThread
                            renderLessons(lessons)
                            WidgetRefresher.refreshAll(appCtx)
                            if (dateIso == ScheduleCache.todayIso()) {
                                AlarmScheduler.rescheduleForToday(appCtx)
                            }
                        }
                    } ?: activity.runOnUiThread {
                        if (!isAdded || view == null) return@runOnUiThread
                        if (cached == null) {
                            progress.visibility = View.GONE
                            lessonList.removeAllViews()
                            emptyView.text = getString(R.string.load_error)
                            emptyView.visibility = View.VISIBLE
                        }
                    }
                } else if (cached == null) {
                    // Вне окна и без кэша — показываем сообщение вместо бесконечного спиннера.
                    activity.runOnUiThread {
                        progress.visibility = View.GONE
                        lessonList.removeAllViews()
                        emptyView.text = getString(R.string.load_error)
                        emptyView.visibility = View.VISIBLE
                    }
                }
            }

            // 2. Только завтра — для виджета. Прошлые и далёкие дни не трогаем.
            //    Предзагрузка завтра тоже только внутри окна загрузки.
            val tomorrow = ScheduleCache.plusOneDay(ScheduleCache.todayIso())
            if (inWindow && !ScheduleCache.isFresh(appCtx, tomorrow)) {
                if (fetchAndSave(appCtx, segment, tomorrow) != null) {
                    fetched = true
                    activity.runOnUiThread { WidgetRefresher.refreshAll(appCtx) }
                }
            }

            // 3. Сеть была живой — досылаем очередь обратной связи (если есть).
            if (fetched) FeedbackQueue.flush(appCtx)
        }
    }

    /** Скачать и сохранить день; null — если сеть/сайт не отдали страницу. */
    private fun fetchAndSave(appCtx: android.content.Context, segment: String, dateIso: String): List<Lesson>? {
        val key = "$segment|$dateIso"
        val lock = synchronized(locks) { locks.getOrPut(key) { Any() } }
        synchronized(lock) {
            // Пока ждали замок, день мог скачать другой поток — берём кэш.
            if (ScheduleCache.isFresh(appCtx, dateIso)) {
                return ScheduleCache.load(appCtx, dateIso)
            }
            val url = ScheduleFetcher.buildUrl(segment, dateIso)
            val html = ScheduleFetcher.fetchHtml(url) ?: return null
            val lessons = DayPageParser.parse(html)
            // Парсер дату дня не знает — проставляем её сами. Без этого затемнение
            // прошлых дней срабатывало только для загрузок из кэша (save кладёт
            // дату в хранилище, но объект, вернувшийся в UI, оставался с date=0).
            val dayYmd = dateIso.replace("-", "").toInt()
            val stamped = lessons.map { it.copy(date = dayYmd) }
            ScheduleCache.save(appCtx, dateIso, stamped)
            return stamped
        }
    }

    /**
     * Рендерит список пар. Вызывается только с главного потока.
     * Полное название предмета включается будущей настройкой (AppPrefs.useFullSubject).
     */
    private fun renderLessons(lessons: List<Lesson>) {
        if (!isAdded || view == null) return
        lastLessons = lessons
        progress.visibility = View.GONE

        val nowMin = ScheduleCache.currentMinuteOfDay()
        val ownSubgroup = AppPrefs.ownSubgroup(requireContext())
        val useFullSubject = AppPrefs.useFullSubject(requireContext())
        // Настройки карточек: что показывать в строке пары и подгруппах.
        val showTime = AppPrefs.cardTime(requireContext())
        val showPairNo = AppPrefs.cardPairNo(requireContext())
        val showRoom = AppPrefs.cardRoom(requireContext())
        val showTeacher = AppPrefs.cardTeacher(requireContext())
        val showBreaks = AppPrefs.cardBreaks(requireContext())
        val nameFormat = AppPrefs.nameFormat(requireContext())
        val pairFormat = AppPrefs.pairNumberFormat(requireContext())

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
            bindRow(row, lesson, ownSubgroup, useFullSubject, showTime, showPairNo,
                showRoom, showTeacher, nameFormat, pairFormat, nowMin, todayYmd, index == nextPairIndex)
            lessonList.addView(row)

            // Перемена рисуется строго ПОСЛЕ пары, к которой привязан breakAfterMin.
            // Сайт отдаёт «перемена N мин» в карточке КАЖДОЙ пары, включая последнюю
            // за день — плашка после последней пары лишняя, поэтому режем по позиции.
            // Если перемены выключены настройкой — не рисуем вообще ничего.
            val gapMin = lesson.breakAfterMin ?: 0
            if (showBreaks && gapMin > 0 && index < sorted.lastIndex) {
                val plate = layoutInflater.inflate(R.layout.item_break, lessonList, false)
                plate.findViewById<TextView>(R.id.break_text).text =
                    getString(R.string.break_plate, gapMin)
                lessonList.addView(plate)
            }
        }
    }

    /** Заполняет одну карточку пары [R.layout.item_lesson]. */
    private fun bindRow(
        row: View,
        lesson: Lesson,
        ownSubgroup: Int,
        useFullSubject: Boolean,
        showTime: Boolean,
        showPairNo: Boolean,
        showRoom: Boolean,
        showTeacher: Boolean,
        nameFormat: Int,
        pairFormat: Int,
        nowMin: Int,
        todayYmd: Int,
        isNextPair: Boolean
    ) {
        val timeView = row.findViewById<TextView>(R.id.lesson_time)
        val pairView = row.findViewById<TextView>(R.id.lesson_pair)
        val subjectView = row.findViewById<TextView>(R.id.lesson_subject)
        val topicView = row.findViewById<TextView>(R.id.lesson_topic)
        val subGroupContainer = row.findViewById<LinearLayout>(R.id.lesson_subgroups)
        val statusView = row.findViewById<TextView>(R.id.lesson_status)

        // Время пары с указанием конца: «08:30 – 09:50». Полностью скрыто при отключении.
        timeView.text = "${minutesToHHmm(lesson.startTimeMin)} – ${minutesToHHmm(lesson.endTimeMin)}"
        timeView.visibility = if (showTime) View.VISIBLE else View.GONE

        // Номер пары по выбранному формату; «II пара · 2» остаётся только для формата 0.
        pairView.text = when (pairFormat) {
            1 -> getString(R.string.pair_label_number, lesson.pairNumber.toString())
            2 -> getString(R.string.pair_label_both_kind, lesson.pairNumber, romanPairNumber(lesson.pairNumber))
            else -> getString(R.string.pair_label_number, romanPairNumber(lesson.pairNumber))
        }
        pairView.visibility = if (showPairNo) View.VISIBLE else View.GONE

        subjectView.text = lesson.displaySubject(useFullSubject)
        topicView.text = lesson.topic
        topicView.visibility = if (lesson.topic.isBlank()) View.GONE else View.VISIBLE

        val accent = ContextCompat.getColor(requireContext(), R.color.accent)
        val dim = ContextCompat.getColor(requireContext(), R.color.text_dim)
        val ownSubgroupBg = ContextCompat.getColor(requireContext(), R.color.own_subgroup_bg)

        // Сбрасываем возможную подсветку от прошлого пересчёта.
        row.background = ContextCompat.getDrawable(requireContext(), R.drawable.bg_card)
        row.alpha = 1f
        statusView.text = ""
        statusView.setBackgroundColor(0)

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
                    row.background = ContextCompat.getDrawable(requireContext(), R.drawable.bg_card_highlight)
                }
            }
        }

        // Если в паре есть только чужая подгруппа (и она не общая) — приглушённое начертание.
        val belongsToMe = lesson.hasOwnSubgroup(ownSubgroup) || lesson.subgroups.any { it.common }
        if (!belongsToMe && st != LessonStatus.PAST) {
            subjectView.setTextColor(dim)
            topicView.setTextColor(dim)
        }

        // Строки подгрупп: у общей пары префикс «Все вместе» не нужен — только
        // преподаватель и аудитория (как обычные строки «Подгр. N» без номера).
        for (sg in lesson.subgroups.sortedBy { it.number }) {
            val sgParts = buildList {
                if (!sg.common) add(getString(R.string.subgroup_label, sg.number))
                if (showTeacher && sg.teacher.isNotBlank())
                    add(formatTeacherName(sg.teacher, nameFormat))
                if (showRoom && sg.room.isNotBlank())
                    add(getString(R.string.room_label, sg.room))
            }.joinToString(" · ")
            if (sgParts.isBlank()) continue // строка без содержимого — не рисуем

            val sgRow = layoutInflater.inflate(R.layout.item_subgroup, subGroupContainer, false)
            val sgText = sgRow.findViewById<TextView>(R.id.subgroup_text)
            sgText.text = sgParts

            sgText.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_dim))
            sgRow.setBackgroundColor(0)

            if (!sg.common && sg.number == ownSubgroup) {
                sgText.setTextColor(accent)
                sgRow.setBackgroundColor(ownSubgroupBg)
            }

            subGroupContainer.addView(sgRow)
        }
    }
}
