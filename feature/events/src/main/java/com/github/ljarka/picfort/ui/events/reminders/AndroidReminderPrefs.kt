package com.github.ljarka.picfort.ui.events.reminders

import android.content.Context
import androidx.core.content.edit

private const val PREFS = "event_reminders"

/** Plain preferences, readable from the alarm and boot receivers without Hilt. */
private class AndroidReminderPrefs(context: Context) : ReminderPrefs {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String?) = prefs.edit { putString(key, value) }
    override fun getBoolean(key: String): Boolean = prefs.getBoolean(key, false)
    override fun putBoolean(key: String, value: Boolean) = prefs.edit { putBoolean(key, value) }
}

fun reminderStore(context: Context) = ReminderStore(AndroidReminderPrefs(context))
