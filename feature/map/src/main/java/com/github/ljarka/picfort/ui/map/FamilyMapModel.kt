package com.github.ljarka.picfort.ui.map

import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.MapNote
import com.github.ljarka.picfort.core.model.MapPhoto
import com.github.ljarka.picfort.core.ui.avatar.UNKNOWN_MEMBER_COLOR
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val METERS_PER_DEGREE = 111_320.0

/** Around a pin at least this much is visible: street level, not the maximum zoom. */
private const val MIN_RADIUS_M = 300.0

/** From this age a position is "last seen": grey pin. */
private val OLD_AFTER: Duration = Duration.ofHours(1)

/** A member on the map; [position] is null when they don't share. */
internal data class MapMember(val member: FamilyMember, val position: Position?)

/** Notes this close together are one place: zooming in would never take them apart. */
private const val SAME_SPOT_M = 20.0

/** What the camera was last told to show. A new [seq] moves it there again after the user dragged the map. */
internal data class MapFocus(
    val memberId: String? = null,
    val noteId: Int? = null,
    val here: Boolean = false,
    val seq: Int = 0,
)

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
    /** Wall posts with a place (T-154); null while unknown and on a server too old for them. */
    val notes: List<MapNote>? = null,
    val notesFailed: Boolean = false,
    val showNotes: Boolean = true,
    /** The tapped notes: one, or several at the same place; [noteIndex] is the one on the card. */
    val noteIds: List<Int> = emptyList(),
    val noteIndex: Int = 0,
    val showPhotos: Boolean = false,
    /** My best photos to show (T-153): all, or those with the selected person in them. Null while loading or off. */
    val photos: List<MapPhoto>? = null,
    val photosFailed: Boolean = false,
    /** Members linked to a person in my Immich, whose photos can be found. */
    val linkedIds: Set<String> = emptySet(),
    val focus: MapFocus = MapFocus(),
    /** Where this phone is, after "My location" was tapped. Never sent anywhere. */
    val here: Position? = null,
    val locating: Boolean = false,
    val hereFailed: Boolean = false,
) {
    val photosLoading: Boolean get() = showPhotos && photos == null && !photosFailed
    val noPhotos: Boolean get() = showPhotos && !photosFailed && selectedId == null && photos?.isEmpty() == true

    /** Nothing of theirs is on the map. */
    val dimmedIds: Set<String>
        get() = members.filter { it.position == null && !(showPhotos && it.member.id in linkedIds) }
            .mapTo(HashSet()) { it.member.id }

    /** The notes at the tapped place that still exist. */
    val tappedNotes: List<MapNote> get() = noteIds.mapNotNull { id -> notes?.firstOrNull { it.id == id } }
    val selectedNote: MapNote? get() = tappedNotes.let { it.getOrNull(noteIndex) ?: it.lastOrNull() }

    /** The selected note has its own marker, also when the others are hidden. */
    val otherNotes: List<MapNote>
        get() = if (showNotes) notes.orEmpty().filter { it.id != selectedNote?.id } else emptyList()

    fun authorOf(note: MapNote): FamilyMember = members.firstOrNull { it.member.id == note.authorId }?.member
        ?: FamilyMember(note.authorId, note.authorName, avatarUrl = null, color = UNKNOWN_MEMBER_COLOR)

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

internal fun sameSpot(notes: List<MapNote>): Boolean = closeTogether(notes.map { it.lat to it.lon })

/** [places] as (lat, lon). */
internal fun closeTogether(places: List<Pair<Double, Double>>): Boolean {
    val first = places.firstOrNull() ?: return true
    return places.all { (lat, lon) -> metersBetween(first.first, first.second, lat, lon) <= SAME_SPOT_M }
}

/** Good enough for a few kilometers. */
private fun metersBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double = hypot(
    (lat2 - lat1) * METERS_PER_DEGREE,
    (lon2 - lon1) * METERS_PER_DEGREE * cos(Math.toRadians(lat1)),
)

/** Where the camera goes for the state's focus; null keeps the map where it is. */
internal fun FamilyMapUi.camera(): CameraTarget? {
    val everyone = boundsOf(onMap.map { checkNotNull(it.position) })
        // Nobody shares: the notes, or else the photos, are all there is to see.
        ?: if (nobodyShares) boundsOf(otherNotes.map { it.position }) ?: photoBounds() else null
    val note = focus.noteId?.let { id -> notes?.firstOrNull { it.id == id } }
    val member = members.firstOrNull { it.member.id == focus.memberId }
    val bounds = when {
        focus.here -> here?.let { boundsOf(listOf(it)) }

        note != null -> boundsOf(listOf(note.position))

        // Opened at a note that is still loading; if it's gone, everyone is a good start.
        focus.noteId != null && notes == null && !notesFailed -> null

        // Someone who doesn't share: the photos they are in; without any the map stays where it is.
        member != null -> member.position?.let { boundsOf(listOf(it)) } ?: photoBounds()

        else -> everyone
    }
    return bounds?.let { CameraTarget("${focus.seq}-${note?.id ?: member?.member?.id}", it) }
}

private fun FamilyMapUi.photoBounds() =
    photos?.let { all -> boundsOf(all.map { Position(it.lat, it.lon, null, Instant.EPOCH) }) }

/** What the selected person's card says about their photos; null while off, loading or failed. */
internal fun FamilyMapUi.photoLine(): String? = when {
    !showPhotos || selected == null -> null
    selectedId !in linkedIds -> "Not linked to your Immich people"
    photosFailed || photos == null -> null
    photos.isEmpty() -> "No best photos with a location"
    photos.size == 1 -> "1 best photo on the map"
    else -> "${photos.size} best photos on the map"
}

internal val MapNote.position: Position get() = Position(lat, lon, null, created)

/** "Today, 14:05", "Yesterday, 9:30", "3 Oct 2025". */
internal fun noteDate(created: Instant, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
    val at = created.atZone(zone)
    val time = DateTimeFormatter.ofPattern("H:mm", Locale.ENGLISH).format(at)
    return when (ChronoUnit.DAYS.between(at.toLocalDate(), now.atZone(zone).toLocalDate())) {
        0L -> "Today, $time"
        1L -> "Yesterday, $time"
        else -> DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).format(at)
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
