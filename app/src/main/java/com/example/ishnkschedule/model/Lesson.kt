package com.example.ishnkschedule.model

/**
 * Пара в один день. Может содержать несколько подгрупп (или быть общей).
 */
data class Lesson(
    val pairNumber: Int,                 // I..V -> 1..5
    val startTimeMin: Int,               // минуты от 00:00 (например 8*60+30)
    val endTimeMin: Int,
    val subject: String,                 // короткое название («Физ-ра»)
    /** Полное название предмета («Физическая культура»); заготовка для будущей настройки. */
    val subjectFull: String = "",
    val topic: String = "",              // тема занятия, может быть пустым
    val subgroups: List<SubgroupLesson> = emptyList(),
    /** Календарная дата пары YYYYMMDD (0 — неизвестна; проставляется из кэша). */
    val date: Int = 0,
    /** Длительность перемены ПОСЛЕ этой пары в минутах (null — перемены нет). */
    val breakAfterMin: Int? = null
)

/**
 * Подгруппа внутри пары.
 * - common=true — пара общая для всех подгрупп (на странице нет обёрток
 *   subGroupN; см. page_2026-12-10). Тогда number=0 и UI рисует её иначе,
 *   чем обычные подгруппы.
 */
data class SubgroupLesson(
    val number: Int,                     // 1 или 2 (0 — общая пара)
    val teacher: String = "",
    val room: String = "",
    val common: Boolean = false
)

/** Есть ли в паре своя подгруппа (с номером ownSubgroup). */
fun Lesson.hasOwnSubgroup(ownSubgroup: Int): Boolean =
    subgroups.any { !it.common && it.number == ownSubgroup }

/** Пара полезна пользователю: непустая и общая либо его подгруппа. */
fun Lesson.isRelevantFor(ownSubgroup: Int): Boolean =
    subject.isNotBlank() && subgroups.any { it.common || it.number == ownSubgroup }

/** Статус пары относительно текущего времени. */
enum class LessonStatus { PAST, CURRENT, FUTURE }

fun Lesson.status(nowMin: Int): LessonStatus = when {
    nowMin >= endTimeMin -> LessonStatus.PAST
    nowMin >= startTimeMin -> LessonStatus.CURRENT
    else -> LessonStatus.FUTURE
}

/** Короткое или полное название предмета — по будущей настройке. */
fun Lesson.displaySubject(useFull: Boolean): String =
    if (useFull && subjectFull.isNotBlank()) subjectFull else subject

/** Номер пары римскими цифрами (I..VI), дальше — арабскими. */
fun romanPairNumber(n: Int): String = when (n) {
    1 -> "I"; 2 -> "II"; 3 -> "III"; 4 -> "IV"; 5 -> "V"; 6 -> "VI"
    else -> n.toString()
}

/** Формат 08:30 из минут. */
fun minutesToHHmm(mins: Int): String = "%02d:%02d".format(mins / 60, mins % 60)