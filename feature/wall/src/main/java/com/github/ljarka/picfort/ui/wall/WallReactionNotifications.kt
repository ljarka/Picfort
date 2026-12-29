package com.github.ljarka.picfort.ui.wall

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.github.ljarka.picfort.core.model.NotificationChecker
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.feature.wall.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

private const val CHANNEL_ID = "wall_reactions"
private const val PREFS = "wall_reactions"

/** Notification ids of wall reactions, away from backup, event reminders and the school journal. */
private const val NOTIFICATION_BASE = 300_000

/** Extra on the launch intent: the wall post whose comments to open (T-146), read by `:app`. */
const val EXTRA_OPEN_WALL_POST_ID = "com.github.ljarka.picfort.OPEN_WALL_POST_ID"

private const val COMMENTS_CHANNEL_ID = "wall_comments"

/** Comment notifications are tagged, so their ids (post ids) never clash with other notifications. */
private const val COMMENTS_TAG = "wall-comments"

/** [WallNewsCursor] in this phone's preferences. */
@Singleton
class WallReactionCursor @Inject constructor(@ApplicationContext context: Context) : WallNewsCursor {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun since(userId: String): String? = prefs.getString("since:$userId", null)

    override fun save(userId: String, since: String) {
        prefs.edit().putString("since:$userId", since).apply()
    }
}

fun canPostWallNotifications(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

internal fun showReactionNotifications(context: Context, items: List<ReactionNotification>) =
    show(context, items, CHANNEL_ID, "Family Wall reactions", "The first reaction to each of your Family Wall posts") {
        null to NOTIFICATION_BASE + (it.postId and 0x00FF_FFFF)
    }

internal fun showCommentNotifications(context: Context, items: List<ReactionNotification>) =
    show(context, items, COMMENTS_CHANNEL_ID, "Family Wall comments", "Comments on your Family Wall posts") {
        COMMENTS_TAG to it.postId
    }

private fun show(
    context: Context,
    items: List<ReactionNotification>,
    channelId: String,
    channelName: String,
    channelDescription: String,
    tagAndId: (ReactionNotification) -> Pair<String?, Int>,
) {
    if (items.isEmpty() || !canPostWallNotifications(context)) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    if (manager.getNotificationChannel(channelId) == null) {
        manager.createNotificationChannel(
            NotificationChannel(channelId, channelName, NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = channelDescription
            },
        )
    }
    items.forEach { item ->
        val (tag, id) = tagAndId(item)
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_WALL_POST_ID, item.postId)
        }?.let {
            PendingIntent.getActivity(
                context,
                id,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(if (channelId == CHANNEL_ID) R.drawable.ic_favorite else R.drawable.ic_chat_bubble)
            .setContentTitle(item.title)
            .setContentText(item.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(item.text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(tag, id, notification)
    }
}

/**
 * Checks for new first reactions (ADR 0018) and comments (T-146) on my wall posts inside the
 * shared periodic notification worker.
 */
@Singleton
class WallNotificationChecker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: WallApi,
    private val cursor: WallReactionCursor,
    private val accessTokens: AccessTokenStore,
) : NotificationChecker {
    override val id: String = "wall"

    override fun isEnabled(): Boolean = api.isConfigured && accessTokens.userId.isNotBlank()

    override suspend fun check() {
        val userId = accessTokens.userId
        if (!api.isConfigured || userId.isBlank()) return
        try {
            showReactionNotifications(context, checkFirstReactions(api, cursor, userId))
            try {
                showCommentNotifications(context, checkNewComments(api, cursor, userId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // a server without comments yet must not stop reaction notifications
                Log.w("WallReactions", "Comment check failed: ${e.message}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // offline, older server: try again next time
            Log.w("WallReactions", "Reaction check failed: ${e.message}")
        }
    }
}
