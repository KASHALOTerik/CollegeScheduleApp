package com.example.ishnkschedule.net

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Очередь сообщений обратной связи, когда Telegram недоступен (нет сети).
 *
 * Хранится в SharedPreferences как JSON-массив записей {"t": время, "m": текст},
 * максимум [MAX_ITEMS] штук — при переполнении вытесняются самые старые.
 * Отправка выполняется только из фонового потока ( executor загрузки
 * расписания / виджет-поллер ) — на основном потоке сеть трогать нельзя.
 */
object FeedbackQueue {

    private const val PREFS = "feedback_queue"
    private const val KEY = "queue"
    private const val MAX_ITEMS = 50

    /** Добавить сообщение в конец очереди (главный поток). */
    fun enqueue(context: Context, text: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = parse(prefs.getString(KEY, null))
        arr.put(JSONObject().put("t", System.currentTimeMillis()).put("m", text))
        // Лимит: выкидываем самые старые.
        while (arr.length() > MAX_ITEMS) {
            arr.remove(0)
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    /**
     * Попробовать отправить всё из очереди подряд, с самого старого.
     * При первой неудаче останавливаемся и оставляем остаток — порядок сохраняем.
     * Вызывать только из фонового потока. Возвращает число успешно отправленных.
     */
    fun flush(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = parse(prefs.getString(KEY, null))
        if (arr.length() == 0) return 0

        var sent = 0
        var i = 0
        while (i < arr.length()) {
            val text = arr.optJSONObject(i)?.optString("m", "") ?: ""
            if (text.isNotEmpty() && FeedbackSender.send(context, text)) {
                sent++
            } else {
                break
            }
            i++
        }

        // Перезаписываем очередь без отправленных записей.
        val remaining = JSONArray()
        for (j in i until arr.length()) {
            remaining.put(arr.get(j))
        }
        if (remaining.length() == 0) {
            prefs.edit().remove(KEY).apply()
        } else {
            prefs.edit().putString(KEY, remaining.toString()).apply()
        }
        return sent
    }

    /** Сколько сообщений ждёт отправки. */
    fun pendingCount(context: Context): Int =
        parse(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)).length()

    private fun parse(raw: String?): JSONArray {
        if (raw == null) return JSONArray()
        return try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
    }
}