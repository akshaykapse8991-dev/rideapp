package com.example.data

import android.content.Context
import android.location.Geocoder
import com.example.nav.NavState
import com.example.nav.PolylineDecoder
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.TileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Serializable
data class OfflineWaypoint(
    val name: String,
    val lat: Double,
    val lng: Double
)

@Serializable
data class OfflineRegion(
    val id: String,
    val name: String,
    val centerLat: Double,
    val centerLng: Double,
    val radiusKm: Int,
    val waypointCount: Int,
    val sizeKb: Int,
    val downloadedAtMs: Long,
    val waypoints: List<OfflineWaypoint> = emptyList(),
    val tileCount: Int = 0,
    val minZoom: Int = 10,
    val maxZoom: Int = 14,
    val tileSizeKb: Int = 0,
    val southLat: Double = 0.0,
    val westLng: Double = 0.0,
    val northLat: Double = 0.0,
    val eastLng: Double = 0.0
)

data class OfflineRegionCatalogPreset(
    val id: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val radiusKm: Int = 25
)

class OfflineRegionRepository(
    private val context: Context,
    val tileStore: OfflineMapTileStore = OfflineMapTileStore(context)
) {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val storageDir: File = File(context.filesDir, "offline_regions").apply { mkdirs() }
    private val indexFile: File = File(storageDir, "regions.json")

    private val _regions = MutableStateFlow<List<OfflineRegion>>(loadRegionsSync())
    val regions: StateFlow<List<OfflineRegion>> = _regions.asStateFlow()

    private val _isDownloadingRegion = MutableStateFlow<String?>(null)
    val isDownloadingRegion: StateFlow<String?> = _isDownloadingRegion.asStateFlow()

    private val _downloadError = MutableStateFlow<String?>(null)
    val downloadError: StateFlow<String?> = _downloadError.asStateFlow()

    @Volatile
    private var activeDownloadJob: Job? = null

    val tileProvider: TileProvider get() = tileStore.tileProvider
    val downloadProgress: StateFlow<OfflineTileDownloadProgress?> get() = tileStore.downloadProgress
    val tileVersion: StateFlow<Int> get() = tileStore.tileVersion
    val totalTileCount: StateFlow<Int> get() = tileStore.totalTileCount
    val totalCacheSizeKb: StateFlow<Int> get() = tileStore.totalCacheSizeKb

    val presets: List<OfflineRegionCatalogPreset> = listOf(
        OfflineRegionCatalogPreset("bay_area", "San Francisco Bay Area", 37.7749, -122.4194, 25),
        OfflineRegionCatalogPreset("socal_canyons", "Los Angeles & Angeles Crest", 34.2367, -118.1449, 25),
        OfflineRegionCatalogPreset("pune_ghats", "Pune & Sahyadri Ghats", 18.5204, 73.8567, 25),
        OfflineRegionCatalogPreset("alps_dolomites", "Dolomites Passes", 46.5405, 11.8364, 20)
    )

    private fun loadRegionsSync(): List<OfflineRegion> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<OfflineRegion>>(indexFile.readText())
        }.getOrDefault(emptyList())
    }

    private fun saveRegionsSync(list: List<OfflineRegion>) {
        runCatching {
            indexFile.writeText(json.encodeToString(list))
        }
        _regions.value = list
    }

    fun clearDownloadError() {
        _downloadError.value = null
    }

    fun cancelDownload() {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        tileStore.clearProgress()
        _isDownloadingRegion.value = null
    }

    suspend fun downloadRegion(
        name: String,
        centerLat: Double,
        centerLng: Double,
        radiusKm: Int = 25,
        maxTotalTiles: Int = SlippyTileMath.DEFAULT_MAX_TILES_PER_REGION
    ): Result<OfflineRegion> = withContext(Dispatchers.IO) {
        activeDownloadJob = coroutineContext[Job]
        _downloadError.value = null
        _isDownloadingRegion.value = name
        val regionId = UUID.randomUUID().toString().take(8)
        val bounds = SlippyTileMath.boundsForCenterRadius(centerLat, centerLng, radiusKm)

        try {
            val tileSummary = tileStore.downloadTilesForBounds(
                regionId = regionId,
                regionName = name,
                bounds = bounds,
                radiusKm = radiusKm,
                maxTotalTiles = maxTotalTiles
            )

            if (tileSummary.tileCount <= 0) {
                tileStore.deleteRegionManifest(regionId)
                val msg = "Unable to download map tiles for $name. Check network connection."
                _downloadError.value = msg
                return@withContext Result.failure(IllegalStateException(msg))
            }

            tileStore.updateDownloadPhaseLabel(name, "Indexing offline places & roads")
            val waypoints = fetchOverpassWaypoints(
                bounds.southLat,
                bounds.westLng,
                bounds.northLat,
                bounds.eastLng
            ).ifEmpty {
                fetchGeocoderWaypoints(centerLat, centerLng, name)
            }

            val waypointKb = ((waypoints.size * 96) / 1024).coerceAtLeast(if (waypoints.isEmpty()) 0 else 2)
            val region = OfflineRegion(
                id = regionId,
                name = name,
                centerLat = centerLat,
                centerLng = centerLng,
                radiusKm = radiusKm,
                waypointCount = waypoints.size,
                sizeKb = tileSummary.tileSizeKb + waypointKb,
                downloadedAtMs = System.currentTimeMillis(),
                waypoints = waypoints,
                tileCount = tileSummary.tileCount,
                minZoom = tileSummary.minZoom,
                maxZoom = tileSummary.maxZoom,
                tileSizeKb = tileSummary.tileSizeKb,
                southLat = bounds.southLat,
                westLng = bounds.westLng,
                northLat = bounds.northLat,
                eastLng = bounds.eastLng
            )

            val replacedIds = _regions.value
                .filter { it.name.equals(name, ignoreCase = true) }
                .map { it.id }
            val updated = _regions.value.filterNot { it.name.equals(name, ignoreCase = true) } + region
            saveRegionsSync(updated)
            replacedIds.forEach { oldId -> tileStore.deleteRegionManifest(oldId) }

            Result.success(region)
        } catch (ce: CancellationException) {
            tileStore.deleteRegionManifest(regionId)
            throw ce
        } catch (e: Exception) {
            tileStore.deleteRegionManifest(regionId)
            _downloadError.value = e.message ?: "Offline map download failed"
            Result.failure(e)
        } finally {
            activeDownloadJob = null
            tileStore.clearProgress()
            _isDownloadingRegion.value = null
        }
    }

    fun deleteRegion(regionId: String) {
        val updated = _regions.value.filterNot { it.id == regionId }
        saveRegionsSync(updated)
        tileStore.deleteRegionManifest(regionId)
    }

    fun clearAllRegions() {
        saveRegionsSync(emptyList())
        tileStore.clearAllTiles()
    }

    fun searchOfflinePlaces(query: String): List<SavedPlace> {
        val q = query.trim().lowercase(Locale.US)
        if (q.length < 2) return emptyList()
        val matches = mutableListOf<SavedPlace>()
        for (region in _regions.value) {
            if (region.name.lowercase(Locale.US).contains(q)) {
                matches.add(
                    SavedPlace(
                        name = region.name,
                        address = "Offline Map (${region.tileCount} tiles • ${region.waypointCount} places)",
                        lat = region.centerLat,
                        lng = region.centerLng
                    )
                )
            }
            for (wp in region.waypoints) {
                if (wp.name.lowercase(Locale.US).contains(q)) {
                    matches.add(
                        SavedPlace(
                            name = wp.name,
                            address = "Offline • ${region.name}",
                            lat = wp.lat,
                            lng = wp.lng
                        )
                    )
                }
                if (matches.size >= 8) break
            }
            if (matches.size >= 8) break
        }
        return matches
    }

    fun hasOfflineCoverageNear(lat: Double, lng: Double): Boolean {
        val inSavedRegion = _regions.value.any { region ->
            val inBounds = region.northLat != 0.0 &&
                lat in region.southLat..region.northLat &&
                lng in region.westLng..region.eastLng
            inBounds || TripRepository.haversineMeters(lat, lng, region.centerLat, region.centerLng) <=
                region.radiusKm * 1000.0
        }
        if (inSavedRegion) return true
        val (tx, ty) = SlippyTileMath.latLngToTileXY(lat, lng, 12)
        return tileStore.hasTileOnDisk(12, tx, ty)
    }

    fun buildOfflineNavFallback(
        origin: LatLng,
        destination: LatLng,
        destinationName: String
    ): NavState {
        val distMeters = PolylineDecoder.distanceMeters(origin, destination).toInt()
        val bearingDeg = computeBearingDegrees(origin, destination)
        val cardinal = bearingToCardinal(bearingDeg)
        val estSec = ((distMeters / 1000.0) / 55.0 * 3600.0).toInt().coerceAtLeast(60)
        val mins = (estSec / 60).coerceAtLeast(1)
        val etaStr = if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "$mins min"
        val hasTiles = hasOfflineCoverageNear(origin.latitude, origin.longitude) ||
            hasOfflineCoverageNear(destination.latitude, destination.longitude)
        val modeLabel = if (hasTiles) "Offline map" else "Offline compass"

        return NavState(
            isNavigating = true,
            isLoadingRoute = false,
            isRerouting = false,
            isOfflineGuidance = true,
            destinationName = destinationName,
            destinationLatLng = destination,
            nextInstruction = "$modeLabel bearing $cardinal toward $destinationName",
            maneuverType = "STRAIGHT",
            distanceToTurnMeters = distMeters,
            eta = etaStr,
            remainingDistanceMeters = distMeters,
            polylinePoints = listOf(origin, destination),
            errorMessage = null
        )
    }

    private fun fetchOverpassWaypoints(
        south: Double,
        west: Double,
        north: Double,
        east: Double
    ): List<OfflineWaypoint> {
        return runCatching {
            val overpassQl = String.format(
                Locale.US,
                "[out:json][timeout:10];(node[\"place\"~\"city|town|village\"](%.4f,%.4f,%.4f,%.4f);way[\"highway\"~\"primary|secondary|trunk\"][\"name\"](%.4f,%.4f,%.4f,%.4f););out center 180;",
                south, west, north, east, south, west, north, east
            )
            val body = "data=$overpassQl".toRequestBody("application/x-www-form-urlencoded".toMediaType())
            val req = Request.Builder()
                .url("https://overpass-api.de/api/interpreter")
                .header("User-Agent", "RideMode-MotorcycleNav/1.0")
                .post(body)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@runCatching emptyList()
                val root = JSONObject(raw)
                val elements = root.optJSONArray("elements") ?: return@runCatching emptyList()
                val result = mutableListOf<OfflineWaypoint>()
                val seen = hashSetOf<String>()
                for (i in 0 until elements.length()) {
                    val el = elements.optJSONObject(i) ?: continue
                    val tags = el.optJSONObject("tags") ?: continue
                    val label = tags.optString("name").trim()
                    if (label.isEmpty() || !seen.add(label)) continue
                    val lat = if (el.has("lat")) el.optDouble("lat") else el.optJSONObject("center")?.optDouble("lat") ?: continue
                    val lon = if (el.has("lon")) el.optDouble("lon") else el.optJSONObject("center")?.optDouble("lon") ?: continue
                    result.add(OfflineWaypoint(label, lat, lon))
                }
                result
            }
        }.getOrDefault(emptyList())
    }

    @Suppress("DEPRECATION")
    private fun fetchGeocoderWaypoints(centerLat: Double, centerLng: Double, fallbackName: String): List<OfflineWaypoint> {
        val list = mutableListOf(OfflineWaypoint(fallbackName, centerLat, centerLng))
        if (!Geocoder.isPresent()) return list
        runCatching {
            val geocoder = Geocoder(context, Locale.getDefault())
            val addrs = geocoder.getFromLocation(centerLat, centerLng, 5).orEmpty()
            addrs.forEach { addr ->
                val label = addr.featureName ?: addr.locality ?: addr.subAdminArea
                if (!label.isNullOrBlank()) {
                    list.add(OfflineWaypoint(label, addr.latitude, addr.longitude))
                }
            }
        }
        return list.distinctBy { it.name }
    }

    private fun computeBearingDegrees(from: LatLng, to: LatLng): Double {
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val dLng = Math.toRadians(to.longitude - from.longitude)
        val y = sin(dLng) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLng)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    private fun bearingToCardinal(deg: Double): String {
        val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((deg + 22.5) % 360.0) / 45.0).toInt()
        return dirs[idx.coerceIn(0, dirs.lastIndex)]
    }
}

