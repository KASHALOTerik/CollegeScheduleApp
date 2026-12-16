package com.example.ishnkschedule.net

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Проверка новой версии приложения: читает update.json из корня репозитория
 * на GitHub и сравнивает его versionCode с установленным.
 * Скачивание и установка APK — отдельный шаг (релизы на GitHub).
 */
object UpdateChecker {

    private const val TAG = "ISHNK_UPDATE"

    /** Файл с информацией о последнем релизе в корне репозитория на GitHub. */
    private const val UPDATE_JSON_URL =
        "https://raw.githubusercontent.com/KASHALOTerik/CollegeScheduleApp/main/update.json"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Свежий релиз из update.json. */
    data class RemoteUpdate(
        val versionCode: Int,
        val versionName: String,
        val changelog: String,
        /** Прямая ссылка на APK (поле download_url). Пустая, если файла нет. */
        val downloadUrl: String = ""
    )

    /**
     * Блокирующий запрос update.json — вызывать из фонового потока.
     * Возвращает null, если файла нет (релиз ещё не опубликован) или связи нет.
     */
    fun fetchLatest(): RemoteUpdate? = try {
        val request = Request.Builder()
            .url(UPDATE_JSON_URL)
            .header("User-Agent", "IshnkSchedule/1.0 (Android)")
            .build()
        client.newCall(request).execute().use { response ->
            Log.i(TAG, "HTTP ${response.code} <- $UPDATE_JSON_URL")
            if (!response.isSuccessful) return null
            val json = JSONObject(response.body?.string() ?: return null)
            RemoteUpdate(
                versionCode = json.optInt("version_code", 0),
                versionName = json.optString("version_name", ""),
                changelog = json.optString("changelog", ""),
                downloadUrl = json.optString("download_url", "").trim()
            )
        }
    } catch (e: Exception) {
        Log.e(TAG, "Ошибка загрузки update.json: ${e.javaClass.simpleName}: ${e.message}", e)
        null
    }

    /** true, если установленная версия не старее свежей. */
    fun isUpToDate(remote: RemoteUpdate?, installedVersionCode: Int): Boolean =
        remote != null && remote.versionCode <= installedVersionCode
}