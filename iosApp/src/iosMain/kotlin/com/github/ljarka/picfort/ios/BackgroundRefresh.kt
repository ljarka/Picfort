package com.github.ljarka.picfort.ios

import com.github.ljarka.picfort.core.server.serverHttpClient
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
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
    ) { _ -> if (BackgroundRefresh.open != null) BackgroundRefresh.ask() }
}

/** Wall news and reminders when iOS wakes the app (T-174, ADR 0030). */
internal object BackgroundRefresh {
    private val scope = MainScope()
    private val active = MutableStateFlow<Job?>(null)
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

    /** At sign-out: stops any in-flight refresh and asks iOS not to wake the signed-out app. */
    fun cancel() {
        active.getAndUpdate { null }?.cancel()
        closed?.cancel()
        BGTaskScheduler.sharedScheduler.cancelTaskRequestWithIdentifier(TASK)
    }

    /** One run. When iOS says stop, the news not read yet waits for the next one. */
    fun run(task: BGTask) {
        ask()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val session = open
            if (session != null) refresh(session) else refreshClosed()
        }
        active.value = job
        task.expirationHandler = { job.cancel() }
        job.invokeOnCompletion { cause ->
            active.compareAndSet(job, null)
            task.setTaskCompletedWithSuccess(cause == null)
        }
        job.start()
    }

    private suspend fun refresh(session: Session) {
        runStep { session.shopping.pruneExpiredReminders() }
        runStep { session.wall.checkNews() }
        runStep { session.events.refreshReminders() }
        runStep { session.shopping.refreshReminders() }
    }

    /** One failing step must not crash the background wake or skip the remaining steps. */
    private suspend fun runStep(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private suspend fun refreshClosed() {
        val connection = Connection.saved() ?: return
        val http = serverHttpClient()
        val session = Session(connection, http)
        try {
            coroutineScope {
                val child = launch { refresh(session) }
                closed = child
                child.join()
            }
        } finally {
            closed?.cancel()
            closed = null
            session.close()
            http.close()
        }
    }
}
