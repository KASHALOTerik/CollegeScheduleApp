package com.example.ishnkschedule.net

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Локальный журнал сообщений обратной связи, которые не ушли в Telegram.
 *
 * Записывается в текстовый файл вне приложения:
 * /storage/emulated/0/Android/data/com.example.ishnkschedule/files/feedback_outbox.txt
 * — доступен через USB-подключение к ПК и «Проводник» (включая «Показывать
 * скрытые файлы»). Если внешнего хранилища нет — падает во внутренний filesDir.
 *
 * Формат записи: заголовок с временем и контекстом, затем текст сообщения.
 */
object FeedbackLog {

    private const val FILE_NAME = "feedback_outbox.txt"
    private val DATE_FORMAT = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())

    /**
     * Дописать сообщение в конец журнала. Вызывать из фонового потока.
     * Возвращает абсолютный путь к файлу или null, если писать некуда.
     */
    fun append(context: Context, text: String): File? {
        return try {
            val file = logFile(context) ?: return null
            val header = "${DATE_FORMAT.format(Date())} · Android ${Build.VERSION.RELEASE} · " +
                    "${Build.MANUFACTURER} ${Build.MODEL}"
            val entry = "$header\n$text\n----------------------------------------\n"

            // Синхронно: файл маленький, запись дешёвая.
            if (!file.exists()) file.parentFile?.mkdirs()
            file.appendText(entry)
            file
        } catch (e: Exception) {
            null
        }
    }

    /** Путь к файлу журнала: внешнее хранилище, иначе внутреннее. */
    fun logFile(context: Context): File? {
        val external = context.getExternalFilesDir(null)
        if (external != null) return File(external, FILE_NAME)
        return File(context.filesDir, FILE_NAME)
    }

    /** Сколько записей в журнале; 0 если файла нет. */
    fun entryCount(context: Context): Int {
        val file = logFile(context) ?: return 0
        return try { if (file.exists()) file.readLines().count { it.startsWith("----") } else 0 } catch (e: Exception) { 0 }
    }

    /** Удалить журнал целиком; true, если файл удалён. */
    fun clear(context: Context): Boolean {
        val file = logFile(context) ?: return false
        return try { file.delete() } catch (e: Exception) { false }
    }
}