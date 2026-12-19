package com.example.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.db.TripEntity
import com.example.data.db.TripPointEntity
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object GpxExporter {

    fun suggestedFileName(trip: TripEntity): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US)
        return "RideMode_${fmt.format(Date(trip.startTime))}.gpx"
    }

    fun buildGpxXml(trip: TripEntity, points: List<TripPointEntity>): String {
        val baos = ByteArrayOutputStream()
        writeGpx(trip, points, baos)
        return baos.toString(Charsets.UTF_8.name())
    }

    /**
     * Streams valid GPX 1.1 directly into [outputStream] so even 50,000+ point rides
     * export safely without allocating huge strings in memory.
     */
    fun writeGpx(trip: TripEntity, points: List<TripPointEntity>, outputStream: OutputStream) {
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val titleDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(trip.startTime))
        val metaName = escapeXml("RideMode Trip $titleDate")
        val trkName = escapeXml(
            String.format(Locale.US, "Ride %s (%.2f km)", titleDate, trip.distanceKm)
        )

        val summaryDesc = escapeXml(
            String.format(
                Locale.US,
                "Distance: %.2f km | Avg Speed: %.1f km/h | Max Speed: %.1f km/h | Points: %d",
                trip.distanceKm,
                trip.avgSpeed,
                trip.maxSpeed,
                points.size
            )
        )

        val writer = BufferedWriter(OutputStreamWriter(outputStream, Charsets.UTF_8))
        writer.write("""<?xml version="1.0" encoding="UTF-8"?>""")
        writer.newLine()
        writer.write("""<gpx version="1.1" creator="RideMode" xmlns="http://www.topografix.com/GPX/1/1">""")
        writer.newLine()
        writer.write("""  <metadata>""")
        writer.newLine()
        writer.write("""    <name>$metaName</name>""")
        writer.newLine()
        writer.write("""    <desc>$summaryDesc</desc>""")
        writer.newLine()
        writer.write("""    <time>${isoFormat.format(Date(trip.startTime))}</time>""")
        writer.newLine()
        if (points.isNotEmpty()) {
            var minLat = Double.POSITIVE_INFINITY
            var maxLat = Double.NEGATIVE_INFINITY
            var minLon = Double.POSITIVE_INFINITY
            var maxLon = Double.NEGATIVE_INFINITY
            for (pt in points) {
                if (pt.lat < minLat) minLat = pt.lat
                if (pt.lat > maxLat) maxLat = pt.lat
                if (pt.lng < minLon) minLon = pt.lng
                if (pt.lng > maxLon) maxLon = pt.lng
            }
            writer.write(
                String.format(
                    Locale.US,
                    """    <bounds minlat="%.6f" minlon="%.6f" maxlat="%.6f" maxlon="%.6f"/>""",
                    minLat,
                    minLon,
                    maxLat,
                    maxLon
                )
            )
            writer.newLine()
        }
        writer.write("""  </metadata>""")
        writer.newLine()
        writer.write("""  <trk>""")
        writer.newLine()
        writer.write("""    <name>$trkName</name>""")
        writer.newLine()
        writer.write("""    <desc>$summaryDesc</desc>""")
        writer.newLine()
        writer.write("""    <trkseg>""")
        writer.newLine()
        for (pt in points) {
            val latStr = String.format(Locale.US, "%.6f", pt.lat)
            val lngStr = String.format(Locale.US, "%.6f", pt.lng)
            val spdStr = String.format(Locale.US, "%.2f", pt.speed)
            writer.write("""      <trkpt lat="$latStr" lon="$lngStr">""")
            writer.newLine()
            if (pt.hasAltitude) {
                writer.write(String.format(Locale.US, "        <ele>%.1f</ele>", pt.altitudeM))
                writer.newLine()
            }
            writer.write("""        <time>${isoFormat.format(Date(pt.timestamp))}</time>""")
            writer.newLine()
            if (pt.accuracyM > 0f) {
                val hdop = (pt.accuracyM / 5.0f).coerceAtLeast(0.5f)
                writer.write(String.format(Locale.US, "        <hdop>%.2f</hdop>", hdop))
                writer.newLine()
            }
            writer.write("""        <extensions><speed>$spdStr</speed>""")
            if (pt.bearingDeg > 0f) {
                writer.write(String.format(Locale.US, "<course>%.1f</course>", pt.bearingDeg))
            }
            if (pt.accuracyM > 0f) {
                writer.write(String.format(Locale.US, "<accuracy_m>%.1f</accuracy_m>", pt.accuracyM))
            }
            writer.write("""</extensions>""")
            writer.newLine()
            writer.write("""      </trkpt>""")
            writer.newLine()
        }
        writer.write("""    </trkseg>""")
        writer.newLine()
        writer.write("""  </trk>""")
        writer.newLine()
        writer.write("""</gpx>""")
        writer.newLine()
        writer.flush()
    }

    fun computeElevationGainMeters(points: List<TripPointEntity>): Double {
        val withEle = points.filter { it.hasAltitude }
        if (withEle.size < 2) return 0.0
        var gain = 0.0
        var lastEle = withEle.first().altitudeM
        for (i in 1 until withEle.size) {
            val diff = withEle[i].altitudeM - lastEle
            if (diff >= 1.5) {
                gain += diff
                lastEle = withEle[i].altitudeM
            } else if (diff <= -1.5) {
                lastEle = withEle[i].altitudeM
            }
        }
        return gain
    }

    fun writeGpxToShareCache(
        context: Context,
        trip: TripEntity,
        points: List<TripPointEntity>
    ): Uri? {
        val gpxDir = File(context.cacheDir, "gpx").apply { mkdirs() }
        // Clean stale GPX cache files older than 24h
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        gpxDir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                runCatching { file.delete() }
            }
        }
        val outFile = File(gpxDir, suggestedFileName(trip))
        FileOutputStream(outFile).use { fos ->
            writeGpx(trip, points, fos)
        }
        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        }.getOrNull()
    }

    fun writeAllTripsZip(
        tripsWithPoints: List<Pair<TripEntity, List<TripPointEntity>>>,
        outputStream: OutputStream
    ) {
        ZipOutputStream(outputStream).use { zip ->
            val usedNames = hashSetOf<String>()
            tripsWithPoints.forEach { (trip, pts) ->
                var entryName = suggestedFileName(trip)
                if (!usedNames.add(entryName)) {
                    entryName = "RideMode_${trip.id}_${entryName}"
                }
                zip.putNextEntry(ZipEntry(entryName))
                writeGpx(trip, pts, zip)
                zip.closeEntry()
            }
        }
    }

    /**
     * Downsamples very long routes for map polyline rendering while preserving start/end points.
     * Full point lists are always exported in GPX.
     */
    fun downsampleForMap(points: List<TripPointEntity>, maxPoints: Int = 300): List<TripPointEntity> {
        if (points.size <= maxPoints || maxPoints < 2) return points
        val step = (points.size - 1).toDouble() / (maxPoints - 1).toDouble()
        val sampled = ArrayList<TripPointEntity>(maxPoints)
        for (i in 0 until maxPoints - 1) {
            val idx = (i * step).toInt().coerceIn(0, points.lastIndex)
            sampled.add(points[idx])
        }
        sampled.add(points.last())
        return sampled
    }

    private fun escapeXml(input: String): String {
        return buildString(input.length) {
            for (ch in input) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> append(ch)
                }
            }
        }
    }
}
