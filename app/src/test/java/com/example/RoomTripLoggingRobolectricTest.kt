package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.BrightnessMode
import com.example.data.GpxExporter
import com.example.data.RidePreferencesRepository
import com.example.data.RideSettings
import com.example.data.TripRepository
import com.example.data.db.AppDatabase
import com.example.data.db.TripEntity
import com.example.data.db.TripPointEntity
import com.example.ui.TripDetailScreen
import com.example.ui.theme.RideModeTheme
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h360dp-land-mdpi")
class RoomTripLoggingRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefsRepo: RidePreferencesRepository
    private lateinit var tripRepository: TripRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefsRepo = RidePreferencesRepository(context)
        tripRepository = TripRepository(
            tripDao = db.tripDao(),
            crashLogDao = db.crashLogDao(),
            prefsRepo = prefsRepo
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun tripRepository_logsGpsPointsToRoomAndExportsValidGpxFile() = runBlocking {
        val t0 = 1_700_100_000_000L
        val tripId = tripRepository.startNewTrip(startTime = t0, startedAuto = false)
        assertTrue(tripId > 0L)

        val loggedPoints = listOf(
            TripPointEntity(
                tripId = tripId,
                lat = 37.774900,
                lng = -122.419400,
                speed = 8.5f,
                timestamp = t0,
                accuracyM = 4.2f,
                altitudeM = 12.0,
                hasAltitude = true,
                bearingDeg = 45.0f
            ),
            TripPointEntity(
                tripId = tripId,
                lat = 37.776200,
                lng = -122.417800,
                speed = 16.0f,
                timestamp = t0 + 35_000L,
                accuracyM = 3.8f,
                altitudeM = 28.0,
                hasAltitude = true,
                bearingDeg = 52.0f
            ),
            TripPointEntity(
                tripId = tripId,
                lat = 37.778100,
                lng = -122.415900,
                speed = 21.5f,
                timestamp = t0 + 70_000L,
                accuracyM = 4.0f,
                altitudeM = 34.5,
                hasAltitude = true,
                bearingDeg = 48.0f
            )
        )
        tripRepository.appendPointsBatch(tripId, loggedPoints, currentStats = null)

        val finalized = tripRepository.finalizeTrip(tripId, endTime = t0 + 70_000L)
        assertNotNull(finalized)
        val (savedTrip, pointCount) = finalized!!
        assertEquals(3, pointCount)
        assertTrue(savedTrip.isFinished)
        assertEquals("COMPLETED", savedTrip.status)
        assertTrue("Expected positive haversine distance", savedTrip.distanceKm > 0.3)

        val loaded = tripRepository.getTripWithPoints(tripId)
        assertNotNull(loaded)
        assertEquals(3, loaded!!.second.size)
        assertEquals(t0, loaded.second.first().timestamp)
        assertEquals(t0 + 70_000L, loaded.second.last().timestamp)

        val gpxCacheDir = File(context.cacheDir, "gpx")
        gpxCacheDir.deleteRecursively()
        val uri = GpxExporter.writeGpxToShareCache(context, loaded.first, loaded.second)
        assertNotNull("Expected FileProvider URI for exported GPX", uri)

        val exportedFile = File(gpxCacheDir, GpxExporter.suggestedFileName(loaded.first))
        assertTrue("Expected exported GPX file on disk", exportedFile.exists())
        val xml = exportedFile.readText(Charsets.UTF_8)
        assertTrue(xml.contains("<gpx version=\"1.1\""))
        assertTrue(xml.contains("<bounds minlat=\"37.774900\""))
        assertTrue(xml.contains("<trkpt lat=\"37.778100\" lon=\"-122.415900\">"))
        assertTrue(xml.contains("<ele>34.5</ele>"))
        assertTrue(xml.contains("<speed>21.50</speed>"))
    }

    @Test
    fun tripDetailScreen_displaysPostRideAnalysisAndGloveSizedGpxButtons() {
        val t0 = 1_700_200_000_000L
        val trip = TripEntity(
            id = 5L,
            startTime = t0,
            endTime = t0 + 180_000L,
            distanceKm = 4.25,
            maxSpeed = 88.0f,
            avgSpeed = 54.0f,
            movingTimeSec = 150L,
            stoppedTimeSec = 30L,
            isFinished = true
        )
        val points = listOf(
            TripPointEntity(tripId = 5L, lat = 37.7749, lng = -122.4194, speed = 12f, timestamp = t0, accuracyM = 4f, altitudeM = 15.0, hasAltitude = true),
            TripPointEntity(tripId = 5L, lat = 37.7810, lng = -122.4120, speed = 24f, timestamp = t0 + 90_000L, accuracyM = 5f, altitudeM = 42.0, hasAltitude = true),
            TripPointEntity(tripId = 5L, lat = 37.7860, lng = -122.4060, speed = 18f, timestamp = t0 + 180_000L, accuracyM = 4f, altitudeM = 28.0, hasAltitude = true)
        )

        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    TripDetailScreen(
                        trip = trip,
                        points = points,
                        settings = RideSettings(),
                        onExportGpx = { true },
                        onDeleteTrip = {},
                        onBack = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val headerButtonTags = listOf(
            "trip_detail_back_button",
            "share_gpx_button",
            "export_gpx_button",
            "delete_trip_button"
        )
        val rects = headerButtonTags.map { tag ->
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            val b = node.getBoundsInRoot()
            assertTrue("Expected $tag height >= 72dp", b.bottom.value - b.top.value >= 71.5f)
            tag to Rect(b.left.value, b.top.value, b.right.value, b.bottom.value)
        }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                val (tagA, a) = rects[i]
                val (tagB, b) = rects[j]
                val overlapX = minOf(a.right, b.right) - maxOf(a.left, b.left)
                val overlapY = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                assertFalse("Header overlap between $tagA and $tagB", overlapX > 0.5f && overlapY > 0.5f)
            }
        }

        composeRule.onNodeWithTag("trip_detail_speed_chart").assertIsDisplayed()
        composeRule.onNodeWithTag("trip_detail_pace_breakdown", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("trip_detail_distance_card").assertIsDisplayed()
        composeRule.onNodeWithTag("trip_detail_points_card").assertIsDisplayed()
    }
}
