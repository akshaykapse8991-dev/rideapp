package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import com.google.android.gms.maps.model.Tile
import com.google.android.gms.maps.model.TileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

data class TileCoord(
    val z: Int,
    val x: Int,
    val y: Int
) {
    val key: String get() = "$z/$x/$y"
}

data class GeoBounds(
    val southLat: Double,
    val westLng: Double,
    val northLat: Double,
    val eastLng: Double
) {
    val centerLat: Double get() = (southLat + northLat) / 2.0
    val centerLng: Double get() = (westLng + eastLng) / 2.0

    fun contains(lat: Double, lng: Double): Boolean {
        return lat in southLat..northLat && lng in westLng..eastLng
    }
}

data class OfflineTileDownloadProgress(
    val regionName: String,
    val downloadedTiles: Int,
    val totalTiles: Int,
    val skippedCachedTiles: Int = 0,
    val failedTiles: Int = 0,
    val bytesDownloaded: Long = 0L,
    val phaseLabel: String = "Downloading map tiles"
) {
    val progressFraction: Float
        get() = if (totalTiles <= 0) 0f else (downloadedTiles.toFloat() / totalTiles.toFloat()).coerceIn(0f, 1f)
}

data class TileDownloadSummary(
    val regionId: String,
    val tileCount: Int,
    val minZoom: Int,
    val maxZoom: Int,
    val tileSizeKb: Int,
    val bounds: GeoBounds,
    val failedTiles: Int
)

object SlippyTileMath {
    private const val MAX_MERCATOR_LAT = 85.05112878

    fun boundsForCenterRadius(centerLat: Double, centerLng: Double, radiusKm: Int): GeoBounds {
        val clampedLat = centerLat.coerceIn(-84.0, 84.0)
        val effectiveRadiusKm = radiusKm.coerceIn(2, 80).toDouble()
        val latDelta = (effectiveRadiusKm / 111.32).coerceIn(0.02, 1.5)
        val cosLat = cos(Math.toRadians(clampedLat)).coerceAtLeast(0.15)
        val lngDelta = (effectiveRadiusKm / (111.32 * cosLat)).coerceIn(0.02, 2.5)
        return GeoBounds(
            southLat = (clampedLat - latDelta).coerceAtLeast(-MAX_MERCATOR_LAT),
            westLng = (centerLng - lngDelta).coerceAtLeast(-179.99),
            northLat = (clampedLat + latDelta).coerceAtMost(MAX_MERCATOR_LAT),
            eastLng = (centerLng + lngDelta).coerceAtMost(179.99)
        )
    }

    fun latLngToTileXY(lat: Double, lng: Double, zoom: Int): Pair<Int, Int> {
        val z = zoom.coerceIn(0, 20)
        val n = 1 shl z
        val clampedLat = lat.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val latRad = Math.toRadians(clampedLat)
        val rawX = ((lng + 180.0) / 360.0 * n).toInt()
        val rawY = ((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt()
        return rawX.coerceIn(0, n - 1) to rawY.coerceIn(0, n - 1)
    }

    fun tileXYToBounds(x: Int, y: Int, zoom: Int): GeoBounds {
        val z = zoom.coerceIn(0, 20)
        val n = (1 shl z).toDouble()
        val west = x / n * 360.0 - 180.0
        val east = (x + 1) / n * 360.0 - 180.0
        val north = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * y / n))))
        val south = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * (y + 1) / n))))
        return GeoBounds(southLat = south, westLng = west, northLat = north, eastLng = east)
    }

    fun zoomRangeForRadius(radiusKm: Int): IntRange = when {
        radiusKm <= 12 -> 11..15
        radiusKm <= 28 -> 10..14
        else -> 9..13
    }

    fun buildTilePlan(
        bounds: GeoBounds,
        radiusKm: Int,
        maxTotalTiles: Int = DEFAULT_MAX_TILES_PER_REGION
    ): Pair<IntRange, List<TileCoord>> {
        val desiredRange = zoomRangeForRadius(radiusKm)
        val result = mutableListOf<TileCoord>()
        var actualMaxZoom = desiredRange.first

        for (z in desiredRange) {
            val levelTiles = tilesForBoundsAtZoom(bounds, z)
            if (result.size + levelTiles.size <= maxTotalTiles) {
                result.addAll(levelTiles)
                actualMaxZoom = z
            } else {
                val remainingBudget = (maxTotalTiles - result.size).coerceAtLeast(0)
                if (remainingBudget > 0 && z == desiredRange.last) {
                    val (cx, cy) = latLngToTileXY(bounds.centerLat, bounds.centerLng, z)
                    val sortedByCenter = levelTiles.sortedBy { tile ->
                        val dx = tile.x - cx
                        val dy = tile.y - cy
                        dx * dx + dy * dy
                    }
                    result.addAll(sortedByCenter.take(remainingBudget))
                    actualMaxZoom = z
                }
                break
            }
        }
        return (desiredRange.first..actualMaxZoom) to result
    }

    fun tilesForBoundsAtZoom(bounds: GeoBounds, zoom: Int): List<TileCoord> {
        val (xMinRaw, yMinRaw) = latLngToTileXY(bounds.northLat, bounds.westLng, zoom)
        val (xMaxRaw, yMaxRaw) = latLngToTileXY(bounds.southLat, bounds.eastLng, zoom)
        val xStart = minOf(xMinRaw, xMaxRaw)
        val xEnd = maxOf(xMinRaw, xMaxRaw)
        val yStart = minOf(yMinRaw, yMaxRaw)
        val yEnd = maxOf(yMinRaw, yMaxRaw)

        val tiles = ArrayList<TileCoord>((xEnd - xStart + 1) * (yEnd - yStart + 1))
        for (x in xStart..xEnd) {
            for (y in yStart..yEnd) {
                tiles.add(TileCoord(zoom, x, y))
            }
        }
        return tiles
    }

    const val DEFAULT_MAX_TILES_PER_REGION = 550
}

class OfflineMapTileStore(
    private val context: Context,
    private val httpClient: OkHttpClient = defaultTileHttpClient(),
    private val tileUrlBuilders: List<(Int, Int, Int) -> String> = DEFAULT_TILE_URL_BUILDERS
) {
    private val tilesRootDir: File = File(context.filesDir, "offline_tiles").apply { mkdirs() }
    private val manifestsDir: File = File(tilesRootDir, "manifests").apply { mkdirs() }

    private val _downloadProgress = MutableStateFlow<OfflineTileDownloadProgress?>(null)
    val downloadProgress: StateFlow<OfflineTileDownloadProgress?> = _downloadProgress.asStateFlow()

    private val _tileVersion = MutableStateFlow(0)
    val tileVersion: StateFlow<Int> = _tileVersion.asStateFlow()

    private val _totalTileCount = MutableStateFlow(0)
    val totalTileCount: StateFlow<Int> = _totalTileCount.asStateFlow()

    private val _totalCacheSizeKb = MutableStateFlow(0)
    val totalCacheSizeKb: StateFlow<Int> = _totalCacheSizeKb.asStateFlow()

    val tileProvider: TileProvider = OfflineDiskTileProvider()

    init {
        recomputeStats()
    }

    fun tileFile(z: Int, x: Int, y: Int): File = File(tilesRootDir, "$z/$x/$y.png")

    fun hasTileOnDisk(z: Int, x: Int, y: Int): Boolean {
        val file = tileFile(z, x, y)
        return file.exists() && file.length() > MIN_VALID_TILE_BYTES
    }

    fun recomputeStats() {
        var count = 0
        var totalBytes = 0L
        tilesRootDir.walkTopDown().forEach { file ->
            if (file.isFile && file.extension.equals("png", ignoreCase = true) && file.length() > MIN_VALID_TILE_BYTES) {
                count++
                totalBytes += file.length()
            }
        }
        _totalTileCount.value = count
        _totalCacheSizeKb.value = ((totalBytes + 1023L) / 1024L).toInt()
    }

    fun updateDownloadPhaseLabel(regionName: String, phaseLabel: String) {
        val current = _downloadProgress.value ?: return
        if (current.regionName == regionName) {
            _downloadProgress.value = current.copy(phaseLabel = phaseLabel)
        }
    }

    fun clearProgress() {
        _downloadProgress.value = null
    }

    suspend fun downloadTilesForBounds(
        regionId: String,
        regionName: String,
        bounds: GeoBounds,
        radiusKm: Int,
        maxTotalTiles: Int = SlippyTileMath.DEFAULT_MAX_TILES_PER_REGION
    ): TileDownloadSummary = withContext(Dispatchers.IO) {
        val (zoomRange, plan) = SlippyTileMath.buildTilePlan(bounds, radiusKm, maxTotalTiles)
        val total = plan.size
        val completedCount = AtomicInteger(0)
        val skippedCount = AtomicInteger(0)
        val failedCount = AtomicInteger(0)
        val bytesCount = AtomicLong(0L)
        val savedKeys = java.util.Collections.synchronizedList(mutableListOf<String>())

        _downloadProgress.value = OfflineTileDownloadProgress(
            regionName = regionName,
            downloadedTiles = 0,
            totalTiles = total,
            phaseLabel = "Downloading map tiles"
        )

        val semaphore = Semaphore(MAX_CONCURRENT_TILE_DOWNLOADS)
        try {
            coroutineScope {
                plan.map { coord ->
                    async {
                        semaphore.withPermit {
                            ensureActive()
                            val targetFile = tileFile(coord.z, coord.x, coord.y)
                            if (targetFile.exists() && targetFile.length() > MIN_VALID_TILE_BYTES) {
                                skippedCount.incrementAndGet()
                                bytesCount.addAndGet(targetFile.length())
                                savedKeys.add(coord.key)
                            } else {
                                val tileBytes = fetchTileBytesWithFallback(coord.z, coord.x, coord.y)
                                ensureActive()
                                if (tileBytes != null && tileBytes.size > MIN_VALID_TILE_BYTES) {
                                    writeTileAtomically(targetFile, tileBytes)
                                    bytesCount.addAndGet(tileBytes.size.toLong())
                                    savedKeys.add(coord.key)
                                } else {
                                    failedCount.incrementAndGet()
                                }
                            }
                            val done = completedCount.incrementAndGet()
                            if (done == total || done % 4 == 0) {
                                _downloadProgress.value = OfflineTileDownloadProgress(
                                    regionName = regionName,
                                    downloadedTiles = done,
                                    totalTiles = total,
                                    skippedCachedTiles = skippedCount.get(),
                                    failedTiles = failedCount.get(),
                                    bytesDownloaded = bytesCount.get(),
                                    phaseLabel = "Downloading map tiles"
                                )
                            }
                        }
                    }
                }.awaitAll()
            }

            if (savedKeys.isNotEmpty()) {
                val manifestFile = File(manifestsDir, "$regionId.txt")
                manifestFile.writeText(savedKeys.joinToString("\n"))
            }

            recomputeStats()
            _tileVersion.value = _tileVersion.value + 1

            TileDownloadSummary(
                regionId = regionId,
                tileCount = savedKeys.size,
                minZoom = zoomRange.first,
                maxZoom = zoomRange.last,
                tileSizeKb = ((bytesCount.get() + 1023L) / 1024L).toInt(),
                bounds = bounds,
                failedTiles = failedCount.get()
            )
        } catch (ce: CancellationException) {
            clearProgress()
            throw ce
        }
    }

    fun deleteRegionManifest(regionId: String) {
        val targetManifest = File(manifestsDir, "$regionId.txt")
        if (!targetManifest.exists()) {
            recomputeStats()
            _tileVersion.value = _tileVersion.value + 1
            return
        }
        val removedKeys = runCatching { targetManifest.readLines() }.getOrDefault(emptyList())
        targetManifest.delete()

        val referencedKeys = HashSet<String>()
        manifestsDir.listFiles()?.forEach { file ->
            if (file.isFile && file.extension == "txt") {
                runCatching { referencedKeys.addAll(file.readLines()) }
            }
        }

        for (key in removedKeys) {
            if (key.isNotBlank() && key !in referencedKeys) {
                val parts = key.split('/')
                if (parts.size == 3) {
                    val file = File(tilesRootDir, "$key.png")
                    if (file.exists()) {
                        file.delete()
                        val parentX = file.parentFile
                        if (parentX != null && parentX.list()?.isEmpty() == true) {
                            parentX.delete()
                            val parentZ = parentX.parentFile
                            if (parentZ != null && parentZ.list()?.isEmpty() == true) {
                                parentZ.delete()
                            }
                        }
                    }
                }
            }
        }
        recomputeStats()
        _tileVersion.value = _tileVersion.value + 1
    }

    fun clearAllTiles() {
        tilesRootDir.deleteRecursively()
        tilesRootDir.mkdirs()
        manifestsDir.mkdirs()
        recomputeStats()
        _tileVersion.value = _tileVersion.value + 1
    }

    private fun fetchTileBytesWithFallback(z: Int, x: Int, y: Int): ByteArray? {
        for (builder in tileUrlBuilders) {
            val url = builder(z, x, y)
            val bytes = runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "RideMode-MotorcycleNav/1.0 (Android Offline Tiles)")
                    .build()
                httpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bodyBytes = resp.body?.bytes() ?: return@use null
                    if (isValidImageTile(bodyBytes)) bodyBytes else null
                }
            }.getOrNull()
            if (bytes != null) return bytes
        }
        return null
    }

    private fun isValidImageTile(bytes: ByteArray): Boolean {
        if (bytes.size <= MIN_VALID_TILE_BYTES) return false
        // PNG header or JPEG header
        val isPng = bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val isJpg = bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        return isPng || isJpg
    }

    private fun writeTileAtomically(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    private inner class OfflineDiskTileProvider : TileProvider {
        override fun getTile(x: Int, y: Int, zoom: Int): Tile {
            if (zoom !in 0..20) return TileProvider.NO_TILE
            val n = 1 shl zoom
            if (x !in 0 until n || y !in 0 until n) return TileProvider.NO_TILE

            val exactFile = tileFile(zoom, x, y)
            if (exactFile.exists() && exactFile.length() > MIN_VALID_TILE_BYTES) {
                val bytes = runCatching { exactFile.readBytes() }.getOrNull()
                if (bytes != null && bytes.size > MIN_VALID_TILE_BYTES) {
                    return Tile(TILE_SIZE_PX, TILE_SIZE_PX, bytes)
                }
            }

            // Overzoom synthesis: scale quadrant from nearest cached ancestor tile (zoom - 1..4)
            // so riding navigation at z=16..18 remains readable offline without blank tiles.
            for (delta in 1..4) {
                val parentZoom = zoom - delta
                if (parentZoom < 0) break
                val parentX = x shr delta
                val parentY = y shr delta
                val parentFile = tileFile(parentZoom, parentX, parentY)
                if (parentFile.exists() && parentFile.length() > MIN_VALID_TILE_BYTES) {
                    val upscaled = synthesizeOverzoomTile(parentFile, x, y, parentX, parentY, delta)
                    if (upscaled != null) {
                        return Tile(TILE_SIZE_PX, TILE_SIZE_PX, upscaled)
                    }
                }
            }

            return TileProvider.NO_TILE
        }

        private fun synthesizeOverzoomTile(
            parentFile: File,
            childX: Int,
            childY: Int,
            parentX: Int,
            parentY: Int,
            delta: Int
        ): ByteArray? {
            return runCatching {
                val parentBitmap = BitmapFactory.decodeFile(parentFile.absolutePath) ?: return null
                val outBitmap = Bitmap.createBitmap(TILE_SIZE_PX, TILE_SIZE_PX, Bitmap.Config.ARGB_8888)
                try {
                    val factor = 1 shl delta
                    val subW = (parentBitmap.width / factor).coerceAtLeast(1)
                    val subH = (parentBitmap.height / factor).coerceAtLeast(1)
                    val offsetX = (childX - (parentX shl delta)) * subW
                    val offsetY = (childY - (parentY shl delta)) * subH

                    val srcRect = Rect(
                        offsetX.coerceIn(0, parentBitmap.width - 1),
                        offsetY.coerceIn(0, parentBitmap.height - 1),
                        (offsetX + subW).coerceIn(1, parentBitmap.width),
                        (offsetY + subH).coerceIn(1, parentBitmap.height)
                    )
                    val dstRect = Rect(0, 0, TILE_SIZE_PX, TILE_SIZE_PX)
                    val canvas = Canvas(outBitmap)
                    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
                    canvas.drawBitmap(parentBitmap, srcRect, dstRect, paint)

                    val baos = ByteArrayOutputStream()
                    outBitmap.compress(Bitmap.CompressFormat.PNG, 90, baos)
                    baos.toByteArray()
                } finally {
                    parentBitmap.recycle()
                    outBitmap.recycle()
                }
            }.getOrNull()
        }
    }

    companion object {
        const val TILE_SIZE_PX = 256
        private const val MIN_VALID_TILE_BYTES = 64
        private const val MAX_CONCURRENT_TILE_DOWNLOADS = 4

        val DEFAULT_TILE_URL_BUILDERS: List<(Int, Int, Int) -> String> = listOf(
            { z, x, y -> String.format(Locale.US, "https://tile.openstreetmap.org/%d/%d/%d.png", z, x, y) },
            { z, x, y -> String.format(Locale.US, "https://basemaps.cartocdn.com/rastertiles/voyager/%d/%d/%d.png", z, x, y) }
        )

        fun defaultTileHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
