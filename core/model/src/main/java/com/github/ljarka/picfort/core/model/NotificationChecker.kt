package com.github.ljarka.picfort.core.model

/**
 * A feature's periodic background check for new notifications. Features bind theirs with
 * `@IntoSet` so one shared WorkManager job runs all of them in a single JobScheduler session
 * instead of each burning separate App Standby quota.
 */
interface NotificationChecker {
    /** Short stable id for logging, e.g. `"wall"`. */
    val id: String

    /** True when this feature is configured and wants periodic background checks. */
    fun isEnabled(): Boolean

    /** Checks for new items and shows any notifications. Must handle its own recoverable errors. */
    suspend fun check()
}

/**
 * Re-evaluates whether the shared periodic notification poll should be enqueued or cancelled.
 * Features call [refresh] when their configuration or notification toggle changes.
 */
fun interface NotificationPollTrigger {
    fun refresh()
}
