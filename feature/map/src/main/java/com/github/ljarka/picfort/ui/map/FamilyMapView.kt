package com.github.ljarka.picfort.ui.map

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import androidx.annotation.ColorInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.ljarka.picfort.core.model.MapNote
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.expressions.Expression.concat
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.switchCase
import org.maplibre.android.style.expressions.Expression.toString
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.fillOpacity
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconSize
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.symbolSortKey
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

private const val LIGHT_STYLE = "https://tiles.openfreemap.org/styles/positron"
private const val DARK_STYLE = "https://tiles.openfreemap.org/styles/dark"
private const val RETRY_STYLE_MS = 60_000L
internal const val MOVE_MS = 600

private const val PINS = "picfort-pins"
private const val CIRCLE = "picfort-accuracy"
private const val CIRCLE_LINE = "picfort-accuracy-line"
private const val HERE = "picfort-here"
private const val MEMBER_ID = "member"
private const val IMAGE = "image"
private const val ORDER = "order"

private const val NOTES = "picfort-notes"
private const val SELECTED_NOTE = "picfort-selected-note"
private const val NOTE_ID = "note"
private const val NOTE_IMAGE = "picfort-note-"
private const val NOTE_PHOTO = "picfort-photo-"
private const val CLUSTER_IMAGE = "picfort-pile-"
private const val CLUSTER_COUNT = "point_count"

/** Notes and photos a few meters apart are still separate here. */
internal const val MAX_ZOOM = 19

/** A member's pin; a higher [order] is drawn on top. */
internal class MapPin(val memberId: String, val position: Position, val image: Bitmap, val order: Int)

internal class AccuracyCircle(val position: Position, @ColorInt val color: Int)

internal data class HereDot(val position: Position, @ColorInt val color: Int)

/** Where the camera goes; a new [key] moves it, the same key leaves the map where the user dragged it. */
internal class CameraTarget(val key: String, val bounds: MapBounds)

/** The Wall's notes on the map (T-154), apart from the [selected] one, which is bigger and on top. */
internal class NoteMarkers(
    val notes: List<MapNote>,
    val selected: MapNote?,
    val look: NoteLook,
    /** Author badge per note id. */
    val authors: Map<Int, NoteAuthor>,
    /** The selected note was tapped, not opened from elsewhere: the map moves only if its card would hide it. */
    val tapped: Boolean,
    /** The post's picture, small; null when it can't be loaded. */
    val photo: suspend (url: String) -> Bitmap?,
    /** One note, or several at the same place. */
    val onClick: (List<Int>) -> Unit,
)

/** Space covered by what lies over the map, in px. */
internal data class MapInsets(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * MapLibre with OpenFreeMap tiles (ADR 0027). Pins are drawn on the phone: the tile server only sees
 * which area is viewed. MapLibre uses its own HTTP client, without our token or key.
 */
@Composable
internal fun FamilyMapView(
    pins: List<MapPin>,
    notes: NoteMarkers,
    photos: PhotoMarkers,
    circle: AccuracyCircle?,
    /** Where this phone is: a dot under the pins. */
    here: HereDot?,
    camera: CameraTarget?,
    insets: MapInsets,
    dark: Boolean,
    onPinClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnPinClick by rememberUpdatedState(onPinClick)
    val currentNotes by rememberUpdatedState(notes)
    val currentPhotos by rememberUpdatedState(photos)
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val notePhotos = remember { mutableStateMapOf<Int, Bitmap>() }
    val withPhoto = notePhotos.keys.toSet()
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var styleFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var shownCamera by rememberSaveable { mutableStateOf<String?>(null) }
    // Coming back from a photo or the Wall finds the map where it was: latitude, longitude, zoom, then padding.
    var place by rememberSaveable { mutableStateOf<DoubleArray?>(null) }
    val photoLayer = remember { PhotoLayer(density, scope) { currentPhotos } }

    val mapView = remember {
        MapLibre.getInstance(context)
        HttpRequestUtil.setLogEnabled(false) // tile addresses tell where the map is
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true) // moves and clips with the Compose screen around it
            .compassEnabled(false)
            .rotateGesturesEnabled(false)
            .tiltGesturesEnabled(false)
            // The attribution is a text on the screen instead.
            .attributionEnabled(false)
            .logoEnabled(false)
        MapView(context, options).apply {
            onCreate(null)
            addOnDidFailLoadingMapListener { styleFailed = true }
            // Asked only for markers on screen, so only their photos are loaded.
            addOnStyleImageMissingListener { name ->
                val into = map?.style ?: return@addOnStyleImageMissingListener
                if (photoLayer.onImageMissing(into, name)) return@addOnStyleImageMissingListener
                val markers = currentNotes
                if (name.startsWith(CLUSTER_IMAGE)) {
                    val count = name.removePrefix(CLUSTER_IMAGE).toDoubleOrNull()?.toInt() ?: 0
                    into.addImage(name, drawNote(markers.look, density, count = if (count > 99) "99+" else "$count"))
                    return@addOnStyleImageMissingListener
                }
                when {
                    name.startsWith(NOTE_PHOTO) -> {
                        val id = noteIdFrom(name, NOTE_PHOTO)
                        into.addImage(
                            name,
                            drawNote(markers.look, density, photo = notePhotos[id], author = markers.authors[id]),
                        )
                    }

                    name.startsWith(NOTE_IMAGE) -> {
                        val id = noteIdFrom(name, NOTE_IMAGE)
                        into.addImage(name, drawNote(markers.look, density, author = markers.authors[id]))
                        val url = (markers.notes + listOfNotNull(markers.selected)).firstOrNull {
                            it.id == id
                        }?.photoUrl
                        // A replaced image isn't always drawn again, so a loaded photo gets its own name.
                        if (id != null && url != null && id !in notePhotos) {
                            scope.launch { markers.photo(url)?.let { notePhotos[id] = it } }
                        }
                    }
                }
            }
            getMapAsync { ready ->
                place?.let {
                    ready.cameraPosition = CameraPosition.Builder().target(LatLng(it[0], it[1])).zoom(it[2])
                        .padding(it.copyOfRange(3, it.size)).build()
                }
                ready.addOnCameraIdleListener {
                    if (shownCamera == null) return@addOnCameraIdleListener
                    val at = ready.cameraPosition
                    val padding = at.padding ?: DoubleArray(4)
                    at.target?.let { place = doubleArrayOf(it.latitude, it.longitude, at.zoom, *padding) }
                }
                ready.addOnMapClickListener { at ->
                    val point: PointF = ready.projection.toScreenLocation(at)
                    val member = ready.queryRenderedFeatures(point, PINS).firstOrNull { feature ->
                        val tip = (feature.geometry() as? Point)
                            ?.let { ready.projection.toScreenLocation(LatLng(it.latitude(), it.longitude())) }
                        tip != null && hitsPin((point.x - tip.x) / density, (point.y - tip.y) / density)
                    }
                    if (member != null) {
                        currentOnPinClick(member.getStringProperty(MEMBER_ID))
                    } else {
                        val note = ready.queryRenderedFeatures(point, NOTES).firstOrNull()
                        if (note == null) return@addOnMapClickListener photoLayer.onTap(ready, point)
                        ready.onNoteClick(note, currentNotes)
                    }
                    true
                }
                map = ready
            }
        }
    }
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            // Leaving the screen can come before the lifecycle's own events.
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(map, dark, attempt) {
        val ready = map ?: return@LaunchedEffect
        style = null
        styleFailed = false
        ready.setStyle(if (dark) DARK_STYLE else LIGHT_STYLE) { style = it.withFamilyLayers(photoLayer) }
    }
    LaunchedEffect(map, styleFailed) {
        if (!styleFailed) return@LaunchedEffect
        // Tiles can't be reached: the pins still show, on an empty background.
        if (style == null) map?.setStyle(emptyStyle(dark)) { style = it.withFamilyLayers(photoLayer) }
        delay(RETRY_STYLE_MS)
        attempt++
    }

    LaunchedEffect(style, pins) {
        val ready = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        pins.forEach { ready.addImage(imageName(it.memberId), it.image) }
        ready.getSourceAs<GeoJsonSource>(PINS)?.setGeoJson(
            FeatureCollection.fromFeatures(
                pins.map { pin ->
                    Feature.fromGeometry(Point.fromLngLat(pin.position.lon, pin.position.lat)).apply {
                        addStringProperty(MEMBER_ID, pin.memberId)
                        addStringProperty(IMAGE, imageName(pin.memberId))
                        addNumberProperty(ORDER, pin.order)
                    }
                },
            ),
        )
    }
    LaunchedEffect(style, notes.notes, notes.authors, withPhoto) {
        val ready = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        ready.getSourceAs<GeoJsonSource>(NOTES)
            ?.setGeoJson(
                FeatureCollection.fromFeatures(
                    notes.notes.map { noteFeature(it, withPhoto, notes.authors[it.id]) },
                ),
            )
    }
    LaunchedEffect(style, photos.photos) { if (style != null) photoLayer.show(photos.photos) }
    LaunchedEffect(style, notes.selected, notes.authors, withPhoto) {
        val ready = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        ready.getSourceAs<GeoJsonSource>(SELECTED_NOTE)
            ?.setGeoJson(
                FeatureCollection.fromFeatures(
                    listOfNotNull(notes.selected).map {
                        noteFeature(it, withPhoto, notes.authors[it.id])
                    },
                ),
            )
    }
    LaunchedEffect(style, circle) {
        val ready = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val features = listOfNotNull(
            circle?.let { c ->
                Feature.fromGeometry(
                    Polygon.fromLngLats(listOf(circle(c.position).map { (lon, lat) -> Point.fromLngLat(lon, lat) })),
                )
            },
        )
        ready.getSourceAs<GeoJsonSource>(CIRCLE)?.setGeoJson(FeatureCollection.fromFeatures(features))
        if (circle != null) {
            ready.getLayer(CIRCLE)?.setProperties(fillColor(circle.color))
            ready.getLayer(CIRCLE_LINE)?.setProperties(lineColor(circle.color))
        }
    }
    LaunchedEffect(style, here) {
        val ready = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        val dots = listOfNotNull(here?.let { Feature.fromGeometry(Point.fromLngLat(it.position.lon, it.position.lat)) })
        ready.getSourceAs<GeoJsonSource>(HERE)?.setGeoJson(FeatureCollection.fromFeatures(dots))
        if (here != null) ready.getLayer(HERE)?.setProperties(circleColor(here.color))
    }
    LaunchedEffect(map, camera?.key) {
        val ready = map ?: return@LaunchedEffect
        val target = camera?.takeIf { it.key != shownCamera } ?: return@LaunchedEffect
        val bounds = with(target.bounds) {
            LatLngBounds.Builder().include(LatLng(south, west)).include(LatLng(north, east)).build()
        }
        val update =
            CameraUpdateFactory.newLatLngBounds(bounds, insets.left, insets.top, insets.right, insets.bottom)
        if (shownCamera == null) ready.moveCamera(update) else ready.animateCamera(update, MOVE_MS)
        shownCamera = target.key
    }

    LaunchedEffect(map, notes.selected?.id) {
        val ready = map ?: return@LaunchedEffect
        val note = notes.selected?.takeIf { notes.tapped } ?: return@LaunchedEffect
        val at = ready.projection.toScreenLocation(LatLng(note.lat, note.lon))
        val hiddenBy = at.y - (mapView.height - insets.bottom - 40 * density)
        if (hiddenBy > 0) {
            val center = ready.projection.fromScreenLocation(PointF(mapView.width / 2f, mapView.height / 2f + hiddenBy))
            ready.animateCamera(CameraUpdateFactory.newLatLng(center), MOVE_MS)
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun noteIdFrom(name: String, prefix: String): Int? =
    name.removePrefix(prefix).substringBefore(':').toIntOrNull()

private fun noteFeature(note: MapNote, withPhoto: Set<Int>, author: NoteAuthor?): Feature {
    val authorTag = author?.let { ":${it.color}_${it.initials}_${if (it.photo != null) 1 else 0}" }.orEmpty()
    val image = when {
        note.photoUrl == null -> "$NOTE_IMAGE${note.id}$authorTag"

        note.id in withPhoto -> "$NOTE_PHOTO${note.id}$authorTag"

        // Drawn as text until the photo is loaded.
        else -> "$NOTE_IMAGE${note.id}$authorTag"
    }
    return Feature.fromGeometry(Point.fromLngLat(note.lon, note.lat)).apply {
        addNumberProperty(NOTE_ID, note.id)
        addStringProperty(IMAGE, image)
    }
}

/** One note or a pile at one place opens; a pile of notes around zooms in until it falls apart. */
private fun MapLibreMap.onNoteClick(feature: Feature, markers: NoteMarkers) {
    if (!feature.hasProperty(CLUSTER_COUNT)) {
        markers.onClick(listOf(feature.getNumberProperty(NOTE_ID).toInt()))
        return
    }
    val source = style?.getSourceAs<GeoJsonSource>(NOTES) ?: return
    val ids = source.getClusterLeaves(feature, Long.MAX_VALUE, 0).features().orEmpty()
        .map { it.getNumberProperty(NOTE_ID).toInt() }.toSet()
    val inside = markers.notes.filter { it.id in ids }
    if (sameSpot(inside)) {
        markers.onClick(inside.map { it.id })
        return
    }
    val at = feature.geometry() as? Point ?: return
    val zoom = source.getClusterExpansionZoom(feature).toDouble()
    animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(at.latitude(), at.longitude()), zoom), MOVE_MS)
}

private fun imageName(memberId: String) = "picfort-pin-$memberId"

private fun emptyStyle(dark: Boolean): Style.Builder {
    val color = if (dark) "#1B212C" else "#EEEADF"
    return Style.Builder().fromJson(
        """{"version":8,"sources":{},"layers":[{"id":"background","type":"background",""" +
            """"paint":{"background-color":"$color"}}]}""",
    )
}

private fun Style.withFamilyLayers(photos: PhotoLayer): Style = apply {
    addSource(GeoJsonSource(CIRCLE))
    addSource(GeoJsonSource(PINS))
    addSource(GeoJsonSource(HERE))
    addSource(
        GeoJsonSource(
            NOTES,
            GeoJsonOptions().withCluster(true).withClusterRadius(48).withClusterMaxZoom(MAX_ZOOM)
                .withMaxZoom(MAX_ZOOM + 1),
        ),
    )
    addSource(GeoJsonSource(SELECTED_NOTE))
    addLayer(FillLayer(CIRCLE, CIRCLE).withProperties(fillOpacity(0.15f)))
    addLayer(LineLayer(CIRCLE_LINE, CIRCLE).withProperties(lineOpacity(0.5f), lineWidth(2f)))
    photos.addTo(this)
    addLayer(
        SymbolLayer(NOTES, NOTES).withProperties(
            iconImage(
                switchCase(
                    has(CLUSTER_COUNT),
                    concat(literal(CLUSTER_IMAGE), toString(get(CLUSTER_COUNT))),
                    get(IMAGE),
                ),
            ),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ),
    )
    addLayer(
        CircleLayer(HERE, HERE).withProperties(
            circleRadius(8f),
            circleStrokeWidth(3f),
            circleStrokeColor(Color.WHITE),
        ),
    )
    addLayer(
        SymbolLayer(PINS, PINS).withProperties(
            iconImage(get(IMAGE)),
            iconAnchor(Property.ICON_ANCHOR_TOP),
            iconOffset(arrayOf(0f, -PIN_TIP_DP)),
            // Nobody disappears when two people are at the same place.
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
            symbolSortKey(get(ORDER)),
        ),
    )
    // Over the people: a note is written where its author stands.
    addLayer(
        SymbolLayer(SELECTED_NOTE, SELECTED_NOTE).withProperties(
            iconImage(get(IMAGE)),
            iconSize(1.3f),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ),
    )
}
