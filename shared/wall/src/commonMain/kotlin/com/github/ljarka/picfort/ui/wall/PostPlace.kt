package com.github.ljarka.picfort.ui.wall

import kotlin.math.roundToInt

/** Where a post was written (T-154); [name] is null when Immich doesn't know the place. Never log it (ADR 0027). */
data class PostPlace(val lat: Double, val lon: Double, val name: String?) {
    /** On the post's card. */
    val label: String get() = name ?: "On the map"
}

/** The place in the compose sheet. */
sealed interface PlaceState {
    data object None : PlaceState

    data object Finding : PlaceState

    /** [accuracyM] only when the position is too rough to say nothing about it. */
    data class Found(val place: PostPlace, val accuracyM: Double? = null) : PlaceState

    /** [denied]: the phone doesn't let Picfort use the position. */
    data class Failed(val denied: Boolean) : PlaceState
}

/** The compose sheet's place and, for a note on the map, its sending. */
data class ComposeState(
    val place: PlaceState = PlaceState.None,
    val sending: Boolean = false,
    val error: String? = null,
    /** The id of the note just posted. */
    val postedId: Int? = null,
)

/** What the chip in the compose sheet says. */
internal fun PlaceState.Found.chipText(): String {
    val name = place.name ?: "Location added"
    val rough = accuracyM ?: return name
    val meters = rough.roundToInt()
    val distance = if (meters < 1000) "$meters m" else "${(rough / 1000).roundToInt()} km"
    return "$name, within about $distance"
}
