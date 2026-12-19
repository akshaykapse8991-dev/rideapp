package com.example.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.KeyOff
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.OfflineRegion
import com.example.data.SlippyTileMath
import com.example.nav.NavState
import com.example.ride.RideState
import com.example.ui.theme.LocalRidePalette
import com.example.ui.theme.MonoFontFamily
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.TileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

private data class RenderedSlippyTile(
    val x: Int,
    val y: Int,
    val bitmap: ImageBitmap
)

@Composable
fun CockpitFallbackMapCanvas(
    riderLatLng: LatLng,
    rideState: RideState,
    navState: NavState,
    offlineRegions: List<OfflineRegion>,
    offlineTileProvider: TileProvider?,
    offlineTileVersion: Int,
    offlineTotalTiles: Int,
    isDeviceOffline: Boolean,
    showOfflineTiles: Boolean,
    onMapLongClick: (LatLng) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current
    val zoom = if (navState.isNavigating) 14 else 13
    var cachedTiles by remember { mutableStateOf<List<RenderedSlippyTile>>(emptyList()) }

    val centerTileCoords = remember(riderLatLng.latitude, riderLatLng.longitude, zoom) {
        SlippyTileMath.latLngToTileXY(riderLatLng.latitude, riderLatLng.longitude, zoom)
    }

    LaunchedEffect(
        centerTileCoords.first,
        centerTileCoords.second,
        zoom,
        offlineTileVersion,
        offlineTotalTiles,
        offlineTileProvider
    ) {
        if (offlineTileProvider == null || offlineTotalTiles <= 0) {
            cachedTiles = emptyList()
            return@LaunchedEffect
        }
        val cx = centerTileCoords.first
        val cy = centerTileCoords.second
        val maxIndex = (1 shl zoom) - 1
        val loaded = withContext(Dispatchers.IO) {
            val list = ArrayList<RenderedSlippyTile>(9)
            for (dx in -1..1) {
                for (dy in -1..1) {
                    val tx = (cx + dx).coerceIn(0, maxIndex)
                    val ty = (cy + dy).coerceIn(0, maxIndex)
                    val tile = runCatching { offlineTileProvider.getTile(tx, ty, zoom) }.getOrNull()
                    if (tile != null && tile != TileProvider.NO_TILE && tile.data != null) {
                        val bmp = runCatching {
                            BitmapFactory.decodeByteArray(tile.data, 0, tile.data!!.size)
                        }.getOrNull()
                        if (bmp != null) {
                            list.add(RenderedSlippyTile(tx, ty, bmp.asImageBitmap()))
                        }
                    }
                }
            }
            list
        }
        cachedTiles = loaded
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.tarmac)
            .testTag("maps_fallback_canvas")
            .pointerInput(riderLatLng) {
                detectTapGestures(
                    onLongPress = { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val normX = (offset.x - w / 2f) / w
                        val normY = (offset.y - h / 2f) / h
                        val latDelta = -normY * 0.04
                        val cosLat = cos(Math.toRadians(riderLatLng.latitude)).coerceAtLeast(0.2)
                        val lngDelta = (normX * 0.04) / cosLat
                        onMapLongClick(
                            LatLng(
                                (riderLatLng.latitude + latDelta).coerceIn(-85.0, 85.0),
                                (riderLatLng.longitude + lngDelta).coerceIn(-179.9, 179.9)
                            )
                        )
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val center = Offset(w / 2f, h / 2f)
            val tilePx = 256f * (density.coerceIn(1f, 2.2f))

            val (riderTileXExact, riderTileYExact) = latLngToExactTileXY(
                riderLatLng.latitude,
                riderLatLng.longitude,
                zoom
            )

            // Draw cached offline raster tiles if available
            if (cachedTiles.isNotEmpty()) {
                val drawSize = IntSize(tilePx.roundToInt() + 1, tilePx.roundToInt() + 1)
                cachedTiles.forEach { tile ->
                    val left = center.x + ((tile.x - riderTileXExact) * tilePx).toFloat()
                    val top = center.y + ((tile.y - riderTileYExact) * tilePx).toFloat()
                    drawImage(
                        image = tile.bitmap,
                        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                        dstSize = drawSize,
                        alpha = 0.86f
                    )
                }
            }

            // Tactical cockpit coordinate grid
            val gridStep = 64.dp.toPx()
            var gx = (center.x % gridStep) - gridStep
            while (gx < w) {
                drawLine(
                    color = palette.hairline.copy(alpha = if (cachedTiles.isNotEmpty()) 0.25f else 0.55f),
                    start = Offset(gx, 0f),
                    end = Offset(gx, h),
                    strokeWidth = 1.dp.toPx()
                )
                gx += gridStep
            }
            var gy = (center.y % gridStep) - gridStep
            while (gy < h) {
                drawLine(
                    color = palette.hairline.copy(alpha = if (cachedTiles.isNotEmpty()) 0.25f else 0.55f),
                    start = Offset(0f, gy),
                    end = Offset(w, gy),
                    strokeWidth = 1.dp.toPx()
                )
                gy += gridStep
            }

            fun projectLatLng(pt: LatLng): Offset {
                val (tx, ty) = latLngToExactTileXY(pt.latitude, pt.longitude, zoom)
                return Offset(
                    x = center.x + ((tx - riderTileXExact) * tilePx).toFloat(),
                    y = center.y + ((ty - riderTileYExact) * tilePx).toFloat()
                )
            }

            // Offline region coverage rings
            if (showOfflineTiles || offlineRegions.isNotEmpty()) {
                offlineRegions.forEach { region ->
                    val regionCenter = projectLatLng(LatLng(region.centerLat, region.centerLng))
                    val metersPerTileAtZoom = 40_075_016.686 *
                        cos(Math.toRadians(region.centerLat)).coerceAtLeast(0.2) / (1 shl zoom)
                    val radiusPx = ((region.radiusKm * 1000.0 / metersPerTileAtZoom) * tilePx)
                        .toFloat()
                        .coerceIn(28f, w * 1.4f)
                    drawCircle(
                        color = palette.reflector.copy(alpha = 0.08f),
                        radius = radiusPx,
                        center = regionCenter
                    )
                    drawCircle(
                        color = palette.reflector.copy(alpha = 0.7f),
                        radius = radiusPx,
                        center = regionCenter,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }

            // Active route polyline
            if (navState.polylinePoints.size >= 2) {
                val path = Path()
                navState.polylinePoints.forEachIndexed { idx, pt ->
                    val offset = projectLatLng(pt)
                    if (idx == 0) path.moveTo(offset.x, offset.y)
                    else path.lineTo(offset.x, offset.y)
                }
                drawPath(
                    path = path,
                    color = palette.sodium.copy(alpha = 0.28f),
                    style = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = path,
                    color = palette.sodium,
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            // Destination marker
            navState.destinationLatLng?.let { dest ->
                val destPt = projectLatLng(dest)
                drawCircle(color = palette.brake, radius = 14.dp.toPx(), center = destPt)
                drawCircle(color = palette.laneWhite, radius = 6.dp.toPx(), center = destPt)
            }

            // Rider compass chevron
            val headingRad = Math.toRadians(rideState.bearing.toDouble())
            val r = 18.dp.toPx()
            val tip = Offset(
                center.x + (sin(headingRad) * r).toFloat(),
                center.y - (cos(headingRad) * r).toFloat()
            )
            val leftWing = Offset(
                center.x + (sin(headingRad - 2.45) * r * 0.9f).toFloat(),
                center.y - (cos(headingRad - 2.45) * r * 0.9f).toFloat()
            )
            val rightWing = Offset(
                center.x + (sin(headingRad + 2.45) * r * 0.9f).toFloat(),
                center.y - (cos(headingRad + 2.45) * r * 0.9f).toFloat()
            )
            val riderPath = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(leftWing.x, leftWing.y)
                lineTo(center.x, center.y)
                lineTo(rightWing.x, rightWing.y)
                close()
            }
            drawCircle(
                color = palette.reflector.copy(alpha = 0.22f),
                radius = 28.dp.toPx(),
                center = center
            )
            drawPath(path = riderPath, color = palette.reflector)
            drawPath(
                path = riderPath,
                color = palette.tarmac,
                style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round)
            )
        }

        // Compact non-overlapping status banner explaining fallback mode
        Surface(
            color = palette.kerbElevated.copy(alpha = 0.92f),
            border = BorderStroke(
                1.dp,
                if (cachedTiles.isNotEmpty() || isDeviceOffline) palette.reflector else palette.sodium
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = 86.dp)
                .testTag("maps_api_key_notice")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = when {
                        isDeviceOffline -> Icons.Default.CloudOff
                        cachedTiles.isNotEmpty() -> Icons.Default.Explore
                        else -> Icons.Default.KeyOff
                    },
                    contentDescription = "Fallback map active",
                    tint = if (cachedTiles.isNotEmpty() || isDeviceOffline) palette.reflector else palette.sodium,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = when {
                            isDeviceOffline && cachedTiles.isNotEmpty() -> "OFFLINE TILES & COMPASS MAP"
                            isDeviceOffline -> "OFFLINE COMPASS GUIDANCE"
                            cachedTiles.isNotEmpty() -> "OFFLINE TILE GRID (ADD MAPS_API_KEY FOR GOOGLE MAP)"
                            else -> "COMPASS MAP • SET MAPS_API_KEY IN SECRETS FOR GOOGLE MAPS"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.laneWhite,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "%.4f, %.4f • HDG %03d° • LONG-PRESS TO DROP PIN",
                            riderLatLng.latitude,
                            riderLatLng.longitude,
                            rideState.bearing.roundToInt().let { ((it % 360) + 360) % 360 }
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = palette.dust
                    )
                }
            }
        }
    }
}

@Composable
fun TripRouteFallbackCanvas(
    points: List<LatLng>,
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current
    Surface(
        color = palette.kerb,
        border = BorderStroke(1.dp, palette.hairline),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxSize()
            .testTag("trip_detail_fallback_map")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val pad = 22.dp.toPx()
                val drawW = (size.width - pad * 2f).coerceAtLeast(1f)
                val drawH = (size.height - pad * 2f).coerceAtLeast(1f)

                // Subtle grid lines
                for (i in 1..3) {
                    val x = size.width * i / 4f
                    val y = size.height * i / 4f
                    drawLine(palette.hairline.copy(alpha = 0.4f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    drawLine(palette.hairline.copy(alpha = 0.4f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                }

                if (points.isEmpty()) return@Canvas

                var minLat = Double.POSITIVE_INFINITY
                var maxLat = Double.NEGATIVE_INFINITY
                var minLng = Double.POSITIVE_INFINITY
                var maxLng = Double.NEGATIVE_INFINITY
                points.forEach { p ->
                    if (p.latitude < minLat) minLat = p.latitude
                    if (p.latitude > maxLat) maxLat = p.latitude
                    if (p.longitude < minLng) minLng = p.longitude
                    if (p.longitude > maxLng) maxLng = p.longitude
                }

                val latSpan = (maxLat - minLat).coerceAtLeast(0.0005)
                val lngSpan = (maxLng - minLng).coerceAtLeast(0.0005)
                val cosLat = cos(Math.toRadians((minLat + maxLat) / 2.0)).coerceAtLeast(0.2)
                val scaledLngSpan = lngSpan * cosLat
                val scale = minOf(drawW / scaledLngSpan.toFloat(), drawH / latSpan.toFloat())
                val xOffset = pad + (drawW - (scaledLngSpan.toFloat() * scale)) / 2f
                val yOffset = pad + (drawH - (latSpan.toFloat() * scale)) / 2f

                fun toOffset(p: LatLng): Offset {
                    val x = xOffset + (((p.longitude - minLng) * cosLat).toFloat() * scale)
                    val y = yOffset + ((maxLat - p.latitude).toFloat() * scale)
                    return Offset(x, y)
                }

                val offsets = points.map(::toOffset)
                if (offsets.size >= 2) {
                    val path = Path()
                    offsets.forEachIndexed { idx, pt ->
                        if (idx == 0) path.moveTo(pt.x, pt.y)
                        else path.lineTo(pt.x, pt.y)
                    }
                    drawPath(
                        path = path,
                        color = palette.sodium.copy(alpha = 0.26f),
                        style = Stroke(width = 12.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = path,
                        color = palette.sodium,
                        style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
                val startPt = offsets.first()
                val endPt = offsets.last()
                drawCircle(color = palette.reflector, radius = 8.dp.toPx(), center = startPt)
                drawCircle(color = palette.tarmac, radius = 3.dp.toPx(), center = startPt)
                if (offsets.size >= 2) {
                    drawCircle(color = palette.brake, radius = 8.dp.toPx(), center = endPt)
                    drawCircle(color = palette.laneWhite, radius = 3.dp.toPx(), center = endPt)
                }
            }

            Surface(
                color = palette.tarmac.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, palette.hairline),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Route,
                        contentDescription = "GPS route preview",
                        tint = palette.sodium,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "GPS TRACK • ${points.size} PTS",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = palette.laneWhite
                    )
                }
            }
        }
    }
}

private fun latLngToExactTileXY(lat: Double, lng: Double, zoom: Int): Pair<Double, Double> {
    val n = (1 shl zoom.coerceIn(0, 20)).toDouble()
    val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
    val latRad = Math.toRadians(clampedLat)
    val x = (lng + 180.0) / 360.0 * n
    val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
    return x to y
}
