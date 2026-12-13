package com.example.ishnkschedule.cache

import android.content.Context
import com.example.ishnkschedule.model.Lesson
import com.example.ishnkschedule.model.SubgroupLesson
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/**
 * Офлайн-кэш расписания: JSON на дату в SharedPreferences.
 * Ключи вида «day_2026-12-09»; рядом лежит «fetch_2026-12-09» — время
 * последней успешной загрузки (мс), чтобы не дёргать сеть чаще TTL.
 * Виджет читает ТОЛЬКО отсюда, чтобы не будить сеть каждый тик.
 */
object ScheduleCache {

    private const val FILE = "ishnk_cache"
    private const val KEY_DAY_PREFIX = "day_"
    private const val KEY_FETCH_PREFIX = "fetch_"

    /** Насколько свежими считать данные, прежде чем снова идти в сеть.
     *  Раз в час — чтобы не создавать лишнюю нагрузку на сайт колледжа. */
    const val FETCH_TTL_MINUTES = 60L

    /** Сколько дней хранить в кэше. */
    private const val KEEP_DAYS = 60

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // ---------- сохранение / загрузка ----------

    fun save(context: Context, dateIso: String, lessons: List<Lesson>) {
        // Дата дня в формате YYYYMMDD — пишем её в каждой записи как «dateIso».
        val dayInt = dayIntOf(dateIso)
        val arr = JSONArray()
        for (l in lessons) {
            val o = JSONObject().apply {
                put("p", l.pairNumber)
                put("st", l.startTimeMin)
                put("en", l.endTimeMin)
                put("s", l.subject)
                put("sf", l.subjectFull)
                put("t", l.topic)
                // Новая схема перемены: «ba» — длительность перемены ПОСЛЕ пары,
                // null → ключ просто не пишем. При overwrite старого кэша дня
                // весь JSON заменяется целиком (putString поверх old), поэтому
                // устаревшие «dateIso»/«ba» сами исчезают вместе со старым значением.
                if (l.breakAfterMin != null) put("ba", l.breakAfterMin)
                put("dateIso", if (l.date > 0) l.date else dayInt)
                val sg = JSONArray()
                for (g in l.subgroups) {
                    sg.put(JSONObject().apply {
                        put("n", g.number)
                        put("te", g.teacher)
                        put("r", g.room)
                        put("c", g.common)
                    })
                }
                put("sg", sg)
            }
            arr.put(o)
        }
        prefs(context).edit()
            .putString(key(dateIso), arr.toString())
            .putLong(fetchKey(dateIso), System.currentTimeMillis())
            .apply()
    }

    fun has(context: Context, dateIso: String): Boolean =
        prefs(context).contains(key(dateIso)) &&
            !prefs(context).getString(key(dateIso), null).isNullOrBlank()

    /** Время последней успешной загрузки дня (0 — неизвестно/старый кэш). */
    fun lastFetch(context: Context, dateIso: String): Long =
        prefs(context).getLong(fetchKey(dateIso), 0L)

    /** Данные моложе [FETCH_TTL_MINUTES] — сеть не нужна. */
    fun isFresh(context: Context, dateIso: String): Boolean {
        val saved = lastFetch(context, dateIso)
        if (saved <= 0L) return false
        return System.currentTimeMillis() - saved < FETCH_TTL_MINUTES * 60_000L
    }

    /** null — если запись отсутствует или повреждена. */
    fun load(context: Context, dateIso: String): List<Lesson>? {
        val json = prefs(context).getString(key(dateIso), null) ?: return null
        val dayInt = dayIntOf(dateIso) // YYYYMMDD этого дня — дата каждой пары
        return try {
            val arr = JSONArray(json)
            val list = mutableListOf<Lesson>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val sgArr = o.optJSONArray("sg") ?: JSONArray()
                val subgroups = mutableListOf<SubgroupLesson>()
                for (j in 0 until sgArr.length()) {
                    val g = sgArr.getJSONObject(j)
                    subgroups.add(
                        SubgroupLesson(
                            number = g.getInt("n"),
                            teacher = g.optString("te", ""),
                            room = g.optString("r", ""),
                            common = g.optBoolean("c", false)
                        )
                    )
                }
                list.add(
                    Lesson(
                        pairNumber = o.getInt("p"),
                        startTimeMin = o.getInt("st"),
                        endTimeMin = o.getInt("en"),
                        subject = o.optString("s", ""),
                        subjectFull = o.optString("sf", ""),
                        topic = o.optString("t", ""),
                        subgroups = subgroups,
                        // date: сначала из записи, иначе — из ключа дня (YYYYMMDD),
                        // чтобы UI мог сравнить дату пары с сегодняшним днём.
                        date = o.optInt("dateIso", dayInt),
                        // ba отсутствующий / null → перемены нет
                        breakAfterMin = if (o.has("ba")) o.getInt("ba") else null
                    )
                )
            }
            list.sortedBy { it.pairNumber }
        } catch (e: Exception) {
            // повреждённый кэш — вычищаем и просим перезагрузку
            prefs(context).edit().remove(key(dateIso)).remove(fetchKey(dateIso)).apply()
            null
        }
    }

    /**
     * Удаляет дни старше [KEEP_DAYS] (и их отметки времени).
     * Вызывается при старте приложения, чтобы SharedPreferences не пух без границ.
     */
    fun pruneOld(context: Context) {
        val p = prefs(context)
        val threshold = parseDateIso(todayIso()) ?: return
        threshold.add(Calendar.DAY_OF_MONTH, -KEEP_DAYS)
        val editor = p.edit()
        var changed = false
        for (k in p.all.keys) {
            if (!k.startsWith(KEY_DAY_PREFIX) && !k.startsWith(KEY_FETCH_PREFIX)) continue
            val iso = k.removePrefix(KEY_DAY_PREFIX).removePrefix(KEY_FETCH_PREFIX)
            val day = parseDateIso(iso) ?: continue
            if (day.before(threshold)) {
                editor.remove(k)
                changed = true
            }
        }
        if (changed) editor.apply()
    }

    private fun key(dateIso: String) = "$KEY_DAY_PREFIX$dateIso"

    private fun fetchKey(dateIso: String) = "$KEY_FETCH_PREFIX$dateIso"

    // ---------- даты (minSdk 21, поэтому Calendar, не java.time) ----------

    fun todayIso(): String {
        val c = Calendar.getInstance()
        return isoOf(c)
    }

    fun isoOf(c: Calendar): String =
        "%04d-%02d-%02d".format(
            Locale.US, c.get(Calendar.YEAR),
            c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))

    /** Следующий календарный день к ISO-дате. */
    fun plusOneDay(dateIso: String): String {
        val c = parseDateIso(dateIso) ?: return dateIso
        c.add(Calendar.DAY_OF_MONTH, 1)
        return isoOf(c)
    }

    /** ISO-дата -> Calendar (ноль часов дня). */
    fun parseDateIso(dateIso: String): Calendar? {
        return try {
            val parts = dateIso.split("-")
            if (parts.size != 3) return null
            val c = Calendar.getInstance()
            c.set(Calendar.YEAR, parts[0].toInt())
            c.set(Calendar.MONTH, parts[1].toInt() - 1)
            c.set(Calendar.DAY_OF_MONTH, parts[2].toInt())
            c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
            c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
            c
        } catch (e: Exception) {
            null
        }
    }

    /** «2026-12-09» → Int YYYYMMDD (20261209); дата не распознана → 0. */
    private fun dayIntOf(dateIso: String): Int {
        val c = parseDateIso(dateIso) ?: return 0
        return c.get(Calendar.YEAR) * 10000 +
            (c.get(Calendar.MONTH) + 1) * 100 +
            c.get(Calendar.DAY_OF_MONTH)
    }

    fun currentMinuteOfDay(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }
}
