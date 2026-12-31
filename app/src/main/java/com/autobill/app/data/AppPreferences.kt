package com.autobill.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val dailySummaryEnabled: Boolean = true,
    val dailySummaryHour: Int = 10,
    val dailySummaryMinute: Int = 0,
    val autoPopupEnabled: Boolean = true,
    val autoPopupDelaySeconds: Int = 2,
    val rawNotificationLogEnabled: Boolean = true
)

class AppPreferences(context: Context, private val onScheduleChanged: (AppSettings) -> Unit = {}) {
    private val prefs = context.getSharedPreferences("auto_bill", Context.MODE_PRIVATE)
    private val mutableState = MutableStateFlow(
        AppSettings(
            dailySummaryEnabled = prefs.getBoolean("dailySummaryEnabled", true),
            dailySummaryHour = prefs.getInt("dailySummaryHour", 10),
            dailySummaryMinute = prefs.getInt("dailySummaryMinute", 0),
            autoPopupEnabled = prefs.getBoolean("autoPopupEnabled", true),
            autoPopupDelaySeconds = prefs.getInt("autoPopupDelaySeconds", 2),
            rawNotificationLogEnabled = prefs.getBoolean("rawNotificationLogEnabled", true)
        )
    )
    val state = mutableState.asStateFlow()

    var dailySummaryEnabled: Boolean
        get() = state.value.dailySummaryEnabled
        set(value) = setDailySummary(value, dailySummaryHour, dailySummaryMinute)

    var dailySummaryHour: Int
        get() = state.value.dailySummaryHour
        set(value) = setDailySummary(dailySummaryEnabled, value, dailySummaryMinute)

    var dailySummaryMinute: Int
        get() = state.value.dailySummaryMinute
        set(value) = setDailySummary(dailySummaryEnabled, dailySummaryHour, value)

    fun setDailySummary(enabled: Boolean, hour: Int, minute: Int) {
        val settings = state.value.copy(
            dailySummaryEnabled = enabled, dailySummaryHour = hour, dailySummaryMinute = minute
        )
        if (settings == state.value) return
        prefs.edit()
            .putBoolean("dailySummaryEnabled", enabled)
            .putInt("dailySummaryHour", hour)
            .putInt("dailySummaryMinute", minute)
            .apply()
        mutableState.value = settings
        onScheduleChanged(settings)
    }

    fun setRawNotificationLogEnabled(enabled: Boolean) {
        if (enabled == state.value.rawNotificationLogEnabled) return
        prefs.edit().putBoolean("rawNotificationLogEnabled", enabled).apply()
        mutableState.value = state.value.copy(rawNotificationLogEnabled = enabled)
    }

    fun setAutoPopup(enabled: Boolean, delaySeconds: Int) {
        require(delaySeconds in 0..4 step 2)
        val settings = state.value.copy(autoPopupEnabled = enabled, autoPopupDelaySeconds = delaySeconds)
        if (settings == state.value) return
        prefs.edit()
            .putBoolean("autoPopupEnabled", enabled)
            .putInt("autoPopupDelaySeconds", delaySeconds)
            .apply()
        mutableState.value = settings
    }
}
