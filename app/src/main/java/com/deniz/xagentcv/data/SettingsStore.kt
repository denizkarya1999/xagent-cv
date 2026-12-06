package com.deniz.xagentcv.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persists [AppSettings] in SharedPreferences and exposes the current value as a flow. */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun read(): AppSettings {
        val values = HashMap<String, String?>()
        for ((key, value) in prefs.all) values[key] = value?.toString()
        return SettingsCodec.decode(values)
    }

    fun save(settings: AppSettings) {
        prefs.edit {
            clear()
            for ((key, value) in SettingsCodec.encode(settings)) putString(key, value)
        }
        _settings.value = settings
    }

    fun update(transform: (AppSettings) -> AppSettings) = save(transform(_settings.value))

    fun resetToDefaults() = save(AppSettings())

    private companion object {
        const val FILE_NAME = "xagent_settings"
    }
}
