package com.example.ishnkschedule.ui

import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import com.example.ishnkschedule.BuildConfig
import com.example.ishnkschedule.R
import com.example.ishnkschedule.alarm.AlarmScheduler
import com.example.ishnkschedule.alarm.ExactAlarmPermission
import com.example.ishnkschedule.cache.AppPrefs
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

        btnExactAlarm.setOnClickListener { ExactAlarmPermission.openSettings(this) }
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