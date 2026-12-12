package com.example.ishnkschedule.parse

import com.example.ishnkschedule.model.Lesson
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.select.Elements

/**
 * Разбирает HTML-страницу расписания ishnk.ru в список пар.
 *
 * Правила (выверены наsamples 2026-12-08/09/10):
 * - Берём ТОЛЬКО секцию после header3 «Расписание занятий группы…»,
 *   до следующего header3 («Расписание экзаменов», «График учебного процесса…» и т.п.).
 * - Карточки пар: div.card.myCard с card-header, содержащим
 *   <span class="h3">I|II|III|IV|V</span> пара. Экзаменационные карточки
 *   (card-header text-center … без «N пара») отсеиваются автоматически.
 * - Время: span.pl-2.h4 вида 08<sup>30</sup> - 09<sup>50</sup>.
 * - Перемена: span.pl-1 внутри card-header той же карточки пары вида
 *   «перемена 10 мин» (бывают 10|15|30). Относится К ЭТОЙ паре — это пауза,
 *   следующая сразу за её окончанием. ВАЖНО: span.pl-1 есть у ВСЕХ карточек,
 *   включая последнюю пару дня (проверено на 12.07/12.08–12.13) — лишняя плашка
 *   после конца дня отрезается в UI по позиции, а не парсером. Берём строго из
 *   card-header карточки пары (в других таблицах страницы есть td.pl-1 — туда
 *   не попадём: селектор scoped по card).
 * - Подгруппы: div.card-body > div.d-flex.flex-column[.subGroup1|subGroup2];
 *   обёртка БЕЗ класса subGroupN = общая пара (page_2026-12-10, среда/четверг —
 *   общий день без подгрупп).
 * - Предмет: div.px-3.py-1.h5 → <b> (desktop) либо title= у d-md-none дива.
 *   Пустые слоты вида «~..............» / «..........» отбрасываются.
 * - Преподаватель (три фолбэка, см. extractTeacher): desktop .changesPair →
 *   desktop без changesPair → мобильный span.Staff[title].
 * - Аудитория: span со словами «ауд.XXX».
 */
object DayPageParser {

    private val ROMAN = mapOf("I" to 1, "II" to 2, "III" to 3, "IV" to 4, "V" to 5)

    /** Пустой слот: точки/тильда без букв. */
    private fun isPlaceholder(s: String): Boolean =
        s.isBlank() || s.all { it == '.' || it == '~' || it == '-' }

    fun parse(html: String): List<Lesson> {
        val doc = Jsoup.parse(html)

        // 1. Найти начало секции расписания группы.
        var sectionHeader: Element? = null
        for (h in doc.select("div.header3")) {
            if (h.text().trim().startsWith("Расписание занятий")) {
                sectionHeader = h
                break
            }
        }
        if (sectionHeader == null) return emptyList()

        // 2. Собрать карточки пары из секции до следующего header3.
        val cards = Elements()
        var node = sectionHeader.nextSibling()
        while (node != null) {
            if (node is Element && node.className().contains("header3")) break // конец секции
            if (node is Element && node.className().contains("myCard") && node.tagName() == "div") {
                cards.add(node)
            }
            node = node.nextSibling()
        }
        // Запасной путь: если обёртка иная — сканируем весь документ по признаку «N пара».
        val pairCards = if (cards.isEmpty()) {
            doc.select("div.card.myCard")
        } else {
            cards
        }

        val lessons = mutableListOf<Lesson>()
        for (card in pairCards) {
            val lesson = parsePairCard(card) ?: continue
            lessons.add(lesson)
        }
        lessons.sortBy { it.pairNumber }
        return lessons
    }

    private fun parsePairCard(card: Element): Lesson? {
        val header = card.selectFirst("div.card-header") ?: return null

        // Номер пары
        val romanSpan = header.selectFirst("span.h3") ?: return null
        val pairNumber = ROMAN[romanSpan.text().trim().uppercase()] ?: return null

        // Время: собираем текст+sup подряд → "0830 - 0950"
        val timeSpan = header.selectFirst("span.pl-2.h4") ?: return null
        val rawTime = StringBuilder()
        for (n in timeSpan.childNodes()) {
            when (n) {
                is TextNode -> rawTime.append(n.text())
                is Element -> rawTime.append(n.text()) // sup с минутами
            }
        }
        // Ожидаем «0830 - 0950» (минуты идут сразу после часов).
        val tm = Regex("(\\d{1,2})(\\d{2})?\\s*[-–]\\s*(\\d{1,2})(\\d{2})?")
            .find(rawTime.toString()) ?: return null
        val startMin = tm.groupValues[1].toInt() * 60 +
            (tm.groupValues[2].ifEmpty { "0" }).padStart(2, '0').take(2).toInt()
        val endMin = tm.groupValues[3].toInt() * 60 +
            (tm.groupValues[4].ifEmpty { "0" }).padStart(2, '0').take(2).toInt()

        // Перемена ПОСЛЕ этой пары: span.pl-1 «перемена N мин» в card-header.
        // Scoped строго по заголовку карточки пары (td.pl-1 есть и в других
        // таблицах страницы, но parsePairCard вызывается только для карточек
        // пар с «N пара»). Текст обязан быть «перемена N мин», длительность —
        // только одна из 10|15|30, иначе null. span.pl-1 присутствует у всех
        // карточек (в т.ч. последней пары дня) — лишняя плашка после конца дня
        // отрезается в UI по позиции (MainActivity.renderLessons).
        val breakAfterMin = header.selectFirst("span.pl-1")
            ?.text()?.trim()
            ?.let { t -> Regex("перемена\\s+(\\d+)\\s*мин").find(t)?.groupValues?.get(1) }
            ?.toIntOrNull()
            ?.takeIf { it == 10 || it == 15 || it == 30 }

        // Обёртки подгрупп в card-body
        val body = card.selectFirst("div.card-body") ?: return null
        val subgroups = mutableListOf<com.example.ishnkschedule.model.SubgroupLesson>()
        var lessonSubject: String? = null

        for (wrap in body.select("> div.d-flex.flex-column")) {
            val classes = wrap.className()
            val sgNum = when {
                classes.contains("subGroup1") -> 1
                classes.contains("subGroup2") -> 2
                else -> 0 // общая пара (page_2026-12-10)
            }

            // Предмет: строка div.px-3.py-1.h5 внутри обёртки.
            // ВАЖНО: не «div.px-3» — это захватит служебную строку
            // d-flex ... font-italic px-3 pt-1 (преп/ауд), она идёт первой.
            val subjectRow = wrap.selectFirst("div.px-3.py-1.h5") ?: continue
            var subject = subjectRow.selectFirst("b")?.text()?.trim() ?: ""
            if (subject.isEmpty()) {
                subject = subjectRow.selectFirst("[title]")?.attr("title")?.trim() ?: ""
            }
            // Тема занятия (small), если есть и не «точки»
            val topicSmall = subjectRow.selectFirst("small")?.text()?.trim().orEmpty()
            if (isPlaceholder(topicSmall)) { /* тема пуста */ }

            if (isPlaceholder(subject) && sgNum == 0) continue // пустая карточка целиком
            if (sgNum > 0 && isPlaceholder(subject)) continue  // пустой слот подгруппы

            val teacher = extractTeacher(wrap)
            val room = extractRoom(wrap)

            if (lessonSubject == null) lessonSubject = subject

            subgroups.add(
                com.example.ishnkschedule.model.SubgroupLesson(
                    number = sgNum, // 0 для общей пары — НЕ перенумеровываем в 1,
                                     // чтобы общая пара не путалась с реальной подгруппой 1
                    teacher = teacher,
                    room = room,
                    common = sgNum == 0
                )
            )
        }

        if (lessonSubject == null && subgroups.isEmpty()) return null // пустая карточка пары

        return Lesson(
            pairNumber = pairNumber,
            startTimeMin = startMin,
            endTimeMin = endMin,
            subject = lessonSubject ?: "",
            subgroups = subgroups,
            breakAfterMin = breakAfterMin
        )
    }

    /**
     * ФИО преподавателя. На разных днях сайт отдаёт разные варианты разметки,
     * поэтому три последовательных фолбэка (всё в пределах обёртки подгруппы):
     * 1) desktop со span.changesPair: «преп.<span class="h5">ФИО</span>»;
     * 2) desktop БЕЗ changesPair (тот же класс d-none.d-md-block, но без него);
     * 3) мобильный вариант <span class="Staff" title="Полное ФИО">Фамилия&nbsp;И.О.</span>
     *    — полное имя берём из атрибута title.
     */
    private fun extractTeacher(wrap: Element): String {
        // 1) + 2) desktop-вариант «преп.<span class="h5">…</span>» (с changesPair или без)
        val span = wrap.selectFirst("div.d-flex > span.d-none.d-md-block.changesPair")
            ?: wrap.selectFirst("span.d-none.d-md-block.changesPair")
            ?: wrap.selectFirst("div.d-flex > span.d-none.d-md-block")
            ?: wrap.selectFirst("span.d-none.d-md-block")
        if (span != null) {
            var t = span.text().trim()
            if (t.startsWith("преп.")) t = t.removePrefix("преп.").trim()
            val n = normalizeWhitespace(t)
            if (n.isNotEmpty()) return n
        }

        // 3) мобильный Staff с полным ФИО в title
        wrap.selectFirst("span.Staff[title]")?.let { staff ->
            val n = normalizeWhitespace(staff.attr("title"))
            if (n.isNotEmpty()) return n
        }
        return ""
    }

    private fun normalizeWhitespace(s: String): String = s.replace(Regex("\\s+"), " ").trim()

    /** Аудитория из span «ауд.XXX». */
    private fun extractRoom(wrap: Element): String {
        for (span in wrap.select("span")) {
            val t = span.text().trim()
            if (t.startsWith("ауд.")) {
                return t.removePrefix("ауд.").replace(Regex("\\s+"), "").uppercase()
            }
        }
        return ""
    }
}