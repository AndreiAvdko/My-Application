package com.example.myapplication

import android.content.Context

class PreferencesHelper(context: Context) {

    private val prefs = context.getSharedPreferences("okraina_prefs", Context.MODE_PRIVATE)

    fun getSaveFolder(): String {
        return prefs.getString("save_folder", "Okraina/Manual") ?: "Okraina/Manual"
    }

    fun setSaveFolder(folder: String) {
        prefs.edit().putString("save_folder", folder).apply()
    }

    fun getFilterParams(): String {
        return prefs.getString("filter_params", "{}") ?: "{}"
    }

    fun setFilterParams(paramsJson: String) {
        prefs.edit().putString("filter_params", paramsJson).apply()
    }
}