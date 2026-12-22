package com.github.ljarka.picfort.ui.map

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.annotation.ColorInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.fillOpacity
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.symbolSortKey
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

private const val LIGHT_STYLE = "https://tiles.openfreemap.org/styles/positron"
private const val DARK_STYLE = "https://tiles.openfreemap.org/styles/dark"
private const val RETRY_STYLE_MS = 60_000L
private const val MOVE_MS = 600

private const val PINS = "picfort-pins"
private const val CIRCLE = "picfort-accuracy"
private const val CIRCLE_LINE = "picfort-accuracy-line"
private const val MEMBER_ID = "member"
private const val IMAGE = "image"
private const val ORDER = "order"

/** A member's pin; a higher [order] is drawn on top. */
internal class MapPin(val memberId: String, val position: Position, val image: Bitmap, val order: Int)

internal class AccuracyCircle(val position: Position, @ColorInt val color: Int)

/** Where the camera goes; a new [key] moves it, the same key leaves the map where the user dragged it. */
internal class CameraTarget(val key: Any, val bounds: MapBounds)

/** Space covered by what lies over the map, in px. */
internal data class MapInsets(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * MapLibre with OpenFreeMap tiles (ADR 0027). Pins are drawn on the phone: the tile server only sees
 * which area is viewed. MapLibre uses its own HTTP client, without our token or key.
 */
@Composable
internal fun FamilyMapView(
    pins: List<MapPin>,
    circle: AccuracyCircle?,
    camera: CameraTarget?,
    insets: MapInsets,
    dark: Boolean,
    onPinClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnPinClick by rememberUpdatedState(onPinClick)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var styleFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var shownCamera by remember { mutableStateOf<Any?>(null) }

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
            getMapAsync { ready ->
                ready.addOnMapClickListener { at ->
                    val point: PointF = ready.projection.toScreenLocation(at)
                    val id = ready.queryRenderedFeatures(point, PINS).firstOrNull()?.getStringProperty(MEMBER_ID)
                    id?.let(currentOnPinClick)
                    id != null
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
        ready.setStyle(if (dark) DARK_STYLE else LIGHT_STYLE) { style = it.withFamilyLayers() }
    }
    LaunchedEffect(map, styleFailed) {
        if (!styleFailed) return@LaunchedEffect
        // Tiles can't be reached: the pins still show, on an empty background.
        if (style == null) map?.setStyle(emptyStyle(dark)) { style = it.withFamilyLayers() }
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
    LaunchedEffect(map, camera?.key) {
        val ready = map ?: return@LaunchedEffect
        val target = camera ?: return@LaunchedEffect
        val bounds = with(target.bounds) {
            LatLngBounds.Builder().include(LatLng(south, west)).include(LatLng(north, east)).build()
        }
        val update =
            CameraUpdateFactory.newLatLngBounds(bounds, insets.left, insets.top, insets.right, insets.bottom)
        if (shownCamera == null) ready.moveCamera(update) else ready.animateCamera(update, MOVE_MS)
        shownCamera = target.key
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun imageName(memberId: String) = "picfort-pin-$memberId"

private fun emptyStyle(dark: Boolean): Style.Builder {
    val color = if (dark) "#1B212C" else "#EEEADF"
    return Style.Builder().fromJson(
        """{"version":8,"sources":{},"layers":[{"id":"background","type":"background",""" +
            """"paint":{"background-color":"$color"}}]}""",
    )
}

private fun Style.withFamilyLayers(): Style = apply {
    addSource(GeoJsonSource(CIRCLE))
    addSource(GeoJsonSource(PINS))
    addLayer(FillLayer(CIRCLE, CIRCLE).withProperties(fillOpacity(0.15f)))
    addLayer(LineLayer(CIRCLE_LINE, CIRCLE).withProperties(lineOpacity(0.5f), lineWidth(2f)))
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
}
