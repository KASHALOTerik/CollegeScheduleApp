package com.example.ishnkschedule.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.ishnkschedule.R
import com.example.ishnkschedule.cache.AppPrefs

/**
 * Настройки: сегмент группы в URL сайта и номер «своей» подгруппы.
 */
class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val editGroup = findViewById<EditText>(R.id.edit_group_segment)
        val radioSubgroup = findViewById<RadioGroup>(R.id.radio_own_subgroup)
        val btnSave = findViewById<Button>(R.id.btn_save)
        val btnBack = findViewById<Button>(R.id.btn_back)

        // Prefill from prefs.
        editGroup.setText(AppPrefs.groupSegment(this))
        when (AppPrefs.ownSubgroup(this)) {
            2 -> radioSubgroup.check(R.id.rb_subgroup_2)
            else -> radioSubgroup.check(R.id.rb_subgroup_1)
        }

        btnBack.setOnClickListener { finish() }

        btnSave.setOnClickListener {
            val segment = editGroup.text.toString().trim()
            if (segment.isEmpty()) {
                editGroup.error = "Введите сегмент группы"
                return@setOnClickListener
            }
            AppPrefs.setGroupSegment(this, segment)
            AppPrefs.setOwnSubgroup(this,
                if (radioSubgroup.checkedRadioButtonId == R.id.rb_subgroup_2) 2 else 1)

            Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
            // Group changed -> cached days may belong to another group; drop them.
            getSharedPreferences("ishnk_cache", MODE_PRIVATE).edit().clear().apply()

            setResult(RESULT_OK, Intent())
            finish()
        }
    }
}