package com.github.ljarka.picfort.ui.wall

import platform.Foundation.NSUserDefaults
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter

private const val REACTION = "wall-reaction-"
private const val COMMENTS = "wall-comments-"

/** The post of a tapped notification; null for any other one. */
fun postOfNews(notificationId: String): Int? = listOf(REACTION, COMMENTS).firstOrNull(notificationId::startsWith)?.let {
    notificationId.removePrefix(it).toIntOrNull()
}

internal class IosWallNewsCursor(private val settings: NSUserDefaults = NSUserDefaults.standardUserDefaults) :
    WallNewsCursor {
    override fun since(userId: String): String? = settings.stringForKey(key(userId))

    override fun save(userId: String, since: String) = settings.setObject(since, key(userId))

    /** After signing out: whoever signs in again later doesn't get everything from the time between. */
    fun forget(userId: String) = listOf(userId, commentsCursor(userId)).forEach { settings.removeObjectForKey(key(it)) }

    private fun key(userId: String) = "wall_news_since:$userId"
}

/** One notification per post: a newer one takes the place of the last. */
internal object IosWallNewsAlerts : WallNewsAlerts {
    override fun showReaction(item: ReactionNotification) = show("$REACTION${item.postId}", item)

    override fun showComments(item: ReactionNotification) = show("$COMMENTS${item.postId}", item)

    private fun show(id: String, item: ReactionNotification) {
        val content = UNMutableNotificationContent().apply {
            setTitle(item.title)
            setBody(item.text)
            setSound(UNNotificationSound.defaultSound)
        }
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(
            UNNotificationRequest.requestWithIdentifier(id, content, trigger = null),
            withCompletionHandler = null,
        )
    }
}
