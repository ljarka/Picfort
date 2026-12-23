package com.github.ljarka.picfort.core.model

/** Where the phone is now. Never log it (ADR 0027). */
class PhonePoint(val lat: Double, val lon: Double, val accuracyM: Double?)

/**
 * Where the phone is right now, for a place on a Wall post (T-154). Independent of "Share my
 * location". Implemented by `:feature:map`, bound with Hilt.
 */
interface CurrentLocation {
    /** Android lets Picfort use the position while the app is open. */
    val isAllowed: Boolean

    /** A fresh position, or null when the phone can't tell in about half a minute. */
    suspend fun current(): PhonePoint?
}
