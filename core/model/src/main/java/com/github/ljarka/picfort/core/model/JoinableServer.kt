package com.github.ljarka.picfort.core.model

/**
 * A server a feature connects to on its own, beside Immich and Picfort (T-148, ADR 0026): its
 * address and key travel in a family invite, and the Servers screen lists it. Features bind
 * theirs with `@IntoSet`, so removing the feature removes it here too (ADR 0017).
 */
interface JoinableServer {
    /** Stable id in the invite's `servers` map, e.g. "school". */
    val id: String

    /** "School journal": the row on the Servers screen and in the join step. */
    val label: String

    /** The saved address and key, or null when this phone isn't connected. */
    fun current(): JoinServerConfig?

    /**
     * Checks and saves [config] (after the Immich login). Returns null when connected, or a
     * message for the person joining.
     */
    suspend fun connect(config: JoinServerConfig): String?
}

data class JoinServerConfig(val url: String, val key: String)
