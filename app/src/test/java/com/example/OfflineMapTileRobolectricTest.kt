package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.BrightnessMode
import com.example.data.OfflineMapTileStore
import com.example.data.OfflineRegion
import com.example.data.OfflineRegionCatalogPreset
import com.example.data.OfflineRegionRepository
import com.example.data.OfflineTileDownloadProgress
import com.example.data.SlippyTileMath
import com.example.ui.OfflineRegionsDialog
import com.example.ui.theme.RideModeTheme
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.TileProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h360dp-land-mdpi")
class OfflineMapTileRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var samplePngBytes: ByteArray
    private var serverSocket: ServerSocket? = null
    private val serverRunning = AtomicBoolean(false)
    private val serverExecutor = Executors.newCachedThreadPool()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(34, 48, 66))
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
        bmp.recycle()
        samplePngBytes = baos.toByteArray()
    }

    @After
    fun tearDown() {
        serverRunning.set(false)
        runCatching { serverSocket?.close() }
        serverExecutor.shutdownNow()
        java.io.File(context.filesDir, "offline_tiles").deleteRecursively()
        java.io.File(context.filesDir, "offline_regions").deleteRecursively()
    }

    private fun startLocalTileServer(): Int {
        val ss = ServerSocket(0)
        serverSocket = ss
        serverRunning.set(true)
        val payload = samplePngBytes
        serverExecutor.submit {
            while (serverRunning.get()) {
                val client = runCatching { ss.accept() }.getOrNull() ?: break
                serverExecutor.submit {
                    runCatching {
                        client.use { sock ->
                            val reader = sock.getInputStream().bufferedReader()
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            val header = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: image/png\r\n" +
                                    "Content-Length: ${payload.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray()
                            val out = sock.getOutputStream()
                            out.write(header)
                            out.write(payload)
                            out.flush()
                        }
                    }
                }
            }
        }
        return ss.localPort
    }

    @Test
    fun slippyTileMath_roundTripsCoordinatesAndRespectsTileBudget() {
        val lat = 37.7749
        val lng = -122.4194
        val zoom = 13
        val (tx, ty) = SlippyTileMath.latLngToTileXY(lat, lng, zoom)
        val tileBounds = SlippyTileMath.tileXYToBounds(tx, ty, zoom)

        assertTrue("Expected lat inside tile bounds $tileBounds", lat in tileBounds.southLat..tileBounds.northLat)
        assertTrue("Expected lng inside tile bounds $tileBounds", lng in tileBounds.westLng..tileBounds.eastLng)

        val bounds = SlippyTileMath.boundsForCenterRadius(lat, lng, 25)
        val (range, plan) = SlippyTileMath.buildTilePlan(bounds, radiusKm = 25, maxTotalTiles = 200)
        assertTrue(plan.isNotEmpty())
        assertTrue(plan.size <= 200)
        assertTrue(range.first >= 10)
    }

    @Test
    fun tileStore_downloadsTilesServesExactAndOverzoomAndCleansOrphansOnDelete() = runBlocking {
        val port = startLocalTileServer()
        val store = OfflineMapTileStore(
            context = context,
            tileUrlBuilders = listOf { z, x, y -> "http://127.0.0.1:$port/$z/$x/$y.png" }
        )

        val bounds = SlippyTileMath.boundsForCenterRadius(37.7749, -122.4194, 5)
        val summaryA = store.downloadTilesForBounds(
            regionId = "region_a",
            regionName = "SF Test A",
            bounds = bounds,
            radiusKm = 10,
            maxTotalTiles = 25
        )
        assertTrue(summaryA.tileCount > 0)
        assertEquals(0, summaryA.failedTiles)
        assertTrue(store.totalTileCount.value == summaryA.tileCount)

        // Exact cached tile retrieval via Google Maps TileProvider
        val maxZ = summaryA.maxZoom
        val (cx, cy) = SlippyTileMath.latLngToTileXY(37.7749, -122.4194, maxZ)
        val exactTile = store.tileProvider.getTile(cx, cy, maxZ)
        assertNotNull(exactTile)
        assertFalse(exactTile == TileProvider.NO_TILE)
        assertEquals(256, exactTile?.width)
        assertEquals(256, exactTile?.height)
        assertTrue((exactTile?.data?.size ?: 0) > 64)

        // Overzoom synthesis one zoom level deeper than cached maxZoom
        val overzoomTile = store.tileProvider.getTile(cx * 2, cy * 2, maxZ + 1)
        assertNotNull(overzoomTile)
        assertFalse(overzoomTile == TileProvider.NO_TILE)
        assertTrue((overzoomTile?.data?.size ?: 0) > 64)

        // Second overlapping region sharing same tiles
        val summaryB = store.downloadTilesForBounds(
            regionId = "region_b",
            regionName = "SF Test B",
            bounds = bounds,
            radiusKm = 10,
            maxTotalTiles = 25
        )
        assertEquals(summaryA.tileCount, summaryB.tileCount)

        // Deleting region A must preserve shared tiles still referenced by region B
        store.deleteRegionManifest("region_a")
        assertEquals(summaryB.tileCount, store.totalTileCount.value)
        assertTrue(store.hasTileOnDisk(maxZ, cx, cy))

        // Deleting region B must remove now-unreferenced tiles from disk
        store.deleteRegionManifest("region_b")
        assertEquals(0, store.totalTileCount.value)
        assertFalse(store.hasTileOnDisk(maxZ, cx, cy))
        assertEquals(TileProvider.NO_TILE, store.tileProvider.getTile(cx, cy, maxZ))
    }

    @Test
    fun offlineRegionRepository_savesRegionWithTilesAndBuildsOfflineGuidance() = runBlocking {
        val port = startLocalTileServer()
        val store = OfflineMapTileStore(
            context = context,
            tileUrlBuilders = listOf { z, x, y -> "http://127.0.0.1:$port/$z/$x/$y.png" }
        )
        val repo = OfflineRegionRepository(context, store)

        val result = repo.downloadRegion(
            name = "Bay Test",
            centerLat = 37.7749,
            centerLng = -122.4194,
            radiusKm = 10,
            maxTotalTiles = 18
        )
        assertTrue(result.isSuccess)
        val saved = result.getOrThrow()
        assertTrue(saved.tileCount in 1..18)
        assertTrue(repo.hasOfflineCoverageNear(37.7749, -122.4194))

        val navFallback = repo.buildOfflineNavFallback(
            origin = LatLng(37.7749, -122.4194),
            destination = LatLng(37.7850, -122.4090),
            destinationName = "Twin Peaks"
        )
        assertTrue(navFallback.isNavigating)
        assertTrue(navFallback.isOfflineGuidance)
        assertTrue(navFallback.nextInstruction.contains("Offline map"))
        assertEquals(2, navFallback.polylinePoints.size)

        repo.deleteRegion(saved.id)
        assertTrue(repo.regions.value.isEmpty())
        assertEquals(0, repo.totalTileCount.value)
    }

    @Test
    fun offlineRegionsDialog_displaysControlsProgressAndActions() {
        var requestedRadius = 0
        var toggledLayer = false
        var focusedRegionId: String? = null
        var cancelled = false
        var isDownloading by androidx.compose.runtime.mutableStateOf(true)

        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    OfflineRegionsDialog(
                        targetLat = 37.7749,
                        targetLng = -122.4194,
                        offlineRegions = listOf(
                            OfflineRegion(
                                id = "reg_1",
                                name = "Bay Area",
                                centerLat = 37.7749,
                                centerLng = -122.4194,
                                radiusKm = 25,
                                waypointCount = 42,
                                sizeKb = 2400,
                                downloadedAtMs = 1_700_000_000_000L,
                                tileCount = 185,
                                minZoom = 10,
                                maxZoom = 14
                            )
                        ),
                        offlinePresets = listOf(
                            OfflineRegionCatalogPreset("bay_area", "San Francisco Bay Area", 37.7749, -122.4194, 25)
                        ),
                        downloadingRegion = if (isDownloading) "Bay Area" else null,
                        downloadProgress = if (isDownloading) {
                            OfflineTileDownloadProgress(
                                regionName = "Bay Area",
                                downloadedTiles = 60,
                                totalTiles = 180,
                                bytesDownloaded = 512_000L
                            )
                        } else null,
                        downloadError = null,
                        offlineTotalTiles = 185,
                        offlineCacheSizeKb = 2400,
                        isOfflineLayerActive = true,
                        isDeviceOffline = false,
                        onToggleOfflineLayer = { toggledLayer = true },
                        onDownloadArea = { _, _, radius, _ -> requestedRadius = radius },
                        onDownloadPreset = {},
                        onCancelDownload = {
                            cancelled = true
                            isDownloading = false
                        },
                        onClearError = {},
                        onFocusRegion = { focusedRegionId = it.id },
                        onDeleteRegion = {},
                        onClearAll = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("offline_download_progress_card").assertIsDisplayed()
        composeRule.onNodeWithTag("cancel_offline_download_button").assertIsDisplayed().performClick()
        assertTrue(cancelled)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("toggle_offline_tile_layer").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(toggledLayer)

        composeRule.onNodeWithTag("offline_radius_40").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("download_current_area_offline")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(72.dp)
            .performClick()
        assertEquals(40, requestedRadius)

        composeRule.onNodeWithTag("view_offline_region_reg_1").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("reg_1", focusedRegionId)
    }
}
