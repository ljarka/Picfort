package com.github.ljarka.picfort.core.model

/** One of my photos in Immich, at the place where it was taken. */
data class MapPhoto(val id: String, val lat: Double, val lon: Double, val thumbnailUrl: String)

/**
 * My best photos for the family map (T-153, ADR 0027). Implemented by `:feature:timeline`, bound with
 * Hilt. Coordinates are only kept in memory and never logged.
 */
interface MapPhotos {
    /** My photos tagged "best" that have a location, newest first. Throws when Immich can't be reached. */
    suspend fun best(): List<MapPhoto>

    /** Ids of my best photos with this person (Immich person id) in them, also those without a location. */
    suspend fun bestIdsOf(personId: String): Set<String>

    /** Lets the full-screen viewer page through [ids]; returns its source (`ImageDetailsRoute.source`). */
    fun viewerSource(ids: List<String>): String
}
