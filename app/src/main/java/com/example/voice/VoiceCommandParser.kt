package com.example.voice

import java.util.Locale

enum class VoiceCommandCategory {
    NONE,
    NAVIGATION,
    MEDIA,
    SAFETY,
    SYSTEM,
    ERROR
}

data class VoiceCommandSummary(
    val category: VoiceCommandCategory,
    val label: String,
    val isError: Boolean = false
)

sealed interface VoiceAction {
    // Navigation
    data object NavigateHome : VoiceAction
    data object NavigateWork : VoiceAction
    data class NavigateToPlace(val query: String) : VoiceAction
    data class LaunchExternalNav(val preferredApp: String? = null) : VoiceAction
    data object SpeakNavStatus : VoiceAction
    data object OpenMaps : VoiceAction
    data object StopNavigation : VoiceAction

    // Media Playback
    data object PlayMusic : VoiceAction
    data class PlayTrackQuery(val query: String) : VoiceAction
    data object PauseMusic : VoiceAction
    data object NextTrack : VoiceAction
    data object PreviousTrack : VoiceAction
    data object VolumeUp : VoiceAction
    data object VolumeDown : VoiceAction
    data object SpeakNowPlaying : VoiceAction
    data object OpenMusic : VoiceAction

    // Ride & Safety
    data object TriggerSos : VoiceAction
    data object StartRide : VoiceAction
    data object StopRide : VoiceAction

    // Cockpit Screens
    data object OpenTrips : VoiceAction
    data object OpenCalls : VoiceAction
    data object OpenSettings : VoiceAction

    data class Unrecognized(val rawText: String) : VoiceAction
}

object VoiceCommandParser {

    fun parse(rawTranscript: String): VoiceAction {
        val trimmed = rawTranscript.trim()
        val text = trimmed.lowercase(Locale.US)
        if (text.isBlank()) return VoiceAction.Unrecognized(rawTranscript)

        // 1. Highest priority: SOS / Emergency
        if (
            text == "sos" ||
            text.contains("trigger sos") ||
            text.contains("send sos") ||
            text.contains("emergency") ||
            text.contains("help me") ||
            text.contains("call help")
        ) {
            return VoiceAction.TriggerSos
        }

        // 2. Ride lifecycle
        if (text.contains("start ride") || text.contains("begin ride")) {
            return VoiceAction.StartRide
        }
        if (text.contains("stop ride") || text.contains("end ride")) {
            return VoiceAction.StopRide
        }

        // 3. Navigation commands
        if (text.contains("stop navigation") || text.contains("end navigation") ||
            text.contains("cancel navigation") || text.contains("cancel route") ||
            text.contains("stop route")
        ) {
            return VoiceAction.StopNavigation
        }
        if (text.contains("what is my eta") || text.contains("what's my eta") ||
            text.contains("how far") || text.contains("remaining time") ||
            text.contains("next turn") || text == "eta" || text == "navigation status"
        ) {
            return VoiceAction.SpeakNavStatus
        }
        if (text.contains("open google maps") || text.contains("launch google maps") ||
            text.contains("navigate with google maps")
        ) {
            return VoiceAction.LaunchExternalNav("com.google.android.apps.maps")
        }
        if (text.contains("open waze") || text.contains("launch waze") ||
            text.contains("navigate with waze")
        ) {
            return VoiceAction.LaunchExternalNav("com.waze")
        }
        if (text.contains("navigate home") || text.contains("go home") ||
            text.contains("take me home") || text.contains("directions home") ||
            text.contains("route home") || text.contains("ride home")
        ) {
            return VoiceAction.NavigateHome
        }
        if (text.contains("navigate to work") || text.contains("navigate work") ||
            text.contains("go to work") || text.contains("go work") ||
            text.contains("take me to work") || text.contains("directions to work") ||
            text.contains("ride to work")
        ) {
            return VoiceAction.NavigateWork
        }

        val navPrefixes = listOf(
            "navigate to ",
            "directions to ",
            "take me to ",
            "ride to ",
            "drive to ",
            "route to ",
            "go to ",
            "search for ",
            "find "
        )
        for (prefix in navPrefixes) {
            val idx = text.indexOf(prefix)
            if (idx >= 0) {
                val query = trimmed.substring(idx + prefix.length).trim()
                if (query.isNotBlank()) {
                    return VoiceAction.NavigateToPlace(query)
                }
            }
        }
        if (text == "maps" || text.contains("open maps") || text.contains("open navigation")) {
            return VoiceAction.OpenMaps
        }

        // 4. Media Playback commands
        if (text.contains("what's playing") || text.contains("whats playing") ||
            text.contains("what is playing") || text.contains("what song is this") ||
            text.contains("current song") || text.contains("current track")
        ) {
            return VoiceAction.SpeakNowPlaying
        }
        if (text.contains("next track") || text.contains("next song") ||
            text == "next" || text == "skip" || text.contains("skip track") ||
            text.contains("skip song") || text.contains("skip to next")
        ) {
            return VoiceAction.NextTrack
        }
        if (text.contains("previous track") || text.contains("previous song") ||
            text == "previous" || text.contains("back track") ||
            text.contains("last song") || text.contains("last track") ||
            text.contains("restart song") || text.contains("replay song")
        ) {
            return VoiceAction.PreviousTrack
        }
        if (text.contains("pause music") || text.contains("stop music") ||
            text.contains("pause song") || text.contains("pause playback") ||
            text.contains("stop playback") || text == "pause"
        ) {
            return VoiceAction.PauseMusic
        }
        if (text == "play music" || text == "resume music" || text == "start music" ||
            text == "resume playback" || text == "play" || text == "resume"
        ) {
            return VoiceAction.PlayMusic
        }
        if (text.startsWith("play ")) {
            val songQuery = trimmed.substring("play ".length).trim()
            if (songQuery.equals("music", ignoreCase = true) ||
                songQuery.equals("songs", ignoreCase = true) ||
                songQuery.equals("audio", ignoreCase = true)
            ) {
                return VoiceAction.PlayMusic
            }
            if (songQuery.isNotBlank()) {
                return VoiceAction.PlayTrackQuery(songQuery)
            }
        }
        if (text.contains("volume up") || text.contains("louder") ||
            text.contains("turn up") || text.contains("increase volume")
        ) {
            return VoiceAction.VolumeUp
        }
        if (text.contains("volume down") || text.contains("quieter") ||
            text.contains("turn down") || text.contains("lower volume") ||
            text.contains("decrease volume")
        ) {
            return VoiceAction.VolumeDown
        }
        if (text == "music" || text.contains("open music")) {
            return VoiceAction.OpenMusic
        }

        // 5. Screen shortcuts
        if (text.contains("trips") || text.contains("history")) return VoiceAction.OpenTrips
        if (text.contains("calls") || text.contains("messages")) return VoiceAction.OpenCalls
        if (text.contains("settings") || text.contains("setup")) return VoiceAction.OpenSettings

        return VoiceAction.Unrecognized(rawTranscript)
    }

    fun describe(action: VoiceAction): VoiceCommandSummary {
        return when (action) {
            VoiceAction.NavigateHome -> VoiceCommandSummary(VoiceCommandCategory.NAVIGATION, "NAVIGATE HOME")
            VoiceAction.NavigateWork -> VoiceCommandSummary(VoiceCommandCategory.NAVIGATION, "NAVIGATE TO WORK")
            is VoiceAction.NavigateToPlace -> VoiceCommandSummary(VoiceCommandCategory.NAVIGATION, "NAVIGATE: ${action.query}")
            is VoiceAction.LaunchExternalNav -> {
                val appLabel = when (action.preferredApp) {
                    "com.waze" -> "OPEN WAZE"
                    "com.google.android.apps.maps" -> "OPEN GOOGLE MAPS"
                    else -> "EXTERNAL NAVIGATION"
                }
                VoiceCommandSummary(VoiceCommandCategory.NAVIGATION, appLabel)
            }
            VoiceAction.SpeakNavStatus -> VoiceCommandSummary(VoiceCommandCategory.NAVIGATION, "ROUTE ETA & NEXT TURN")
            VoiceAction.OpenMaps -> VoiceCommandSummary(VoiceCommandCategory.NAVIGATION, "OPEN MAPS")
            VoiceAction.StopNavigation -> VoiceCommandSummary(VoiceCommandCategory.NAVIGATION, "STOP NAVIGATION")
            VoiceAction.PlayMusic -> VoiceCommandSummary(VoiceCommandCategory.MEDIA, "PLAY MUSIC")
            is VoiceAction.PlayTrackQuery -> VoiceCommandSummary(VoiceCommandCategory.MEDIA, "PLAY: ${action.query}")
            VoiceAction.PauseMusic -> VoiceCommandSummary(VoiceCommandCategory.MEDIA, "PAUSE MUSIC")
            VoiceAction.NextTrack -> VoiceCommandSummary(VoiceCommandCategory.MEDIA, "NEXT TRACK")
            VoiceAction.PreviousTrack -> VoiceCommandSummary(VoiceCommandCategory.MEDIA, "PREVIOUS TRACK")
            VoiceAction.VolumeUp -> VoiceCommandSummary(VoiceCommandCategory.MEDIA, "VOLUME UP")
            VoiceAction.VolumeDown -> VoiceCommandSummary(VoiceCommandCategory.MEDIA, "VOLUME DOWN")
            VoiceAction.SpeakNowPlaying -> VoiceCommandSummary(VoiceCommandCategory.MEDIA, "NOW PLAYING INFO")
            VoiceAction.OpenMusic -> VoiceCommandSummary(VoiceCommandCategory.MEDIA, "OPEN MUSIC")
            VoiceAction.TriggerSos -> VoiceCommandSummary(VoiceCommandCategory.SAFETY, "TRIGGER SOS ALERT")
            VoiceAction.StartRide -> VoiceCommandSummary(VoiceCommandCategory.SYSTEM, "START RIDE")
            VoiceAction.StopRide -> VoiceCommandSummary(VoiceCommandCategory.SYSTEM, "END RIDE")
            VoiceAction.OpenTrips -> VoiceCommandSummary(VoiceCommandCategory.SYSTEM, "OPEN TRIPS")
            VoiceAction.OpenCalls -> VoiceCommandSummary(VoiceCommandCategory.SYSTEM, "OPEN CALLS")
            VoiceAction.OpenSettings -> VoiceCommandSummary(VoiceCommandCategory.SYSTEM, "OPEN SETUP")
            is VoiceAction.Unrecognized -> VoiceCommandSummary(
                category = VoiceCommandCategory.ERROR,
                label = "COMMAND NOT RECOGNIZED",
                isError = true
            )
        }
    }
}
