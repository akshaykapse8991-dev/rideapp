package com.example.ui

import kotlinx.serialization.Serializable

@Serializable
object DashboardRoute

@Serializable
object MapsRoute

@Serializable
object MusicRoute

@Serializable
object CallsRoute

@Serializable
object TripsRoute

@Serializable
data class TripDetailRoute(val tripId: Long)

@Serializable
object SettingsRoute

@Serializable
object EmergencyContactsRoute

@Serializable
data class PermissionFlowRoute(
    val featureScope: String,
    val nextRoute: String
)

enum class FeaturePermissionScope {
    RIDE_TRACKING,
    AUTO_RIDE,
    MAPS,
    MUSIC,
    CALLS,
    SOS,
    VOICE_COMMAND
}
