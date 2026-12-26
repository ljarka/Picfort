package com.github.ljarka.picfort.ui.events.reminders

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.number
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSDateComponents
import platform.Foundation.NSUserDefaults
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter

private const val ID_PREFIX = "event-reminder-"

/**
 * iOS holds 64 planned notifications of an app and drops the others (ADR 0030). The rest is for shopping reminders.
 */
private const val MAX_PLANNED = 48

/** The event of a tapped reminder; null for any other notification. */
fun eventOfReminder(notificationId: String): Long? =
    if (notificationId.startsWith(ID_PREFIX)) notificationId.removePrefix(ID_PREFIX).toLongOrNull() else null

internal fun reminderId(eventId: Long) = "$ID_PREFIX$eventId"

/** Planned with iOS, which shows them on time by itself, also with the app closed. */
internal class IosReminderAlerts : ReminderAlerts {
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    override val limit = MAX_PLANNED
    override val showsWithoutApp = true

    /** A request with an id already planned replaces it. All are added again: without permission iOS kept none. */
    override fun apply(previous: List<PlannedReminder>, next: List<PlannedReminder>) {
        val nextIds = next.mapTo(HashSet()) { it.eventId }
        val gone = previous.filter { it.eventId !in nextIds }.map { reminderId(it.eventId) }
        if (gone.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(gone)
        next.forEach { center.addNotificationRequest(it.request(), withCompletionHandler = null) }
    }

    override fun dismiss(eventId: Long) =
        center.removeDeliveredNotificationsWithIdentifiers(listOf(reminderId(eventId)))

    /** After signing out nothing planned or shown stays. */
    fun clear() {
        center.removeAllPendingNotificationRequests()
        center.removeAllDeliveredNotifications()
    }

    private fun PlannedReminder.request(): UNNotificationRequest {
        val content = UNMutableNotificationContent().apply {
            setTitle(this@request.title)
            setBody(this@request.text)
            setSound(UNNotificationSound.defaultSound)
        }
        val at = UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(
            clockTime(LocalDateTime.parse(trigger)),
            repeats = false,
        )
        return UNNotificationRequest.requestWithIdentifier(reminderId(eventId), content, at)
    }
}

/** Without a time zone, so the reminder follows the phone's; Gregorian, whatever calendar the iPhone is set to. */
internal fun clockTime(at: LocalDateTime) = NSDateComponents().apply {
    calendar = NSCalendar(calendarIdentifier = NSCalendarIdentifierGregorian)
    year = at.year.toLong()
    month = at.month.number.toLong()
    day = at.day.toLong()
    hour = at.hour.toLong()
    minute = at.minute.toLong()
}

/** In the app's settings, next to the other tabs' values. */
internal class IosReminderPrefs(private val settings: NSUserDefaults = NSUserDefaults.standardUserDefaults) :
    ReminderPrefs {
    override fun getString(key: String): String? = settings.stringForKey(name(key))

    override fun putString(key: String, value: String?) =
        if (value == null) settings.removeObjectForKey(name(key)) else settings.setObject(value, name(key))

    override fun getBoolean(key: String): Boolean = settings.boolForKey(name(key))
    override fun putBoolean(key: String, value: Boolean) = settings.setBool(value, name(key))

    private fun name(key: String) = "event_reminders.$key"
}
