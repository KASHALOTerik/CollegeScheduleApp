package com.example.ishnkschedule.net

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Отправка сообщений обратной связи в Telegram-бот.
 *
 * Токен и chat_id зашиты прямо в коде (репозиторий публичный — риск принят).
 * Сеть может отсутствовать: тогда сообщение копится в FeedbackQueue и
 * досылается при следующем успешном загружении расписания.
 */
object FeedbackSender {

    // Данные бота @BotFather и чат для отзывов. Токен зашит в публичном коде — риск принят.
    private const val TOKEN = "9245265837:AAEypAJ_wjM5X3gkqHNbh54SgSVO6znuRWs"
    private const val CHAT_ID = "8605248832"

    /**
     * Адрес получателя для mailto-фолбэка, когда Telegram недоступен (без VPN).
     * Выбран mail.ru: внутри РФ он принимает письма с мобильных сетей надёжнее Gmail.
     */
    private const val EMAIL = "valeeverikink@mail.ru"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** Токен задан? Пока пуст — отправка выключена. */
    fun isConfigured(): Boolean = TOKEN.isNotBlank() && CHAT_ID.isNotBlank()

    /**
     * Отправляет текст в Telegram. Возвращает true при успехе, false —
     * при любой ошибке (нет сети, таймаут, не настроен бот). Бросать не бросаем:
     * вызывающий код сам решает, что делать с сообщением (очередь/mailto).
     */
    fun send(context: Context, text: String): Boolean {
        if (!isConfigured()) return false
        return try {
            val body = JSONObject()
                .put("chat_id", CHAT_ID)
                .put("text", buildMessage(context, text))
                .toString()
            val request = Request.Builder()
                .url("https://api.telegram.org/bot$TOKEN/sendMessage")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(request).execute().use { resp ->
                resp.isSuccessful
            }
        } catch (e: Exception) {
            false
        }
    }

    /** Текст сообщения + подпись с контекстом для отладки. */
    private fun buildMessage(context: Context, text: String): String {
        val version = try {
            context.packageManager.getPackageInfo(
                context.packageName, 0).versionName ?: "?"
        } catch (e: Exception) { "?" }
        val device = "${Build.MANUFACTURER} ${Build.MODEL}"
        return "$text\n\n[ИШНК $version · Android ${Build.VERSION.RELEASE} · $device]"
    }

    /** Тема письма для mailto-фолбэка, когда Telegram недоступен. */
    fun mailSubject(context: Context): String {
        val version = try {
            context.packageManager.getPackageInfo(
                context.packageName, 0).versionName ?: "?"
        } catch (e: Exception) { "?" }
        return "[ИШНК $version] Обратная связь"
    }

    /**
     * Intent для почтового клиента (mailto), когда Telegram недоступен.
     * Возвращает null, если EMAIL не задан — тогда вызывающий код молча
     * оставляет сообщение в очереди. Вызывать из фонового потока.
     */
    fun mailIntent(context: Context, text: String): Intent? {
        if (EMAIL.isBlank()) return null
        return Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            putExtra(Intent.EXTRA_EMAIL, arrayOf(EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, mailSubject(context))
            putExtra(Intent.EXTRA_TEXT, "$text\n\n${contextInfo(context)}")
        }
    }

    /** Контекст-подпись в plain-text виде: версия, Android, устройство. */
    private fun contextInfo(context: Context): String =
        "ИШНК ${versionName(context)} · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}"

    private fun versionName(context: Context): String = try {
        context.packageManager.getPackageInfo(
            context.packageName, 0).versionName ?: "?"
    } catch (e: Exception) { "?" }
}