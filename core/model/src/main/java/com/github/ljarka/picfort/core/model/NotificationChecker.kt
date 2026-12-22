package com.github.ljarka.picfort.core.model

/**
 * A feature's periodic background work: a check for new notifications, or sending my position to
 * the family map (T-151). Features bind theirs with
 * `@IntoSet` so one shared WorkManager job runs all of them in a single JobScheduler session
 * instead of each burning separate App Standby quota.
 */
interface NotificationChecker {
    /** Short stable id for logging, e.g. `"wall"`. */
    val id: String

    /** True for slow work: it runs after all the others, so it never delays a notification. */
    val runsLast: Boolean get() = false

    /** True when this feature is configured and wants periodic background checks. */
    fun isEnabled(): Boolean

    /** Does the work, e.g. checks for new items and shows notifications. Must handle its own recoverable errors. */
    suspend fun check()
}

/**
 * Re-evaluates whether the shared periodic notification poll should be enqueued or cancelled.
 * Features call [refresh] when their configuration or notification toggle changes.
 */
fun interface NotificationPollTrigger {
    fun refresh()
}
