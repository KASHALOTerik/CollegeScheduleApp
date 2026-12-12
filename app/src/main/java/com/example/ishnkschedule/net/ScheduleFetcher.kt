package com.example.ishnkschedule.net

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Загружает HTML-страницу расписания сайта ishnk.ru.
 * Сайт отдаёт корректную неделю под любой датой — никаких ручных
 * расчётов чётности недель в приложении нет.
 */
object ScheduleFetcher {

    private const val TAG = "ISHNK_NET"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** URL вида http://ishnk.ru/2025/site/schedule/group/550/2026-12-09 */
    fun buildUrl(groupSegment: String, dateIso: String): String =
        "http://ishnk.ru/2025/site/schedule/group/$groupSegment/$dateIso"

    /** Возвращает HTML строку или null при сетевой ошибке. */
    fun fetchHtml(url: String): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "IshnkSchedule/1.0 (Android)")
                .build()
            client.newCall(request).execute().use { response ->
                Log.i(TAG, "HTTP ${response.code} <- $url")
                if (!response.isSuccessful) return null
                response.body?.string()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка загрузки $url: ${e.javaClass.simpleName}: ${e.message}", e)
            null
        }
    }
}