package com.example

import com.example.data.GpxExporter
import com.example.data.RideSettings
import com.example.data.RideTrackAnalyzer
import com.example.data.SolarTwilightCalculator
import com.example.data.SpeedUnit
import com.example.data.TripRepository
import com.example.data.db.TripEntity
import com.example.data.db.TripPointEntity
import com.example.nav.PolylineDecoder
import com.example.nav.RoadSpeedLimitDto
import com.example.nav.SpeedLimitMonitor
import com.example.nav.SpeedLimitsResponse
import com.example.ride.CrashDetector
import com.example.ride.RideState
import com.example.voice.VoiceAction
import com.example.voice.VoiceCommandCategory
import com.example.voice.VoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.TimeZone

class RideModeLogicTest {

    @Test
    fun crashDetector_requiresImpactDropAndStillness() {
        var triggered = false
        val detector = CrashDetector { _, _ -> triggered = true }
        detector.setSensitivityG(4.0f)

        val t0 = 1_000_000L
        detector.onLocationSpeed(15.0f, t0)
        detector.onAccelerometerSample(50f, 0f, 0f, t0 + 200L)
        assertFalse(triggered)

        detector.onLocationSpeed(0.2f, t0 + 1_500L)
        assertFalse(triggered)

        detector.onAccelerometerSample(0f, 9.81f, 0f, t0 + 10_500L)
        assertFalse(triggered)

        detector.onLocationSpeed(0.1f, t0 + 11_600L)
        assertTrue(triggered)
    }

    @Test
    fun crashDetector_ignoresPotholeIfStillMoving() {
        var triggered = false
        val detector = CrashDetector { _, _ -> triggered = true }
        detector.setSensitivityG(4.0f)

        val t0 = 2_000_000L
        detector.onLocationSpeed(12.0f, t0)
        detector.onAccelerometerSample(48f, 0f, 0f, t0 + 200L)
        detector.onLocationSpeed(11.0f, t0 + 4_000L)
        detector.onLocationSpeed(0.0f, t0 + 15_000L)
        assertFalse(triggered)
    }

    @Test
    fun polylineDecoder_decodesStandardEncodedPolyline() {
        val points = PolylineDecoder.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        assertEquals(3, points.size)
        assertEquals(38.5, points[0].latitude, 0.001)
        assertEquals(-120.2, points[0].longitude, 0.001)
    }

    @Test
    fun gpxExporter_outputsValidGpxTrackXml_downsampleAndZip() {
        val trip = TripEntity(id = 7, startTime = 1_700_000_000_000L, endTime = 1_700_000_600_000L, distanceKm = 12.4, avgSpeed = 42.0f, maxSpeed = 78.5f)
        val pts = listOf(
            TripPointEntity(tripId = 7, lat = 37.7749, lng = -122.4194, speed = 12.5f, timestamp = 1_700_000_000_000L, accuracyM = 6.0f, altitudeM = 15.0, hasAltitude = true, bearingDeg = 90.0f),
            TripPointEntity(tripId = 7, lat = 37.7755, lng = -122.4180, speed = 14.0f, timestamp = 1_700_000_010_000L, accuracyM = 5.0f, altitudeM = 28.5, hasAltitude = true, bearingDeg = 85.0f)
        )
        val xml = GpxExporter.buildGpxXml(trip, pts)
        assertTrue(xml.contains("<gpx version=\"1.1\""))
        assertTrue(xml.contains("<bounds minlat=\"37.774900\" minlon=\"-122.419400\" maxlat=\"37.775500\" maxlon=\"-122.418000\"/>"))
        assertTrue(xml.contains("lat=\"37.774900\" lon=\"-122.419400\""))
        assertTrue(xml.contains("<ele>15.0</ele>"))
        assertTrue(xml.contains("<hdop>1.20</hdop>"))
        assertTrue(xml.contains("<course>90.0</course>"))
        assertTrue(xml.contains("Points: 2"))
        assertEquals(13.5, GpxExporter.computeElevationGainMeters(pts), 0.01)

        val manyPoints = (0 until 500).map { i ->
            TripPointEntity(tripId = 7, lat = 37.0 + i * 0.001, lng = -122.0, speed = 10f, timestamp = 1_700_000_000_000L + i * 1000L)
        }
        val sampled = GpxExporter.downsampleForMap(manyPoints, maxPoints = 300)
        assertEquals(300, sampled.size)
        assertEquals(manyPoints.first(), sampled.first())
        assertEquals(manyPoints.last(), sampled.last())

        val baos = ByteArrayOutputStream()
        GpxExporter.writeAllTripsZip(listOf(trip to pts), baos)
        val zipBytes = baos.toByteArray()
        assertTrue(zipBytes.size > 40)
        assertEquals('P'.code.toByte(), zipBytes[0])
        assertEquals('K'.code.toByte(), zipBytes[1])
    }

    @Test
    fun tripRepository_filtersUnrealisticGpsJumps() {
        val pts = listOf(
            TripPointEntity(tripId = 1, lat = 37.7749, lng = -122.4194, speed = 15f, timestamp = 1_000L),
            TripPointEntity(tripId = 1, lat = 37.7751, lng = -122.4194, speed = 15f, timestamp = 2_000L), // ~22 m in 1s (valid)
            TripPointEntity(tripId = 1, lat = 38.7751, lng = -122.4194, speed = 15f, timestamp = 3_000L)  // ~111 km in 1s (ignored jump)
        )
        val distKm = TripRepository.computeDistanceKm(pts)
        assertTrue("Expected realistic segment only (<0.1 km), was $distKm", distKm in 0.01..0.1)
    }

    @Test
    fun voiceCommandParser_recognizesNavigationMusicAndSosCommands() {
        assertEquals(VoiceAction.NavigateHome, VoiceCommandParser.parse("Navigate home"))
        assertEquals(VoiceAction.NavigateWork, VoiceCommandParser.parse("Take me to work"))
        assertEquals(
            VoiceAction.NavigateToPlace("Golden Gate Bridge"),
            VoiceCommandParser.parse("Navigate to Golden Gate Bridge")
        )
        assertEquals(
            VoiceAction.NavigateToPlace("Yosemite"),
            VoiceCommandParser.parse("Ride to Yosemite")
        )
        assertEquals(VoiceAction.StopNavigation, VoiceCommandParser.parse("Cancel navigation"))
        assertEquals(VoiceAction.SpeakNavStatus, VoiceCommandParser.parse("What is my ETA"))
        assertEquals(VoiceAction.SpeakNavStatus, VoiceCommandParser.parse("What's my ETA"))
        assertEquals(
            VoiceAction.LaunchExternalNav("com.google.android.apps.maps"),
            VoiceCommandParser.parse("Open Google Maps")
        )
        assertEquals(
            VoiceAction.LaunchExternalNav("com.waze"),
            VoiceCommandParser.parse("Launch Waze")
        )
        assertEquals(VoiceAction.PlayMusic, VoiceCommandParser.parse("Play music"))
        assertEquals(
            VoiceAction.PlayTrackQuery("Highway Star"),
            VoiceCommandParser.parse("Play Highway Star")
        )
        assertEquals(VoiceAction.PauseMusic, VoiceCommandParser.parse("Pause"))
        assertEquals(VoiceAction.PauseMusic, VoiceCommandParser.parse("Stop playback"))
        assertEquals(VoiceAction.NextTrack, VoiceCommandParser.parse("Next song"))
        assertEquals(VoiceAction.NextTrack, VoiceCommandParser.parse("Skip to next"))
        assertEquals(VoiceAction.PreviousTrack, VoiceCommandParser.parse("Previous song"))
        assertEquals(VoiceAction.PreviousTrack, VoiceCommandParser.parse("Last track"))
        assertEquals(VoiceAction.PreviousTrack, VoiceCommandParser.parse("Restart song"))
        assertEquals(VoiceAction.SpeakNowPlaying, VoiceCommandParser.parse("What song is this"))
        assertEquals(VoiceAction.VolumeUp, VoiceCommandParser.parse("Volume up"))
        assertEquals(VoiceAction.VolumeDown, VoiceCommandParser.parse("Volume down"))
        assertEquals(VoiceAction.TriggerSos, VoiceCommandParser.parse("Trigger SOS emergency"))

        val navSummary = VoiceCommandParser.describe(VoiceAction.NavigateHome)
        assertEquals(VoiceCommandCategory.NAVIGATION, navSummary.category)
        assertEquals("NAVIGATE HOME", navSummary.label)
        assertFalse(navSummary.isError)

        val mediaSummary = VoiceCommandParser.describe(VoiceAction.NextTrack)
        assertEquals(VoiceCommandCategory.MEDIA, mediaSummary.category)
        assertEquals("NEXT TRACK", mediaSummary.label)
        assertFalse(mediaSummary.isError)

        val safetySummary = VoiceCommandParser.describe(VoiceAction.TriggerSos)
        assertEquals(VoiceCommandCategory.SAFETY, safetySummary.category)
        assertEquals("TRIGGER SOS ALERT", safetySummary.label)
        assertFalse(safetySummary.isError)

        val errSummary = VoiceCommandParser.describe(VoiceAction.Unrecognized("gibberish"))
        assertEquals(VoiceCommandCategory.ERROR, errSummary.category)
        assertTrue(errSummary.isError)
    }

    @Test
    fun solarTwilightCalculator_detectsNightAfterSunset() {
        val tz = TimeZone.getTimeZone("America/Los_Angeles")
        val noonCal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.JUNE, 21, 13, 0, 0)
        }
        val nightCal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.JUNE, 21, 22, 30, 0)
        }
        assertFalse(
            SolarTwilightCalculator.isNightTime(
                latitude = 37.7749,
                longitude = -122.4194,
                hasLocationFix = true,
                nowMillis = noonCal.timeInMillis,
                timeZone = tz
            )
        )
        assertTrue(
            SolarTwilightCalculator.isNightTime(
                latitude = 37.7749,
                longitude = -122.4194,
                hasLocationFix = true,
                nowMillis = nightCal.timeInMillis,
                timeZone = tz
            )
        )
    }

    @Test
    fun speedLimitMonitor_buildsPathAndParsesKphAndMphResponses() {
        val path = SpeedLimitMonitor.buildPathParam(
            listOf(37.7749 to -122.4194, 37.7760 to -122.4180)
        )
        assertEquals("37.774900,-122.419400|37.776000,-122.418000", path)

        val kphResponse = SpeedLimitsResponse(
            speedLimits = listOf(
                RoadSpeedLimitDto(placeId = "place_a", speedLimit = 60.0, units = "KPH")
            )
        )
        val parsedKph = SpeedLimitMonitor.parseSpeedLimit(kphResponse)
        assertNotNull(parsedKph)
        assertEquals(60, parsedKph?.value)
        assertEquals(SpeedUnit.KMH, parsedKph?.unit)
        assertEquals(60f, parsedKph?.kmh ?: 0f, 0.01f)
        assertEquals("place_a", parsedKph?.placeId)

        val mphResponse = SpeedLimitsResponse(
            speedLimits = listOf(
                RoadSpeedLimitDto(placeId = "place_b", speedLimit = 45.0, units = "MPH")
            )
        )
        val parsedMph = SpeedLimitMonitor.parseSpeedLimit(mphResponse)
        assertNotNull(parsedMph)
        assertEquals(45, parsedMph?.value)
        assertEquals(SpeedUnit.MPH, parsedMph?.unit)
        assertEquals(72.42f, parsedMph?.kmh ?: 0f, 0.05f)

        val emptyResponse = SpeedLimitsResponse(speedLimits = emptyList())
        assertNull(SpeedLimitMonitor.parseSpeedLimit(emptyResponse))
    }

    @Test
    fun rideState_prefersLiveRoadSpeedLimitAndConvertsUnitsAccurately() {
        val stateWithRoadLimit = RideState(
            hasLocationFix = true,
            speedMps = 22.22f, // ~80 km/h
            roadSpeedLimitValue = 60,
            roadSpeedLimitUnit = SpeedUnit.KMH,
            roadSpeedLimitKmh = 60f,
            roadSpeedLimitPlaceId = "place_1"
        )
        val highManualSettings = RideSettings(speedUnit = SpeedUnit.KMH, speedAlertKmh = 120)
        assertTrue(stateWithRoadLimit.hasRoadSpeedLimit())
        assertEquals(60, stateWithRoadLimit.effectiveSpeedLimitDisplay(highManualSettings))
        assertTrue(stateWithRoadLimit.isExceedingSpeedLimit(highManualSettings))

        val mphSettings = RideSettings(speedUnit = SpeedUnit.MPH, speedAlertKmh = 120)
        assertEquals(37, stateWithRoadLimit.effectiveSpeedLimitDisplay(mphSettings))

        val stateWithinLimit = stateWithRoadLimit.copy(speedMps = 13.89f) // ~50 km/h
        assertFalse(stateWithinLimit.isExceedingSpeedLimit(highManualSettings))

        val fallbackState = RideState(
            hasLocationFix = true,
            speedMps = 27.78f // 100 km/h
        )
        assertFalse(fallbackState.hasRoadSpeedLimit())
        assertEquals(90, fallbackState.effectiveSpeedLimitDisplay(RideSettings(speedUnit = SpeedUnit.KMH, speedAlertKmh = 90)))
        assertTrue(fallbackState.isExceedingSpeedLimit(RideSettings(speedUnit = SpeedUnit.KMH, speedAlertKmh = 90)))
    }

    @Test
    fun rideTrackAnalyzer_computesPostRideMetricsSpeedSeriesAndPaceZones() {
        val t0 = 1_700_000_000_000L
        val trip = TripEntity(
            id = 9L,
            startTime = t0,
            endTime = t0 + 40_000L,
            distanceKm = 0.65,
            maxSpeed = 90f,
            avgSpeed = 58.5f,
            movingTimeSec = 30L,
            stoppedTimeSec = 10L,
            isFinished = true
        )
        val points = listOf(
            TripPointEntity(tripId = 9L, lat = 37.7749, lng = -122.4194, speed = 0.2f, timestamp = t0, accuracyM = 4.0f, altitudeM = 20.0, hasAltitude = true),
            TripPointEntity(tripId = 9L, lat = 37.7755, lng = -122.4190, speed = 10.0f, timestamp = t0 + 10_000L, accuracyM = 6.0f, altitudeM = 35.0, hasAltitude = true),
            TripPointEntity(tripId = 9L, lat = 37.7768, lng = -122.4182, speed = 20.0f, timestamp = t0 + 20_000L, accuracyM = 5.0f, altitudeM = 50.0, hasAltitude = true),
            TripPointEntity(tripId = 9L, lat = 37.7785, lng = -122.4170, speed = 25.0f, timestamp = t0 + 30_000L, accuracyM = 5.0f, altitudeM = 42.0, hasAltitude = true)
        )
        val analysis = RideTrackAnalyzer.analyze(trip, points)
        assertEquals(4, analysis.pointCount)
        assertEquals(40L, analysis.totalDurationSec)
        assertEquals(30L, analysis.movingDurationSec)
        assertEquals(10L, analysis.stoppedDurationSec)
        assertEquals(90f, analysis.maxSpeedKmh, 0.1f)
        assertEquals(5.0f, analysis.avgAccuracyM, 0.01f)
        assertEquals(10.0f, analysis.sampleIntervalSec, 0.01f)
        assertTrue(analysis.hasElevation)
        assertEquals(30.0, analysis.elevationGainM, 0.01)
        assertEquals(8.0, analysis.elevationLossM, 0.01)
        assertEquals(25, analysis.stoppedPercent)
        assertEquals(25, analysis.cruisePercent)
        assertEquals(50, analysis.highwayPercent)
        assertEquals(4, analysis.speedSeriesKmh.size)
    }
}
