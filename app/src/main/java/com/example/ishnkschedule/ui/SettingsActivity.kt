package com.example.ishnkschedule.ui

import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.ishnkschedule.BuildConfig
import com.example.ishnkschedule.R
import com.example.ishnkschedule.alarm.AlarmScheduler
import com.example.ishnkschedule.alarm.ExactAlarmPermission
import com.example.ishnkschedule.cache.AppPrefs
import com.example.ishnkschedule.widget.WidgetRefresher
import kotlin.math.abs

/**
 * Настройки: сегмент группы в URL сайта, номер «своей» подгруппы,
 * разрешение на точные будильники и версия приложения.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var exactAlarmStatus: TextView

    /** Точка начала горизонтального жеста (для свайпа вправо). */
    private var swipeStartX = 0f
    private var swipeStartY = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val editGroup = findViewById<EditText>(R.id.edit_group_segment)
        val radioSubgroup = findViewById<RadioGroup>(R.id.radio_own_subgroup)
        val btnSave = findViewById<Button>(R.id.btn_save)
        val btnBack = findViewById<Button>(R.id.btn_back)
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

        btnExactAlarm.setOnClickListener { ExactAlarmPermission.openSettings(this) }
        btnBack.setOnClickListener { finish() }

        btnSave.setOnClickListener {
            val newSegment = editGroup.text.toString().trim()
            if (newSegment.isEmpty()) {
                editGroup.error = getString(R.string.error_group_segment)
                return@setOnClickListener
            }

            val oldSegment = AppPrefs.groupSegment(this)
            val oldSubgroup = AppPrefs.ownSubgroup(this)
            val newSubgroup = if (radioSubgroup.checkedRadioButtonId == R.id.rb_subgroup_2) 2 else 1

            AppPrefs.setGroupSegment(this, newSegment)
            AppPrefs.setOwnSubgroup(this, newSubgroup)

            // Кэш принадлежит группе, а не подгруппе: при смене только подгруппы
            // сохранённые дни остаются валидными.
            if (oldSegment != newSegment) {
                getSharedPreferences("ishnk_cache", MODE_PRIVATE).edit().clear().apply()
            }

            // Сразу обновляем виджет и напоминания, не дожидаясь тика.
            WidgetRefresher.refreshAll(applicationContext)
            AlarmScheduler.rescheduleForToday(applicationContext)

            val changed = oldSegment != newSegment || oldSubgroup != newSubgroup
            Toast.makeText(
                this,
                if (changed) R.string.settings_saved else R.string.settings_no_changes,
                Toast.LENGTH_SHORT
            ).show()

            setResult(RESULT_OK, Intent())
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        updateExactAlarmStatus()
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
                    finish()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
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
