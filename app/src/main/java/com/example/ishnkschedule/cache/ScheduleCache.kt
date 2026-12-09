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
 * Ключи вида «day_2026-12-09». Виджет читает ТОЛЬКО отсюда,
 * чтобы не будить сеть каждый тик.
 */
object ScheduleCache {

    private const val FILE = "ishnk_cache"

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // ---------- сохранение / загрузка ----------

    fun save(context: Context, dateIso: String, lessons: List<Lesson>) {
        val arr = JSONArray()
        for (l in lessons) {
            val o = JSONObject().apply {
                put("p", l.pairNumber)
                put("st", l.startTimeMin)
                put("en", l.endTimeMin)
                put("s", l.subject)
                put("t", l.topic)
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
        prefs(context).edit().putString(key(dateIso), arr.toString()).apply()
    }

    fun has(context: Context, dateIso: String): Boolean =
        prefs(context).contains(key(dateIso)) &&
            !prefs(context).getString(key(dateIso), null).isNullOrBlank()

    /** null — если запись отсутствует или повреждена. */
    fun load(context: Context, dateIso: String): List<Lesson>? {
        val json = prefs(context).getString(key(dateIso), null) ?: return null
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
                        topic = o.optString("t", ""),
                        subgroups = subgroups
                    )
                )
            }
            list.sortedBy { it.pairNumber }
        } catch (e: Exception) {
            // повреждённый кэш — вычищаем и просим перезагрузку
            prefs(context).edit().remove(key(dateIso)).apply()
            null
        }
    }

    private fun key(dateIso: String) = "day_$dateIso"

    // ---------- даты (minSdk 21, поэтому Calendar, не java.time) ----------

    fun todayIso(): String {
        val c = Calendar.getInstance()
        return "%04d-%02d-%02d".format(
            Locale.US, c.get(Calendar.YEAR),
            c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    /** Следующий календарный день к ISO-дате. */
    fun plusOneDay(dateIso: String): String {
        val c = parseDateIso(dateIso) ?: return dateIso
        c.add(Calendar.DAY_OF_MONTH, 1)
        return "%04d-%02d-%02d".format(
            Locale.US, c.get(Calendar.YEAR),
            c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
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

    fun currentMinuteOfDay(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }
}