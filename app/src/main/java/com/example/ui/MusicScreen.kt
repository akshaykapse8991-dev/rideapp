package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.example.music.ActiveMediaSession
import com.example.music.AudioTrack
import com.example.music.ExternalNowPlaying
import com.example.music.KnownMusicApp
import com.example.music.MusicLibrary
import com.example.music.MusicPlaybackState
import com.example.ui.theme.LocalRidePalette
import com.example.voice.VoiceCommandUiState

@Composable
fun MusicScreen(
    playback: MusicPlaybackState,
    library: MusicLibrary,
    voiceState: VoiceCommandUiState,
    hasMediaListenerAccess: Boolean = false,
    externalSessions: List<ActiveMediaSession> = emptyList(),
    selectedMediaPackage: String? = null,
    externalNowPlaying: ExternalNowPlaying? = null,
    knownMusicApps: List<KnownMusicApp> = emptyList(),
    streamVolumePercent: Int = 70,
    onRefreshLibrary: () -> Unit,
    onPlayTracks: (List<AudioTrack>, Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit = {},
    onAdjustVolume: (Int) -> Unit,
    onSelectExternalSession: (String) -> Unit = {},
    onExternalPlayPause: () -> Unit = {},
    onExternalSkipNext: () -> Unit = {},
    onExternalSkipPrevious: () -> Unit = {},
    onExternalSeekTo: (Long) -> Unit = {},
    onAdjustStreamVolume: (Int) -> Unit = {},
    onGrantMediaAccess: () -> Unit = {},
    onOpenMusicApp: (String) -> Unit = {},
    onTriggerVoiceCommand: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalRidePalette.current
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("APPS", "SONGS", "ALBUMS", "PLAYLISTS")
    val useExternalMode = selectedTab == 0

    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) {
        onRefreshLibrary()
    }

    val activeTitle = if (useExternalMode) {
        externalNowPlaying?.title ?: "No Active Music App"
    } else {
        playback.currentTitle
    }
    val activeArtist = if (useExternalMode) {
        externalNowPlaying?.let { "${it.appName} • ${it.artist}" }
            ?: "Open Spotify or YouTube Music below"
    } else {
        playback.currentArtist
    }
    val activePlaying = if (useExternalMode) {
        externalNowPlaying?.isPlaying == true
    } else {
        playback.isPlaying
    }
    val activePosMs = if (useExternalMode) externalNowPlaying?.positionMs ?: 0L else playback.positionMs
    val activeDurMs = if (useExternalMode) externalNowPlaying?.durationMs ?: 0L else playback.durationMs
    val activeVolumeText = if (useExternalMode) "VOL $streamVolumePercent%" else "VOL ${playback.appVolumePercent}%"

    val density = LocalDensity.current
    val windowContainerSize = LocalWindowInfo.current.containerSize
    var containerPxSize by remember { mutableStateOf(IntSize.Zero) }
    val activePxSize = if (containerPxSize.width > 0 && containerPxSize.height > 0) {
        containerPxSize
    } else {
        windowContainerSize
    }
    val maxHeight = if (activePxSize.height > 0) with(density) { activePxSize.height.toDp() } else 360.dp
    val leftScrollState = rememberScrollState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.tarmac)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .onSizeChanged { containerPxSize = it }
    ) {
        val compactHeight = maxHeight < 460.dp
        val outerPad = if (compactHeight) 10.dp else 16.dp
        val innerHeight = (maxHeight - outerPad * 2).coerceAtLeast(0.dp)
        val topBtnHeight = if (compactHeight) 72.dp else 88.dp
        val transportHeight = if (compactHeight) 76.dp else 96.dp
        val volHeight = if (compactHeight) 72.dp else 84.dp
        val cardMinHeight = if (compactHeight) 186.dp else 260.dp
        val minLeftRequired = topBtnHeight + cardMinHeight + volHeight + 16.dp
        val canFitLeftWithoutScroll = innerHeight >= minLeftRequired

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPad),
            horizontalArrangement = Arrangement.spacedBy(if (compactHeight) 12.dp else 16.dp)
        ) {
            // LEFT: Album Art + 28sp+ Title/Artist + Seekbar + 76–96dp Transport + Stream/App Volume
            Column(
                modifier = Modifier
                    .weight(0.50f)
                    .fillMaxHeight()
                    .verticalScroll(leftScrollState, enabled = !canFitLeftWithoutScroll),
                verticalArrangement = Arrangement.spacedBy(if (compactHeight) 8.dp else 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onBack,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.kerb,
                            contentColor = palette.laneWhite
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .height(topBtnHeight)
                            .width(136.dp)
                            .testTag("music_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("BACK", style = MaterialTheme.typography.titleLarge)
                    }

                    Text(
                        text = activeVolumeText,
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.sodium,
                        maxLines = 1
                    )

                    Button(
                        onClick = onTriggerVoiceCommand,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (voiceState.isListening) palette.sodium else palette.kerb,
                            contentColor = if (voiceState.isListening) palette.tarmac else palette.sodium
                        ),
                        border = BorderStroke(2.dp, palette.sodium),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .size(width = 88.dp, height = topBtnHeight)
                            .testTag("music_voice_button")
                    ) {
                        Icon(
                            imageVector = if (voiceState.isListening) Icons.Default.GraphicEq else Icons.Default.Mic,
                            contentDescription = "Voice music command",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                Surface(
                    color = palette.kerb,
                    shape = RoundedCornerShape(20.dp),
                    modifier = if (canFitLeftWithoutScroll) {
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .height(cardMinHeight)
                    }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(if (compactHeight) 12.dp else 18.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val artBitmap = if (useExternalMode) externalNowPlaying?.albumArt else null
                            val artSize = if (compactHeight) 56.dp else 72.dp
                            Surface(
                                color = palette.kerbElevated,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.size(artSize)
                            ) {
                                if (artBitmap != null) {
                                    Image(
                                        bitmap = artBitmap.asImageBitmap(),
                                        contentDescription = "Album art",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                        Icon(
                                            imageVector = Icons.Default.MusicNote,
                                            contentDescription = null,
                                            tint = palette.sodium,
                                            modifier = Modifier.size(32.dp)
                                        )
                                    }
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeTitle,
                                    style = MaterialTheme.typography.headlineLarge.copy(
                                        fontSize = if (compactHeight) 22.sp else 28.sp,
                                        lineHeight = if (compactHeight) 26.sp else 32.sp
                                    ),
                                    color = palette.laneWhite,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("now_playing_title")
                                )
                                Text(
                                    text = activeArtist,
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontSize = if (compactHeight) 18.sp else 24.sp,
                                        lineHeight = if (compactHeight) 22.sp else 28.sp
                                    ),
                                    color = palette.sodium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("now_playing_artist")
                                )
                            }
                        }

                        val progress = if (activeDurMs > 0L) {
                            (activePosMs.toFloat() / activeDurMs.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        Slider(
                            value = progress,
                            onValueChange = { frac ->
                                if (activeDurMs > 0L) {
                                    val targetMs = (frac * activeDurMs).toLong()
                                    if (useExternalMode) {
                                        onExternalSeekTo(targetMs)
                                    } else {
                                        onSeekTo(targetMs)
                                    }
                                }
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = palette.sodium,
                                activeTrackColor = palette.sodium,
                                inactiveTrackColor = palette.kerbElevated
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { if (useExternalMode) onExternalSkipPrevious() else onSkipPrevious() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.kerbElevated,
                                    contentColor = palette.laneWhite
                                ),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(transportHeight)
                                    .testTag("music_prev_button")
                            ) {
                                Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(38.dp))
                            }
                            Button(
                                onClick = { if (useExternalMode) onExternalPlayPause() else onTogglePlayPause() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.reflector,
                                    contentColor = palette.tarmac
                                ),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(transportHeight)
                                    .testTag("music_play_pause_button")
                            ) {
                                Icon(
                                    imageVector = if (activePlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (activePlaying) "Pause" else "Play",
                                    modifier = Modifier.size(44.dp)
                                )
                            }
                            Button(
                                onClick = { if (useExternalMode) onExternalSkipNext() else onSkipNext() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.kerbElevated,
                                    contentColor = palette.laneWhite
                                ),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(transportHeight)
                                    .testTag("music_next_button")
                            ) {
                                Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(38.dp))
                            }
                        }
                    }
                }

                // Volume Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { if (useExternalMode) onAdjustStreamVolume(-1) else onAdjustVolume(-10) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.kerb,
                            contentColor = palette.laneWhite
                        ),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(volHeight)
                            .testTag("music_vol_down")
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Volume down", modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("VOL -", style = MaterialTheme.typography.titleLarge)
                    }
                    Button(
                        onClick = { if (useExternalMode) onAdjustStreamVolume(+1) else onAdjustVolume(+10) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.kerb,
                            contentColor = palette.laneWhite
                        ),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(volHeight)
                            .testTag("music_vol_up")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Volume up", modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("VOL +", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }

            // RIGHT: Apps / Local Audio Tabs
            Column(
                modifier = Modifier
                    .weight(0.50f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tabs.forEachIndexed { idx, label ->
                        val active = selectedTab == idx
                        Button(
                            onClick = { selectedTab = idx },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (active) palette.sodium else palette.kerb,
                                contentColor = if (active) palette.tarmac else palette.laneWhite
                            ),
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(72.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (selectedTab == 0) {
                    ExternalMusicAppsPane(
                        hasAccess = hasMediaListenerAccess,
                        sessions = externalSessions,
                        selectedPackage = selectedMediaPackage,
                        knownApps = knownMusicApps,
                        onGrantAccess = onGrantMediaAccess,
                        onSelectSession = onSelectExternalSession,
                        onOpenApp = onOpenMusicApp
                    )
                } else if (library.songs.isEmpty()) {
                    Surface(
                        color = palette.kerb,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("No Local Audio Found", style = MaterialTheme.typography.headlineMedium, color = palette.laneWhite)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Use the APPS tab to control Spotify/YouTube Music, or add MP3/AAC files to your device Music folder.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.dust
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when (selectedTab) {
                            1 -> itemsIndexed(library.songs, key = { _, t -> t.id }) { idx, track ->
                                LibraryItemRow(
                                    title = track.title,
                                    subtitle = track.artist,
                                    onClick = { onPlayTracks(library.songs, idx) }
                                )
                            }
                            2 -> items(library.albums, key = { it.albumId }) { album ->
                                LibraryItemRow(
                                    title = album.name,
                                    subtitle = "${album.artist} • ${album.tracks.size} tracks",
                                    onClick = { onPlayTracks(album.tracks, 0) }
                                )
                            }
                            else -> items(library.playlists, key = { it.name }) { playlist ->
                                LibraryItemRow(
                                    title = playlist.name,
                                    subtitle = "${playlist.tracks.size} tracks",
                                    onClick = { onPlayTracks(playlist.tracks, 0) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalMusicAppsPane(
    hasAccess: Boolean,
    sessions: List<ActiveMediaSession>,
    selectedPackage: String?,
    knownApps: List<KnownMusicApp>,
    onGrantAccess: () -> Unit,
    onSelectSession: (String) -> Unit,
    onOpenApp: (String) -> Unit
) {
    val palette = LocalRidePalette.current
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!hasAccess) {
            Surface(
                color = palette.kerbElevated,
                border = BorderStroke(1.dp, palette.sodium),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = palette.sodium, modifier = Modifier.size(30.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("CONTROL MUSIC APPS", style = MaterialTheme.typography.titleMedium, color = palette.laneWhite)
                        Text("Allow RideMode media session access for Spotify & YTM.", style = MaterialTheme.typography.labelMedium, color = palette.dust)
                    }
                    Button(
                        onClick = onGrantAccess,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.sodium,
                            contentColor = palette.tarmac
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(72.dp)
                            .testTag("music_give_access_button")
                    ) {
                        Text("GIVE ACCESS", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }

        if (sessions.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sessions, key = { it.packageName }) { session ->
                    val isSelected = session.packageName == selectedPackage
                    Button(
                        onClick = { onSelectSession(session.packageName) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isSelected) palette.reflector else palette.kerb,
                            contentColor = if (isSelected) palette.tarmac else palette.laneWhite
                        ),
                        border = BorderStroke(1.dp, if (isSelected) palette.reflector else palette.hairline),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(64.dp)
                    ) {
                        Text(session.appName, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(knownApps, key = { it.packageName }) { appItem ->
                Surface(
                    onClick = { onOpenApp(appItem.packageName) },
                    color = palette.kerb,
                    border = BorderStroke(1.dp, palette.hairline),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(76.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            appItem.icon?.let { d ->
                                val bmp = remember(appItem.packageName) { d.toBitmap(64, 64).asImageBitmap() }
                                Image(
                                    bitmap = bmp,
                                    contentDescription = appItem.label,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                            } ?: Icon(
                                Icons.Default.MusicNote,
                                contentDescription = appItem.label,
                                tint = palette.sodium,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = appItem.label,
                                style = MaterialTheme.typography.titleLarge,
                                color = palette.laneWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (appItem.isInstalled) "OPEN" else "INSTALL",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (appItem.isInstalled) palette.reflector else palette.dust
                            )
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                tint = if (appItem.isInstalled) palette.reflector else palette.dust
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryItemRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val palette = LocalRidePalette.current
    Surface(
        onClick = onClick,
        color = palette.kerb,
        border = BorderStroke(1.dp, palette.hairline),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(84.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = palette.laneWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = palette.dust,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
