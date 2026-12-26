package com.example.myapplication

import android.content.Context
import android.util.Log
import org.json.JSONObject

class StepParams(context: Context) {

    private val prefs = context.getSharedPreferences("step_params", Context.MODE_PRIVATE)

    // Параметры по умолчанию (должны совпадать с DEFAULT_PARAMS в vision_engine.py)
    private val defaults = mapOf(
        // Шаг 1: ROI
        "ROI_CLOSE_KSIZE" to 15.0,
        "ROI_OPEN_KSIZE" to 15.0,
        "ROI_FILL_KSIZE" to 25.0,
        "ROI_ERODE_FRAC" to 0.03,
        "SAUSAGE_MIN_AREA_FRAC" to 0.01,
        "ROI_HOLE_CLOSE_KSIZE" to 51.0,
        // Шаг 2: включения
        "INC_H_MIN" to 85.0,
        "INC_H_MAX" to 140.0,
        "INC_S_MIN" to 70.0,
        "INC_V_MIN" to 30.0,
        "INC_OPEN_KSIZE" to 3.0,
        "INC_CLOSE_KSIZE" to 5.0,
        // Шаг 3: контуры
        "MIN_AREA_FRAC" to 0.0005,
        "MEAN_V_MIN" to 30.0,
        "MEAN_S_MAX" to 255.0,
        "ASPECT_MAX" to 4.0,
        "EXTENT_MIN" to 0.35,
        "SOLIDITY_MIN" to 0.55,
        "REQUIRE_CENTER_IN_ROI" to 1.0,
        "CIRCLE_RADIUS_FRAC" to 0.035
    )

    private val values = mutableMapOf<String, Double>()

    init {
        load()
    }

    private fun load() {
        val json = prefs.getString("params", null)
        Log.d("StepParams", "load: json=$json")
        if (json != null) {
            try {
                val obj = JSONObject(json)
                for (key in defaults.keys) {
                    values[key] = obj.optDouble(key, defaults[key] ?: 0.0)
                }
            } catch (e: Exception) {
                resetToDefaults()
            }
        } else {
            resetToDefaults()
        }
        Log.d("StepParams", "load: values=$values")
    }

    fun resetToDefaults() {
        for ((k, v) in defaults) {
            values[k] = v.toDouble()
        }
        save()
    }

    fun get(key: String): Double = values[key] ?: (defaults[key]?.toDouble() ?: 0.0)

    fun set(key: String, value: Double) {
        values[key] = value
        save()
        Log.d("StepParams", "set $key=$value, json=${toJson()}")
    }

    fun save() {
        val obj = JSONObject()
        for ((k, v) in values) {
            obj.put(k, v)
        }
        prefs.edit().putString("params", obj.toString()).apply()
    }

    fun toJson(): String {
        val obj = JSONObject()
        for ((k, v) in values) {
            obj.put(k, v)
        }
        return obj.toString()
    }

    fun getDefaults(): Map<String, Double> = defaults.mapValues { it.value.toDouble() }
}