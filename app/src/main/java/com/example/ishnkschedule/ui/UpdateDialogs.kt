package com.example.ishnkschedule.ui

import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.ishnkschedule.R
import com.example.ishnkschedule.net.ApkDownloader
import com.example.ishnkschedule.net.UpdateChecker

/**
 * Общий диалог «Новая версия» для ручной проверки (SettingsActivity)
 * и автопроверки при запуске (MainActivity). Кнопка «Скачать» запускает
 * ApkDownloader; результат — toast + уведомление прогресса, затем установщик.
 */
object UpdateDialogs {

    fun showNewVersion(activity: AppCompatActivity, remote: UpdateChecker.RemoteUpdate) {
        val title = remote.versionName.ifBlank { remote.versionCode.toString() }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_new_version_title, title))
            .setMessage(remote.changelog.ifBlank {
                activity.getString(R.string.update_no_changelog)
            })
            .setPositiveButton(R.string.update_download) { _, _ ->
                if (remote.downloadUrl.isBlank()) {
                    Toast.makeText(
                        activity, R.string.update_no_download_url, Toast.LENGTH_LONG
                    ).show()
                } else {
                    ApkDownloader.start(activity, remote.downloadUrl)
                    Toast.makeText(
                        activity, R.string.update_downloading_toast, Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(R.string.update_dialog_ok, null)
            .show()
    }
}