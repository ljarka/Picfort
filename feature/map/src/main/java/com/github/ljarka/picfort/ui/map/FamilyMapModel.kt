package com.github.ljarka.picfort.ui.map

import com.github.ljarka.picfort.core.model.FamilyMember
import java.time.Duration
import java.time.Instant
import kotlin.math.cos
import kotlin.math.roundToInt

private const val METERS_PER_DEGREE = 111_320.0

/** Around a pin at least this much is visible: street level, not the maximum zoom. */
private const val MIN_RADIUS_M = 300.0

/** From this age a position is "last seen": grey pin. */
private val OLD_AFTER: Duration = Duration.ofHours(1)

/** A member on the map; [position] is null when they don't share. */
internal data class MapMember(val member: FamilyMember, val position: Position?)

internal data class FamilyMapUi(
    val configured: Boolean = true,
    /** False until the server answered once. */
    val loaded: Boolean = false,
    val members: List<MapMember> = emptyList(),
    val selectedId: String? = null,
    /** I don't share: the switch is off or Android's permission is missing. */
    val notSharing: Boolean = false,
    /** Why the last refresh failed; the last known positions stay. */
    val error: String? = null,
    val now: Instant = Instant.EPOCH,
) {
    val selected: MapMember? get() = members.firstOrNull { it.member.id == selectedId }
    val onMap: List<MapMember> get() = members.filter { it.position != null }
    val nobodyShares: Boolean get() = loaded && error == null && onMap.isEmpty()
}

internal fun Position.isOld(now: Instant): Boolean = Duration.between(recordedAt, now) >= OLD_AFTER

/** "Now", "12 min", "3 h", "2 days": under the pin. */
internal fun Position.shortAge(now: Instant): String {
    val age = Duration.between(recordedAt, now)
    return when {
        age.toMinutes() < 2 -> "Now"
        age.toHours() < 1 -> "${age.toMinutes()} min"
        age.toDays() < 1 -> "${age.toHours()} h"
        age.toDays() == 1L -> "1 day"
        else -> "${age.toDays()} days"
    }
}

internal fun Position.ageLine(now: Instant): String {
    val age = shortAge(now)
    return when {
        age == "Now" -> age
        isOld(now) -> "Last seen here $age ago"
        else -> "$age ago"
    }
}

internal fun Position.accuracyLine(): String? = accuracyM?.let {
    if (it <
        1000
    ) {
        "Accurate to about ${it.roundToInt().coerceAtLeast(1)} m"
    } else {
        "Accurate to about ${(it / 1000).roundToInt()} km"
    }
}

internal data class MapBounds(val south: Double, val west: Double, val north: Double, val east: Double)

/** The area showing all [positions] with their accuracy circles, or null when there are none. */
internal fun boundsOf(positions: List<Position>): MapBounds? {
    if (positions.isEmpty()) return null
    val boxes = positions.map { p ->
        val radius = maxOf(MIN_RADIUS_M, p.accuracyM ?: 0.0)
        val dLat = radius / METERS_PER_DEGREE
        val dLon = dLat / cos(Math.toRadians(p.lat)).coerceAtLeast(0.01)
        MapBounds(p.lat - dLat, p.lon - dLon, p.lat + dLat, p.lon + dLon)
    }
    return MapBounds(
        south = boxes.minOf { it.south }.coerceAtLeast(-85.0),
        west = boxes.minOf { it.west }.coerceAtLeast(-180.0),
        north = boxes.maxOf { it.north }.coerceAtMost(85.0),
        east = boxes.maxOf { it.east }.coerceAtMost(180.0),
    )
}

/** The accuracy circle as (lon, lat) points, closed. */
internal fun circle(position: Position, points: Int = 64): List<Pair<Double, Double>> {
    val dLat = (position.accuracyM ?: 0.0) / METERS_PER_DEGREE
    val dLon = dLat / cos(Math.toRadians(position.lat)).coerceAtLeast(0.01)
    return (0..points).map { i ->
        val angle = 2 * Math.PI * (i % points) / points
        (position.lon + dLon * cos(angle)) to (position.lat + dLat * kotlin.math.sin(angle))
    }
}
