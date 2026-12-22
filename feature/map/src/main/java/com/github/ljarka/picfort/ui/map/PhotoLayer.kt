package com.github.ljarka.picfort.ui.map

import android.graphics.Bitmap
import android.graphics.PointF
import com.github.ljarka.picfort.core.model.MapPhoto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.expressions.Expression.concat
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.switchCase
import org.maplibre.android.style.expressions.Expression.toString
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

private const val PHOTOS = "picfort-best"
private const val PHOTO_ID = "id"
private const val WAITING_IMAGE = "picfort-best-waiting-"
private const val LOADED_IMAGE = "picfort-best-loaded-"
private const val PILE_IMAGE = "picfort-best-pile-"
private const val COUNT = "point_count_abbreviated"

/** Thumbnails kept in the map's memory; far more than fit on a screen. */
private const val MAX_THUMBNAILS = 300

/** Thumbnails arriving together are drawn together. */
private const val REDRAW_MS = 100L

/** The best photos on the map (T-153). */
internal class PhotoMarkers(
    val photos: List<MapPhoto>,
    val look: NoteLook,
    /** A photo's small picture; null when it can't be loaded. */
    val thumbnail: suspend (url: String) -> Bitmap?,
    /** One photo, or several at the same place. */
    val onClick: (ids: List<String>) -> Unit,
)

/**
 * Draws [PhotoMarkers]. There can be thousands, so a loaded thumbnail doesn't touch the photos' source
 * (it would be clustered again): only the layer's rule for which picture to draw changes.
 */
internal class PhotoLayer(
    private val density: Float,
    private val scope: CoroutineScope,
    private val markers: () -> PhotoMarkers,
) {
    private var style: Style? = null
    private var byId = emptyMap<String, MapPhoto>()
    private val loading = HashSet<String>()

    /** Oldest first. */
    private val loaded = LinkedHashSet<String>()
    private var redraw: Job? = null

    fun addTo(newStyle: Style) {
        loading.clear()
        loaded.clear()
        newStyle.addSource(
            GeoJsonSource(
                PHOTOS,
                GeoJsonOptions().withCluster(true).withClusterRadius(48).withClusterMaxZoom(MAX_ZOOM)
                    .withMaxZoom(MAX_ZOOM + 1),
            ),
        )
        newStyle.addLayer(
            SymbolLayer(PHOTOS, PHOTOS)
                .withProperties(iconImage(imageRule()), iconAllowOverlap(true), iconIgnorePlacement(true)),
        )
        style = newStyle
    }

    suspend fun show(photos: List<MapPhoto>) {
        val into = style?.takeIf { it.isFullyLoaded } ?: return
        val (ids, features) = withContext(Dispatchers.Default) {
            photos.associateBy { it.id } to FeatureCollection.fromFeatures(
                photos.map { photo ->
                    Feature.fromGeometry(Point.fromLngLat(photo.lon, photo.lat))
                        .apply { addStringProperty(PHOTO_ID, photo.id) }
                },
            )
        }
        if (into != style || !into.isFullyLoaded) return
        byId = ids
        into.getSourceAs<GeoJsonSource>(PHOTOS)?.setGeoJson(features)
    }

    /** MapLibre asks for pictures of what is on screen; false when [name] isn't a photo's. */
    fun onImageMissing(into: Style, name: String): Boolean {
        val look = markers().look
        when {
            name.startsWith(PILE_IMAGE) -> {
                val count = name.removePrefix(PILE_IMAGE)
                into.addImage(name, drawPhotoPile(look, density, count.toDoubleOrNull()?.toInt()?.toString() ?: count))
            }

            name.startsWith(WAITING_IMAGE) -> {
                into.addImage(name, drawPhoto(look, density, photo = null))
                load(into, name.removePrefix(WAITING_IMAGE))
            }

            else -> return false
        }
        return true
    }

    private fun load(into: Style, id: String) {
        val url = byId[id]?.thumbnailUrl ?: return
        if (!loading.add(id)) return
        scope.launch {
            val picture = markers().thumbnail(url)
            if (into != style || !into.isFullyLoaded) return@launch
            loading -= id
            if (picture == null) return@launch
            into.addImage(LOADED_IMAGE + id, drawPhoto(markers().look, density, picture))
            loaded += id
            if (redraw?.isActive != true) {
                redraw = scope.launch {
                    delay(REDRAW_MS)
                    redrawWithLoaded()
                }
            }
        }
    }

    private fun redrawWithLoaded() {
        val into = style?.takeIf { it.isFullyLoaded } ?: return
        val old = loaded.take((loaded.size - MAX_THUMBNAILS).coerceAtLeast(0))
        loaded -= old.toSet()
        into.getLayer(PHOTOS)?.setProperties(iconImage(imageRule()))
        // Asked for again when they are back on screen.
        old.forEach {
            into.removeImage(LOADED_IMAGE + it)
            into.removeImage(WAITING_IMAGE + it)
        }
    }

    private fun imageRule(): Expression {
        val pile = concat(literal(PILE_IMAGE), toString(get(COUNT)))
        val waiting = concat(literal(WAITING_IMAGE), get(PHOTO_ID))
        if (loaded.isEmpty()) return switchCase(has(COUNT), pile, waiting)
        return switchCase(
            has(COUNT),
            pile,
            Expression.`in`(get(PHOTO_ID), literal(loaded.toTypedArray<Any>())),
            concat(literal(LOADED_IMAGE), get(PHOTO_ID)),
            waiting,
        )
    }

    /** One photo or a pile at one place opens; a pile of photos around zooms in. False: no photo there. */
    fun onTap(map: MapLibreMap, point: PointF): Boolean {
        val feature = map.queryRenderedFeatures(point, PHOTOS).firstOrNull() ?: return false
        if (!feature.hasProperty(COUNT)) {
            markers().onClick(listOf(feature.getStringProperty(PHOTO_ID)))
            return true
        }
        val source = style?.getSourceAs<GeoJsonSource>(PHOTOS) ?: return false
        val inside = source.getClusterLeaves(feature, Long.MAX_VALUE, 0).features().orEmpty()
            .mapTo(HashSet()) { it.getStringProperty(PHOTO_ID) }
        // In the order of the list: newest first.
        val photos = byId.values.filter { it.id in inside }
        val at = feature.geometry() as? Point ?: return false
        val zoom = source.getClusterExpansionZoom(feature).toDouble()
        if (zoom > MAX_ZOOM || closeTogether(photos.map { it.lat to it.lon })) {
            markers().onClick(photos.map { it.id })
        } else {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(at.latitude(), at.longitude()), zoom), MOVE_MS)
        }
        return true
    }
}
