package com.github.ljarka.picfort.core.model

import java.time.Instant

/** A Family Wall post with a place, as the family map shows it (T-154). Never log its place (ADR 0027). */
data class MapNote(
    /** The post's id. */
    val id: Int,
    val authorId: String,
    /** Name at the time of posting, for authors who aren't Immich users (any more). */
    val authorName: String,
    val text: String?,
    /** Absolute URL, or null. */
    val photoUrl: String?,
    val created: Instant,
    val lat: Double,
    val lon: Double,
    /** Name of the place, or null when it isn't known. */
    val place: String?,
)

/** Notes on the family map: Wall posts with a place. Implemented by `:feature:wall`, bound with Hilt. */
interface MapNotes {
    /** All of them, newest first; null when the Picfort server is too old for places. Throws when it can't be reached. */
    suspend fun all(): List<MapNote>?
}
