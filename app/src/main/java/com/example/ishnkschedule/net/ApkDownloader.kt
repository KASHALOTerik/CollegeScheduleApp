package com.example.ishnkschedule.net

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.example.ishnkschedule.R
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Скачивает APK из update.json (download_url) в кэш приложения, показывая
 * прогресс через уведомление. По завершении открывает системный установщик
 * через FileProvider + ACTION_VIEW. Вызывается только по нажатию кнопки
 * «Скачать» в диалоге обновления; сам запускает фоновый поток.
 */
object ApkDownloader {

    private const val TAG = "ISHNK_UPDATE"
    /** Отдельный канал низкого приоритета: прогресс не должен будить, как напоминания. */
    private const val CHANNEL_ID = "update_progress"
    private const val NOTIFICATION_ID = 7
    /** Перерисовывать уведомление не чаще чем каждые 2%. */
    private const val PROGRESS_STEP = 2

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var downloading = false

    // Свой клиент с щедрыми таймаутами: файл больше, чем update.json.
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun start(context: Context, url: String) {
        if (downloading || url.isBlank()) return
        downloading = true
        Thread { downloadAndInstall(context.applicationContext, url) }.start()
    }

    private fun downloadAndInstall(context: Context, url: String) {
        val dir = File(context.cacheDir, "updates")
        dir.mkdirs()
        // Удаляем старые файлы от прошлых скачиваний/установок.
        dir.listFiles()?.forEach { it.delete() }

        try {
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
                val body = response.body ?: throw IllegalStateException("empty body")

                // Скачиваем во временный файл, потом переименовываем:
                // установщик не увидит недокачанный APK.
                val tmp = File(dir, "update.apk.part")
                val apk = File(dir, "IshnkSchedule-update.apk")
                if (apk.exists()) apk.delete()

                val total = response.body?.contentLength() ?: -1L
                var lastReported = -PROGRESS_STEP
                body.byteStream().use { input ->
                    tmp.outputStream().use { output ->
                        val buf = ByteArray(16 * 1024)
                        var downloaded = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val percent = ((downloaded * 100) / total).toInt()
                                if (percent - lastReported >= PROGRESS_STEP || percent == 100) {
                                    lastReported = percent
                                    showProgress(context, percent)
                                }
                            }
                        }
                    }
                }
                tmp.renameTo(apk)

                launchInstaller(context, apk)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка скачивания APK: ${e.javaClass.simpleName}: ${e.message}", e)
            mainHandler.post { showError(context) }
        } finally {
            downloading = false
            context.getSystemService(NotificationManager::class.java)
                ?.cancel(NOTIFICATION_ID)
        }
    }

    private fun showProgress(context: Context, percent: Int) {
        ensureChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.update_channel_name))
            .setContentText("$percent%")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setProgress(100, percent, false)
            .build()
        context.getSystemService(NotificationManager::class.java)
            ?.notify(NOTIFICATION_ID, notification)
    }

    private fun launchInstaller(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", apk
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun showError(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) ensureChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.update_channel_name))
            .setContentText(context.getString(R.string.update_download_failed))
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIFICATION_ID + 1, notification)
    }

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.update_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = context.getString(R.string.update_channel_desc) }
        nm.createNotificationChannel(channel)
    }
}