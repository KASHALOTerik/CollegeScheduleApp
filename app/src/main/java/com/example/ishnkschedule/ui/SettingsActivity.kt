package com.example.ishnkschedule.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat
import com.example.ishnkschedule.BuildConfig
import com.example.ishnkschedule.R
import com.example.ishnkschedule.alarm.AlarmScheduler
import com.example.ishnkschedule.alarm.ExactAlarmPermission
import com.example.ishnkschedule.cache.AppPrefs
import com.example.ishnkschedule.net.FeedbackLog
import com.example.ishnkschedule.net.FeedbackQueue
import com.example.ishnkschedule.net.FeedbackSender
import com.example.ishnkschedule.net.UpdateChecker
import com.example.ishnkschedule.widget.WidgetRefresher
import kotlin.math.abs

/**
 * Настройки: тема, сегмент группы в URL сайта, номер «своей» подгруппы,
 * разрешение на точные будильники и версия приложения.
 *
 * Настройки сохраняются автоматически при выходе — кнопок «Сохранить»/«Назад»
 * нет. Запуск завершается через commitAndFinish() (системная кнопка «назад»,
 * свайп вправо), данные при этом пишутся и объявляется результат для MainActivity,
 * чтобы тот пересоздал страницы. Если пользователь ушёл домой до выхода
 * (onStop), изменения всё равно сохраняются, но без результата — главный экран
 * перечитает настройки при следующем запуске.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var editGroup: EditText
    private lateinit var radioSubgroup: RadioGroup
    private lateinit var exactAlarmStatus: TextView

    /** Точка начала горизонтального жеста (для свайпа вправо). */
    private var swipeStartX = 0f
    private var swipeStartY = 0f

    /** Что-то было изменено за время жизни экрана — announces результат при выходе. */
    private var settingsChanged = false

    /** Экран уже завершается через commitAndFinish — не дублировать сохранение в onStop. */
    private var exiting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        editGroup = findViewById(R.id.edit_group_segment)
        radioSubgroup = findViewById(R.id.radio_own_subgroup)
        val radioTheme = findViewById<RadioGroup>(R.id.radio_night_mode)
        val btnExactAlarm = findViewById<Button>(R.id.btn_exact_alarm)
        exactAlarmStatus = findViewById(R.id.exact_alarm_status)
        val versionView = findViewById<TextView>(R.id.settings_version)

        editGroup.setText(AppPrefs.groupSegment(this))
        when (AppPrefs.ownSubgroup(this)) {
            2 -> radioSubgroup.check(R.id.rb_subgroup_2)
            else -> radioSubgroup.check(R.id.rb_subgroup_1)
        }
        versionView.text = getString(R.string.version_format, BuildConfig.VERSION_NAME)
        updateExactAlarmStatus()

        // Смена подгруппы применяется сразу — она ничего не ломает.
        radioSubgroup.setOnCheckedChangeListener { _, _ -> persistChanges(withResult = false) }

        // Отражаем сохранённый режим и подключаем переключатель темы.
        val nightMode = AppPrefs.getNightMode(this)
        radioTheme.check(
            if (nightMode == AppCompatDelegate.MODE_NIGHT_NO) R.id.rb_theme_light
            else R.id.rb_theme_dark
        )
        radioTheme.setOnCheckedChangeListener { _, checkedId ->
            val newMode = if (checkedId == R.id.rb_theme_light)
                AppCompatDelegate.MODE_NIGHT_NO
            else
                AppCompatDelegate.MODE_NIGHT_YES
            if (newMode != nightMode) {
                AppPrefs.setNightMode(this, newMode)
                // setDefaultNightMode сам пересоздаёт открытые экраны AppCompat —
                // отдельный recreate() не нужен. Виджеты рисуются процессом
                // лаунчера: обновляем цвета сразу.
                AppCompatDelegate.setDefaultNightMode(newMode)
                WidgetRefresher.refreshAll(applicationContext)
            }
        }

        // --- Переключатели карточек пар (по умолчанию все включены) ---
        bindToggle(R.id.sw_card_time,
            { AppPrefs.cardTime(this) }, { AppPrefs.setCardTime(this, it) })
        bindToggle(R.id.sw_card_pair_no,
            { AppPrefs.cardPairNo(this) }, { AppPrefs.setCardPairNo(this, it) })
        bindToggle(R.id.sw_card_room,
            { AppPrefs.cardRoom(this) }, { AppPrefs.setCardRoom(this, it) })
        bindToggle(R.id.sw_card_teacher,
            { AppPrefs.cardTeacher(this) }, { AppPrefs.setCardTeacher(this, it) })
        bindToggle(R.id.sw_card_breaks,
            { AppPrefs.cardBreaks(this) }, { AppPrefs.setCardBreaks(this, it) })

        // --- Формат имени преподавателя: Иванов И.И. / полное ФИО / И. Иван Иванович ---
        val radioNameFormat = findViewById<RadioGroup>(R.id.radio_name_format)
        when (AppPrefs.nameFormat(this)) {
            1 -> radioNameFormat.check(R.id.rb_name_full)
            2 -> radioNameFormat.check(R.id.rb_name_initial_first)
            else -> radioNameFormat.check(R.id.rb_name_initials)
        }
        radioNameFormat.setOnCheckedChangeListener { _, checkedId ->
            val value = when (checkedId) {
                R.id.rb_name_full -> 1
                R.id.rb_name_initial_first -> 2
                else -> 0
            }
            AppPrefs.setNameFormat(this, value)
            settingsChanged = true
            WidgetRefresher.refreshAll(applicationContext)
        }

        // --- Формат номера пары: римский / арабский / оба («1/I») ---
        val radioPairFormat = findViewById<RadioGroup>(R.id.radio_pair_format)
        when (AppPrefs.pairNumberFormat(this)) {
            1 -> radioPairFormat.check(R.id.rb_pair_arabic)
            2 -> radioPairFormat.check(R.id.rb_pair_both)
            else -> radioPairFormat.check(R.id.rb_pair_roman)
        }
        radioPairFormat.setOnCheckedChangeListener { _, checkedId ->
            val value = when (checkedId) {
                R.id.rb_pair_arabic -> 1
                R.id.rb_pair_both -> 2
                else -> 0
            }
            AppPrefs.setPairNumberFormat(this, value)
            settingsChanged = true
            WidgetRefresher.refreshAll(applicationContext)
        }

        // --- Заголовок даты (год, день недели, число, месяц, «сегодня/завтра») ---
        bindToggle(R.id.sw_dh_year, { AppPrefs.dhYear(this) }, { AppPrefs.setDhYear(this, it) })
        bindToggle(R.id.sw_dh_weekday, { AppPrefs.dhWeekday(this) }, { AppPrefs.setDhWeekday(this, it) })
        bindToggle(R.id.sw_dh_date, { AppPrefs.dhDate(this) }, { AppPrefs.setDhDate(this, it) })
        bindToggle(R.id.sw_dh_month, { AppPrefs.dhMonth(this) }, { AppPrefs.setDhMonth(this, it) })
        bindToggle(R.id.sw_dh_today, { AppPrefs.dhToday(this) }, { AppPrefs.setDhToday(this, it) })

        // --- Виджет: содержимое ---
        bindToggle(R.id.sw_w_next_info,
            { AppPrefs.wNextInfo(this) }, { AppPrefs.setWNextInfo(this, it) })
        bindToggle(R.id.sw_w_next_teacher,
            { AppPrefs.wNextTeacher(this) }, { AppPrefs.setWNextTeacher(this, it) })
        bindToggle(R.id.sw_w_current_subject,
            { AppPrefs.wCurrentSubject(this) }, { AppPrefs.setWCurrentSubject(this, it) })

        btnExactAlarm.setOnClickListener { ExactAlarmPermission.openSettings(this) }

        val btnFeedback = findViewById<Button>(R.id.btn_feedback)
        btnFeedback.setOnClickListener { showFeedbackDialog() }

        // Manual update check: while loading the button is disabled,
        // result shown via toast or dialog (see checkForUpdates()).
        val btnCheckUpdates = findViewById<Button>(R.id.btn_check_updates)
        btnCheckUpdates.setOnClickListener { view -> if (view is Button) checkForUpdates(view) }
    }

    /**
     * Manual update check: fetches update.json in the background, compares versionCode
     * with the installed one (BuildConfig). If a newer release exists, shows a dialog
     * with changelog; «Скачать» запускает ApkDownloader в фоне. Ручная проверка
     * не считается изменением настроек (settingsChanged остаётся false).
     */
    private fun checkForUpdates(button: Button) {
        button.isEnabled = false
        Thread {
            // Ручную проверку тоже отмечаем для автопроверки: раз пользователь
            // проверил сам, следующая автопроверка не долбит GitHub раньше 24 часов.
            AppPrefs.stampAutoUpdateCheck(this@SettingsActivity)
            val remote = UpdateChecker.fetchLatest()
            runOnUiThread {
                button.isEnabled = true
                when {
                    remote == null -> toast(R.string.update_check_failed)
                    UpdateChecker.isUpToDate(remote, BuildConfig.VERSION_CODE) ->
                        toast(R.string.update_latest_toast)
                    else -> UpdateDialogs.showNewVersion(this, remote)
                }
            }
        }.start()
    }

    /**
     * Диалог обратной связи: текстовое поле + пометка про VPN. Отправка — в фоне:
     * Telegram (при включённом VPN) → успех; иначе сообщение в очередь и уйдёт,
     * когда Telegram снова заработает (через VPN), плюс mailto-фолбэк.
     */
    private fun showFeedbackDialog() {
        val input = EditText(this).apply {
            setHint(getString(R.string.feedback_dialog_hint))
            minLines = 3
            maxLines = 6
        }
        val note = TextView(this).apply {
            setText(R.string.feedback_vpn_note)
            textSize = 12f
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(input, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(note, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT))
            setPadding(32, 24, 32, 0)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.settings_feedback_label))
            .setView(container)
            .setPositiveButton(R.string.feedback_send) { _, _ ->
                val text = input.text.toString().trim()
                if (text.isNotEmpty()) Thread { submitFeedback(text) }.start()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Отправка одного сообщения из фонового потока. */
    private fun submitFeedback(text: String) {
        val appCtx = applicationContext
        if (FeedbackSender.send(appCtx, text)) {
            runOnUiThread { toast(R.string.feedback_sent) }
            return
        }

        // Telegram не сработал — копим в очередь и дублируем в локальный журнал.
        FeedbackQueue.enqueue(appCtx, text)
        val savedFile = FeedbackLog.append(appCtx, text)

        val mail = FeedbackSender.mailIntent(appCtx, text)
        if (mail != null) {
            try {
                // startActivity из фонового потока требует NEW_TASK; ставим флаг сами.
                mail.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runOnUiThread { startActivity(mail) }
                runOnUiThread { toast(R.string.feedback_mail_opened) }
                return
            } catch (e: Exception) {
                // Нет почтового клиента — остаёмся с очередью и файлом.
            }
        }

        runOnUiThread {
            if (savedFile != null) toast(R.string.feedback_saved_local) else toast(R.string.feedback_queued)
        }
    }

    private fun toast(resId: Int) {
        Toast.makeText(this, resId, Toast.LENGTH_LONG).show()
    }

    /**
     * Привязать переключатель к паре геттер/сеттер AppPrefs: показать текущее
     * значение и при изменении записать его. Все изменения помечаются как
     * settingsChanged (результат при выходе), виджеты обновляются сразу.
     */
    private fun bindToggle(id: Int, get: () -> Boolean, set: (Boolean) -> Unit) {
        val sw = findViewById<SwitchCompat>(id)
        sw.isChecked = get()
        sw.setOnCheckedChangeListener { _, checked ->
            set(checked)
            settingsChanged = true
            WidgetRefresher.refreshAll(applicationContext)
        }
    }

    override fun onResume() {
        super.onResume()
        updateExactAlarmStatus()
    }

    /** Пользователь ушёл домой / экран заснул: сохраняем молча, без результата. */
    override fun onStop() {
        super.onStop()
        if (!exiting) persistChanges(withResult = false)
    }

    /** Системная кнопка «назад» (и жест возврата на Android 13+ через OnBackInvokedCallback — см. манифест). */
    override fun onBackPressed() {
        commitAndFinish()
    }

    /**
     * Свайп вправо закрывает экран настроек.
     *
     * Жест обрабатывается на уровне Activity, а не внутри ScrollView:
     * прокрутка по вертикали работает как обычно, горизонтальный свайп
     * почти без движения вверх/вниз закрывает экран. Срабатывает только
     * на ACTION_UP — клик по элементам и обычный вертикальный скролл не ломаются.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeStartX = ev.rawX
                swipeStartY = ev.rawY
            }
            MotionEvent.ACTION_UP -> {
                val dx = ev.rawX - swipeStartX
                val dy = abs(ev.rawY - swipeStartY)
                if (dx > dp(96f) && dy < dx / 2) {
                    commitAndFinish()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    /** Записать настройки и завершить экран с результатом для MainActivity. */
    private fun commitAndFinish() {
        exiting = true
        persistChanges(withResult = true)
        finish()
    }

    /**
     * Считывает контролы и записывает изменения в prefs.
     *
     * @param withResult сообщать ли MainActivity об изменениях через RESULT_OK.
     */
    private fun persistChanges(withResult: Boolean) {
        val segment = editGroup.text.toString().trim()
        var changed = false

        // Пустое поле не перетирает сохранённый сегмент — просто игнорируем.
        if (segment.isNotEmpty()) {
            val oldSegment = AppPrefs.groupSegment(this)
            if (oldSegment != segment) {
                AppPrefs.setGroupSegment(this, segment)
                // Кэш принадлежит группе: при смене сегмента сохранённые дни невалидны.
                getSharedPreferences("ishnk_cache", MODE_PRIVATE).edit().clear().apply()
                changed = true
            }
        }

        val newSubgroup =
            if (radioSubgroup.checkedRadioButtonId == R.id.rb_subgroup_2) 2 else 1
        if (AppPrefs.ownSubgroup(this) != newSubgroup) {
            AppPrefs.setOwnSubgroup(this, newSubgroup)
            changed = true
        }

        settingsChanged = settingsChanged || changed

        // Виджет и напоминания обновляем сразу после каждого изменения,
        // не дожидаясь тика.
        if (changed) {
            WidgetRefresher.refreshAll(applicationContext)
            AlarmScheduler.rescheduleForToday(applicationContext)
        }

        if (withResult && settingsChanged) setResult(RESULT_OK, Intent())
    }

    private fun dp(px: Float): Float = px * resources.displayMetrics.density

    private fun updateExactAlarmStatus() {
        val granted = ExactAlarmPermission.isGranted(this)
        exactAlarmStatus.text = getString(
            if (granted) R.string.exact_alarm_granted else R.string.exact_alarm_denied
        )
        exactAlarmStatus.setTextColor(
            androidx.core.content.ContextCompat.getColor(
                this,
                if (granted) R.color.accent else R.color.text_dim
            )
        )
    }
}