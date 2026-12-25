package com.example.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val PREFS_NAME = "fh8_planner_prefs"
private const val KEY_EVENING_ENABLED = "evening_enabled"
private const val KEY_EVENING_HOUR = "evening_hour"
private const val KEY_EVENING_MINUTE = "evening_minute"
private const val KEY_MORNING_ENABLED = "morning_enabled"
private const val KEY_MORNING_HOUR = "morning_hour"
private const val KEY_MORNING_MINUTE = "morning_minute"
private const val KEY_LAST_EVENING_SUMMARY = "last_evening_summary"

class PlannerPreferencesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(readPreferences())
    val preferences: StateFlow<PlannerPreferences> = _preferences.asStateFlow()

    private fun readPreferences(): PlannerPreferences = PlannerPreferences(
        eveningEnabled = prefs.getBoolean(KEY_EVENING_ENABLED, true),
        eveningHour = prefs.getInt(KEY_EVENING_HOUR, 20).coerceIn(0, 23),
        eveningMinute = prefs.getInt(KEY_EVENING_MINUTE, 0).coerceIn(0, 59),
        morningEnabled = prefs.getBoolean(KEY_MORNING_ENABLED, true),
        morningHour = prefs.getInt(KEY_MORNING_HOUR, 7).coerceIn(0, 23),
        morningMinute = prefs.getInt(KEY_MORNING_MINUTE, 30).coerceIn(0, 59),
    )

    fun current(): PlannerPreferences = readPreferences()

    fun save(updated: PlannerPreferences) {
        prefs.edit()
            .putBoolean(KEY_EVENING_ENABLED, updated.eveningEnabled)
            .putInt(KEY_EVENING_HOUR, updated.eveningHour.coerceIn(0, 23))
            .putInt(KEY_EVENING_MINUTE, updated.eveningMinute.coerceIn(0, 59))
            .putBoolean(KEY_MORNING_ENABLED, updated.morningEnabled)
            .putInt(KEY_MORNING_HOUR, updated.morningHour.coerceIn(0, 23))
            .putInt(KEY_MORNING_MINUTE, updated.morningMinute.coerceIn(0, 59))
            .apply()
        _preferences.value = updated
    }

    fun saveLastEveningSummary(summary: String) {
        prefs.edit().putString(KEY_LAST_EVENING_SUMMARY, summary.take(300)).apply()
    }

    fun getLastEveningSummary(): String =
        prefs.getString(KEY_LAST_EVENING_SUMMARY, "").orEmpty()
}
