package com.orlandonell.tailtrack.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.orlandonell.tailtrack.BuildConfig
import com.orlandonell.tailtrack.data.NearbyAircraft
import com.orlandonell.tailtrack.model.Airport
import com.orlandonell.tailtrack.model.TrackPoint
import com.orlandonell.tailtrack.ui.theme.Palette
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** Everything one map draws. Pure data, so the same map serves live tracking, flight detail and replay. */
data class MapContent(
    val track: List<TrackPoint> = emptyList(),
    val plannedRoute: List<Pair<Double, Double>> = emptyList(),
    val airports: List<Airport> = emptyList(),
    /** Aircraft marker: lat, lon, heading degrees. */
    val aircraft: Triple<Double, Double, Double>? = null,
    val nearby: List<NearbyAircraft> = emptyList(),
)

object MapStyles {
    /** Keyless vector style (OpenStreetMap data via OpenFreeMap). */
    const val STANDARD = "https://tiles.openfreemap.org/styles/liberty"

    val satelliteAvailable: Boolean get() = BuildConfig.SATELLITE_TILE_URL.isNotBlank()

    /** A raster style over the configured satellite tile template; falls back to standard when none is configured. */
    fun satelliteJson(): String = JSONObject(
        """{"version":8,"glyphs":"https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf","sources":{"sat":{"type":"raster","tileSize":256,"tiles":["${BuildConfig.SATELLITE_TILE_URL}"],
        "attribution":"${BuildConfig.SATELLITE_ATTRIBUTION}"}},"layers":[{"id":"sat","type":"raster","source":"sat"}]}""".trimIndent()
    ).toString()
}

private const val SRC_TRACK = "track"; private const val SRC_GAP = "gap"; private const val SRC_PLAN = "plan"
private const val SRC_APT = "apt"; private const val SRC_AC = "ac"; private const val SRC_NEAR = "near"
private const val IMG_PLANE = "plane"; private const val IMG_TRAFFIC = "traffic"

private fun planeBitmap(size: Int, fill: Int, stroke: Int): Bitmap {
    // Material "flight" glyph, pointing north.
    val path = androidx.core.graphics.PathParser.createPathFromPathData(
        "M21,16v-2l-8,-5V3.5c0,-0.83 -0.67,-1.5 -1.5,-1.5S10,2.67 10,3.5V9l-8,5v2l8,-2.5V19l-2,1.5V22l3.5,-1l3.5,1v-1.5L13,19v-5.5L21,16z")
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val s = size / 24f
    c.scale(s, s)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.color = stroke; p.strokeJoin = Paint.Join.ROUND
    c.drawPath(path, p)
    p.style = Paint.Style.FILL; p.color = fill
    c.drawPath(path, p)
    return bmp
}

/**
 * A MapLibre map hosted in Compose. [content] is re-applied whenever it changes; the camera follows the
 * aircraft when [follow] is true, otherwise it frames the whole track once.
 */
@Composable
fun TailMap(
    content: MapContent,
    modifier: Modifier = Modifier,
    satellite: Boolean = false,
    follow: Boolean = false,
    accentArgb: Int = 0xFFF05421.toInt(),
    onUserGesture: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember { MapLibre.getInstance(context); MapView(context) }
    val latest = rememberUpdatedState(content)
    val latestFollow = rememberUpdatedState(follow)
    val holder = remember { arrayOf<MapLibreMap?>(null, null) }  // [map, style]
    val framed = remember { booleanArrayOf(false) }

    fun render() {
        val map = holder[0] ?: return
        val style = map.style ?: return
        applyContent(style, latest.value, accentArgb)
        val cs = latest.value
        val ac = cs.aircraft
        if (latestFollow.value && ac != null) {
            map.animateCamera(CameraUpdateFactory.newLatLng(LatLng(ac.first, ac.second)), 600)
        } else if (!framed[0]) {
            val pts = cs.track.map { LatLng(it.latitude, it.longitude) } + cs.plannedRoute.map { LatLng(it.first, it.second) } +
                cs.airports.map { LatLng(it.latitude, it.longitude) }
            if (pts.size >= 2) {
                val b = LatLngBounds.Builder().includes(pts).build()
                map.easeCamera(CameraUpdateFactory.newLatLngBounds(b, 90), 400); framed[0] = true
            } else if (pts.size == 1) { map.moveCamera(CameraUpdateFactory.newLatLngZoom(pts[0], 10.0)); framed[0] = true }
        }
    }

    fun loadStyle(map: MapLibreMap) {
        val builder = Style.Builder()
        val styled = if (satellite && MapStyles.satelliteAvailable) builder.fromJson(MapStyles.satelliteJson()) else builder.fromUri(MapStyles.STANDARD)
        map.setStyle(styled) { style ->
            style.addImage(IMG_PLANE, planeBitmap(96, accentArgb, AColor.WHITE))
            style.addImage(IMG_TRAFFIC, planeBitmap(48, 0xFF474747.toInt(), AColor.WHITE))
            holder[1] = null
            render()
        }
    }

    DisposableEffect(satellite) {
        holder[0]?.let { loadStyle(it) }
        onDispose {}
    }
    DisposableEffect(content, follow) { render(); onDispose {} }

    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        mapView.onCreate(null)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose { lifecycle.removeObserver(obs); mapView.onPause(); mapView.onStop(); mapView.onDestroy() }
    }

    Box(modifier.fillMaxSize()) {
        AndroidView(factory = {
            mapView.getMapAsync { map ->
                holder[0] = map
                map.uiSettings.isLogoEnabled = false
                map.uiSettings.isCompassEnabled = false
                map.uiSettings.isRotateGesturesEnabled = false
                map.uiSettings.isTiltGesturesEnabled = false
                map.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onUserGesture()
                }
                loadStyle(map)
            }
            mapView
        }, modifier = Modifier.fillMaxSize())
    }
}

private fun geoSource(style: Style, id: String): GeoJsonSource {
    (style.getSource(id) as? GeoJsonSource)?.let { return it }
    val s = GeoJsonSource(id)
    style.addSource(s)
    return s
}

private fun applyContent(style: Style, c: MapContent, accent: Int) {
    // Planned route (dotted).
    val plan = geoSource(style, SRC_PLAN)
    if (style.getLayer("plan-line") == null) style.addLayer(LineLayer("plan-line", SRC_PLAN).withProperties(
        PropertyFactory.lineColor(0xFF8A8D96.toInt()), PropertyFactory.lineWidth(2.5f),
        PropertyFactory.lineDasharray(arrayOf(0.5f, 2.5f)), PropertyFactory.lineCap("round")))
    plan.setGeoJson(if (c.plannedRoute.size > 1) FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(c.plannedRoute.map { Point.fromLngLat(it.second, it.first) })))
    else FeatureCollection.fromFeatures(emptyList<Feature>()))

    // Track: casing + banded colour + dashed gaps.
    val segments = TrackGeometry.segments(c.track)
    val trackSrc = geoSource(style, SRC_TRACK)
    val gapSrc = geoSource(style, SRC_GAP)
    if (style.getLayer("track-casing") == null) {
        style.addLayer(LineLayer("track-casing", SRC_TRACK).withProperties(
            PropertyFactory.lineColor(0x47000000), PropertyFactory.lineWidth(6f),
            PropertyFactory.lineCap("round"), PropertyFactory.lineJoin("round")))
        style.addLayer(LineLayer("track-line", SRC_TRACK).withProperties(
            PropertyFactory.lineColor(Expression.toColor(Expression.get("color"))), PropertyFactory.lineWidth(3.5f),
            PropertyFactory.lineCap("round"), PropertyFactory.lineJoin("round")))
        style.addLayer(LineLayer("gap-line", SRC_GAP).withProperties(
            PropertyFactory.lineColor(0xFF6B6E78.toInt()), PropertyFactory.lineWidth(2f),
            PropertyFactory.lineDasharray(arrayOf(3.5f, 3.5f))))
    }
    fun hex(i: Int) = "#%06X".format(0xFFFFFF and Palette.AltitudeBands[i].toArgbInt())
    trackSrc.setGeoJson(FeatureCollection.fromFeatures(segments.filterNot { it.isGap }.map { s ->
        Feature.fromGeometry(LineString.fromLngLats(s.coords.map { Point.fromLngLat(it.second, it.first) })).also { it.addStringProperty("color", hex(s.band)) }
    }))
    gapSrc.setGeoJson(FeatureCollection.fromFeatures(segments.filter { it.isGap }.map { s ->
        Feature.fromGeometry(LineString.fromLngLats(s.coords.map { Point.fromLngLat(it.second, it.first) }))
    }))

    // Airports.
    val apt = geoSource(style, SRC_APT)
    if (style.getLayer("apt-dot") == null) {
        style.addLayer(CircleLayer("apt-dot", SRC_APT).withProperties(
            PropertyFactory.circleRadius(5f), PropertyFactory.circleColor(0xFFFFFFFF.toInt()),
            PropertyFactory.circleStrokeColor(0xFF14161F.toInt()), PropertyFactory.circleStrokeWidth(2f)))
        style.addLayer(SymbolLayer("apt-label", SRC_APT).withProperties(
            PropertyFactory.textField(Expression.get("ident")), PropertyFactory.textSize(12f),
            PropertyFactory.textOffset(arrayOf(0f, 1.2f)), PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
            PropertyFactory.textColor(0xFF14161F.toInt()), PropertyFactory.textHaloColor(0xFFFFFFFF.toInt()),
            PropertyFactory.textHaloWidth(1.5f), PropertyFactory.textAllowOverlap(true)))
    }
    apt.setGeoJson(FeatureCollection.fromFeatures(c.airports.map { a ->
        Feature.fromGeometry(Point.fromLngLat(a.longitude, a.latitude)).also { it.addStringProperty("ident", a.ident) }
    }))

    // Nearby traffic.
    val near = geoSource(style, SRC_NEAR)
    if (style.getLayer("near-icon") == null) style.addLayer(SymbolLayer("near-icon", SRC_NEAR).withProperties(
        PropertyFactory.iconImage(IMG_TRAFFIC), PropertyFactory.iconRotate(Expression.get("bearing")),
        PropertyFactory.iconRotationAlignment("map"), PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconSize(0.7f),
        PropertyFactory.textField(Expression.get("label")), PropertyFactory.textSize(10f),
        PropertyFactory.textOffset(arrayOf(0f, 1.4f)), PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
        PropertyFactory.textHaloColor(0xFFFFFFFF.toInt()), PropertyFactory.textHaloWidth(1.2f), PropertyFactory.textOptional(true)))
    near.setGeoJson(FeatureCollection.fromFeatures(c.nearby.filter { !it.onGround }.map { n ->
        Feature.fromGeometry(Point.fromLngLat(n.longitude, n.latitude)).also {
            it.addNumberProperty("bearing", n.trackDeg ?: 0.0)
            it.addStringProperty("label", n.label + (n.altitudeFt?.let { a -> " ${(a / 100).toInt()}" } ?: ""))
        }
    }))

    // Aircraft marker, rotated with its heading (map-aligned so it keeps its bearing as the map moves).
    val acSrc = geoSource(style, SRC_AC)
    if (style.getLayer("ac-icon") == null) style.addLayer(SymbolLayer("ac-icon", SRC_AC).withProperties(
        PropertyFactory.iconImage(IMG_PLANE), PropertyFactory.iconRotate(Expression.get("bearing")),
        PropertyFactory.iconRotationAlignment("map"), PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true),
        PropertyFactory.iconSize(0.62f)))
    acSrc.setGeoJson(c.aircraft?.let { a ->
        Feature.fromGeometry(Point.fromLngLat(a.second, a.first)).also { it.addNumberProperty("bearing", a.third) }
    }?.let { FeatureCollection.fromFeature(it) } ?: FeatureCollection.fromFeatures(emptyList<Feature>()))
}

private fun androidx.compose.ui.graphics.Color.toArgbInt(): Int = this.toArgb()
