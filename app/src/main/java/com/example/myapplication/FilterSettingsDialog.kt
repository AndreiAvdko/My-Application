package com.example.myapplication

import android.app.AlertDialog
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.chaquo.python.PyObject
import org.json.JSONObject

class FilterSettingsDialog(
    private val context: Context,
    private val filterId: String,
    private val visionEngine: PyObject?,
    private val currentParams: JSONObject?,
    private val onSave: (JSONObject) -> Unit
) {

    private val params = JSONObject()
    private val sliders = mutableMapOf<String, SeekBar>()
    private val labels = mutableMapOf<String, TextView>()

    fun show() {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_filter_settings, null)
        val container = view.findViewById<android.widget.LinearLayout>(R.id.slidersContainer)

        // Загружаем параметры из Python
        val defaultParams = loadParams()
        for ((key, value) in defaultParams) {
            addSlider(container, key, value)
        }

        AlertDialog.Builder(context)
            .setTitle("Настройки: $filterId")
            .setView(view)
            .setPositiveButton("Сохранить") { _, _ ->
                for ((key, slider) in sliders) {
                    params.put(key, slider.progress)
                }
                onSave(params)
                Toast.makeText(context, "Параметры сохранены", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun loadParams(): Map<String, Int> {
        val result = mutableMapOf<String, Int>()
        try {
            val pyParams = visionEngine?.callAttr("get_filter_params", filterId)
            if (pyParams != null) {
                val map = pyParams.asMap()
                val entries = map.entries.associate { it.key.toString() to it.value }
                for ((key, value) in entries) {
                    result[key] = value.toInt()
                }
            }
        } catch (e: Exception) {
            // fallback
        }
        // Переопределяем сохранёнными значениями пользователя
        if (currentParams != null) {
            for (key in currentParams.keys()) {
                result[key] = currentParams.optInt(key, result[key] ?: 0)
            }
        }
        return result
    }

    private fun addSlider(container: android.widget.LinearLayout, key: String, defaultValue: Int) {
        val row = LayoutInflater.from(context).inflate(R.layout.row_slider, null)
        val label = row.findViewById<TextView>(R.id.sliderLabel)
        val slider = row.findViewById<SeekBar>(R.id.slider)

        label.text = "$key: $defaultValue"
        slider.max = 255
        slider.progress = defaultValue
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                label.text = "$key: $progress"
                labels[key] = label
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        sliders[key] = slider
        labels[key] = label
        container.addView(row)
    }


}