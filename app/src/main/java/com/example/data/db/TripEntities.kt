package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "trips")
data class TripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val startTime: Long,
    val endTime: Long = 0L,
    val distanceKm: Double = 0.0,
    val maxSpeed: Float = 0f,
    val avgSpeed: Float = 0f,
    val movingTimeSec: Long = 0L,
    val stoppedTimeSec: Long = 0L,
    val startedAuto: Boolean = false,
    val status: String = "ACTIVE",
    val isFinished: Boolean = false
)

@Entity(
    tableName = "trip_points",
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["id"],
            childColumns = ["tripId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tripId")]
)
data class TripPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val tripId: Long,
    val lat: Double,
    val lng: Double,
    val speed: Float,
    val timestamp: Long,
    val accuracyM: Float = 0f,
    val altitudeM: Double = 0.0,
    val hasAltitude: Boolean = false,
    val bearingDeg: Float = 0f
)

@Entity(tableName = "crash_logs")
data class CrashLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestamp: Long,
    val peakGForce: Float,
    val speedDropKmh: Float,
    val outcome: String,
    val isTestMode: Boolean,
    val lat: Double,
    val lng: Double
)
