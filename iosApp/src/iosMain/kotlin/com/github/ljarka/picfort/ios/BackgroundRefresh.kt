package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.server.serverHttpClient
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import platform.BackgroundTasks.BGAppRefreshTaskRequest
import platform.BackgroundTasks.BGTask
import platform.BackgroundTasks.BGTaskScheduler
import platform.Foundation.NSDate
import platform.Foundation.NSNotificationCenter
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.UIKit.UIApplicationDidEnterBackgroundNotification

/** Also in `Info.plist`; iOS refuses any other. */
private const val TASK = "com.github.ljarka.picfort.refresh"

/** iOS decides when, often much later. */
private const val EARLIEST_SECONDS = 15 * 60.0

/** Swift calls it before the app finishes launching: iOS allows it only then. */
fun registerBackgroundRefresh() {
    BGTaskScheduler.sharedScheduler.registerForTaskWithIdentifier(TASK, usingQueue = null) { task ->
        if (task != null) BackgroundRefresh.run(task)
    }
    NSNotificationCenter.defaultCenter.addObserverForName(
        UIApplicationDidEnterBackgroundNotification,
        `object` = null,
        queue = null,
    ) { _ -> BackgroundRefresh.ask() }
}

/** Wall news and reminders when iOS wakes the app (T-174, ADR 0030). */
internal object BackgroundRefresh {
    private val scope = MainScope()
    private var closed: Job? = null

    /** The app's own session, when iOS woke an app that is still in memory. Only from the main thread. */
    var open: Session? = null
        set(value) {
            field = value
            // The app was opened during a run: only one session may plan reminders.
            if (value != null) closed?.cancel()
        }

    @OptIn(ExperimentalForeignApi::class)
    fun ask() {
        val request = BGAppRefreshTaskRequest(TASK)
        request.earliestBeginDate = NSDate.dateWithTimeIntervalSinceNow(EARLIEST_SECONDS)
        // Refused with background refresh off and on the simulator: the news comes when the app is opened.
        BGTaskScheduler.sharedScheduler.submitTaskRequest(request, error = null)
    }

    /** One run. When iOS says stop, the news not read yet waits for the next one. */
    fun run(task: BGTask) {
        ask()
        val job = scope.launch {
            val session = open
            if (session != null) refresh(session) else refreshClosed()
        }
        task.expirationHandler = { job.cancel() }
        job.invokeOnCompletion { task.setTaskCompletedWithSuccess(it == null) }
    }

    private suspend fun refresh(session: Session) {
        session.shopping.pruneExpiredReminders()
        session.wall.checkNews()
        session.events.refreshReminders()
        session.shopping.refreshReminders()
    }

    private suspend fun refreshClosed() {
        val connection = Connection.saved() ?: return
        val http = serverHttpClient()
        val session = Session(connection, http)
        try {
            closed = scope.launch { refresh(session) }
            closed?.join()
        } finally {
            closed?.cancel()
            closed = null
            session.close()
            http.close()
        }
    }
}
