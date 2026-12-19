package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.example.music.ExternalNowPlaying
import com.example.music.HelmetMediaEvent
import com.example.music.MusicPlaybackState
import com.example.ui.theme.LocalRidePalette
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Snapshot resolved from a connected Media3 [Player] (local ExoPlayer/MediaSession),
 * or seamlessly bridged from an external active MediaSession (Spotify, YouTube Music).
 */
private data class ResolvedCockpitMedia(
    val sourceLabel: String,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val hasMediaLoaded: Boolean,
    val controlsDirectMedia3: Boolean
)

/**
 * High-contrast, motorcycle-glove-friendly (>= 72dp targets) Media3 playback control overlay.
 *
 * Binds directly to a Media3 [Player] (e.g., [androidx.media3.session.MediaController]) via
 * [Player.Listener] when available, dispatching native Media3 transport commands (`play`, `pause`,
 * `seekToNext`, `seekToPrevious`) while preserving seamless fallback to [MusicPlaybackState] and
 * external media apps.
 */
@Composable
fun MediaPlaybackCockpitOverlay(
    player: Player?,
    playback: MusicPlaybackState = MusicPlaybackState(),
    externalNowPlaying: ExternalNowPlaying? = null,
    helmetEvent: HelmetMediaEvent? = null,
    expanded: Boolean = true,
    onToggleExpanded: () -> Unit = {},
    onHideOverlay: (() -> Unit)? = null,
    onOpenMusicLibrary: () -> Unit = {},
    onPlayPauseFallback: () -> Unit = {},
    onSkipNextFallback: () -> Unit = {},
    onSkipPreviousFallback: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current

    // Tick version whenever Media3 Player fires events so Compose recomposes immediately
    var playerRevision by remember(player) { mutableIntStateOf(0) }
    var livePositionMs by remember(player) { mutableLongStateOf(player?.currentPosition?.coerceAtLeast(0L) ?: 0L) }

    DisposableEffect(player) {
        if (player == null) {
            onDispose { }
        } else {
            val listener = object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    livePositionMs = player.currentPosition.coerceAtLeast(0L)
                    playerRevision++
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    livePositionMs = player.currentPosition.coerceAtLeast(0L)
                    playerRevision++
                }

                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    playerRevision++
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    livePositionMs = player.currentPosition.coerceAtLeast(0L)
                    playerRevision++
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    livePositionMs = player.currentPosition.coerceAtLeast(0L)
                    playerRevision++
                }
            }
            player.addListener(listener)
            livePositionMs = player.currentPosition.coerceAtLeast(0L)
            onDispose {
                player.removeListener(listener)
            }
        }
    }

    val playerHasItems = remember(player, playerRevision) {
        player != null && (player.mediaItemCount > 0 || player.isPlaying || player.mediaMetadata.title != null)
    }
    val playerIsPlaying = remember(player, playerRevision) {
        player?.isPlaying == true
    }

    LaunchedEffect(player, playerIsPlaying) {
        if (player != null && playerIsPlaying) {
            while (isActive) {
                livePositionMs = player.currentPosition.coerceAtLeast(0L)
                delay(500L)
            }
        }
    }

    val resolved = remember(player, playerRevision, playerHasItems, livePositionMs, playback, externalNowPlaying) {
        val useDirectPlayer = player != null && playerHasItems && (player.isPlaying || externalNowPlaying == null || playback.queueCount > 0)
        when {
            useDirectPlayer && player != null -> {
                val metaTitle = player.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() }
                    ?: player.currentMediaItem?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
                    ?: playback.currentTitle
                val metaArtist = player.mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() }
                    ?: player.currentMediaItem?.mediaMetadata?.artist?.toString()?.takeIf { it.isNotBlank() }
                    ?: playback.currentArtist
                ResolvedCockpitMedia(
                    sourceLabel = "MEDIA3",
                    title = metaTitle,
                    artist = metaArtist,
                    isPlaying = player.isPlaying,
                    positionMs = livePositionMs,
                    durationMs = player.duration.coerceAtLeast(0L),
                    hasMediaLoaded = true,
                    controlsDirectMedia3 = true
                )
            }
            playback.isPlaying || (externalNowPlaying == null && playback.queueCount > 0) -> {
                ResolvedCockpitMedia(
                    sourceLabel = "MEDIA3",
                    title = playback.currentTitle,
                    artist = playback.currentArtist,
                    isPlaying = playback.isPlaying,
                    positionMs = playback.positionMs,
                    durationMs = playback.durationMs,
                    hasMediaLoaded = playback.queueCount > 0,
                    controlsDirectMedia3 = false
                )
            }
            externalNowPlaying != null -> {
                ResolvedCockpitMedia(
                    sourceLabel = externalNowPlaying.appName.uppercase(Locale.US),
                    title = externalNowPlaying.title,
                    artist = externalNowPlaying.artist,
                    isPlaying = externalNowPlaying.isPlaying,
                    positionMs = externalNowPlaying.positionMs,
                    durationMs = externalNowPlaying.durationMs,
                    hasMediaLoaded = true,
                    controlsDirectMedia3 = false
                )
            }
            else -> {
                ResolvedCockpitMedia(
                    sourceLabel = "MEDIA3",
                    title = "Ride Audio Ready",
                    artist = "Tap Play or open Music library",
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    hasMediaLoaded = false,
                    controlsDirectMedia3 = false
                )
            }
        }
    }

    val handlePlayPause = {
        val p = player
        if (resolved.controlsDirectMedia3 && p != null && p.isCommandAvailable(Player.COMMAND_PLAY_PAUSE)) {
            if (p.isPlaying) p.pause() else p.play()
        } else {
            onPlayPauseFallback()
        }
    }

    val handleSkipNext = {
        val p = player
        if (resolved.controlsDirectMedia3 && p != null &&
            (p.hasNextMediaItem() || p.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        ) {
            if (p.hasNextMediaItem()) p.seekToNextMediaItem() else p.seekToNext()
        } else {
            onSkipNextFallback()
        }
    }

    val handleSkipPrevious = {
        val p = player
        if (resolved.controlsDirectMedia3 && p != null &&
            (p.currentPosition > 3_000L || p.hasPreviousMediaItem() || p.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
        ) {
            when {
                p.currentPosition > 3_000L -> p.seekTo(0L)
                p.hasPreviousMediaItem() -> p.seekToPreviousMediaItem()
                else -> p.seekToPrevious()
            }
        } else {
            onSkipPreviousFallback()
        }
    }

    val eqPulseTransition = rememberInfiniteTransition(label = "media_eq_pulse")
    val eqPulseAlpha by eqPulseTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600),
            repeatMode = RepeatMode.Reverse
        ),
        label = "media_eq_alpha"
    )

    val borderColor by animateColorAsState(
        targetValue = if (resolved.isPlaying) palette.reflector else palette.sodium.copy(alpha = 0.78f),
        label = "media_overlay_border"
    )

    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            palette.kerbElevated.copy(alpha = 0.96f),
            palette.tarmac.copy(alpha = 0.98f)
        )
    )

    val progress = if (resolved.durationMs > 0L) {
        (resolved.positionMs.toFloat() / resolved.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        color = Color.Transparent,
        border = BorderStroke(2.dp, borderColor),
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(bgBrush)
            .testTag("media_playback_overlay")
    ) {
        AnimatedContent(
            targetState = expanded,
            label = "media_cockpit_mode"
        ) { isExpanded ->
            if (isExpanded) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 316.dp, max = 388.dp)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Top metadata + source badge + collapse/library tap row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = if (resolved.isPlaying) palette.reflector.copy(alpha = 0.18f) else palette.kerb,
                            border = BorderStroke(
                                1.dp,
                                if (resolved.isPlaying) palette.reflector else palette.hairline
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (resolved.isPlaying) Icons.Default.GraphicEq else Icons.Default.MusicNote,
                                    contentDescription = resolved.sourceLabel,
                                    tint = (if (resolved.isPlaying) palette.reflector else palette.sodium)
                                        .copy(alpha = if (resolved.isPlaying) eqPulseAlpha else 1f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = resolved.sourceLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (resolved.isPlaying) palette.reflector else palette.sodium,
                                    maxLines = 1
                                )
                            }
                        }

                        val recentHelmetEvent = helmetEvent?.takeIf {
                            System.currentTimeMillis() - it.timestampMs <= 4_000L
                        }
                        Text(
                            text = when {
                                recentHelmetEvent != null -> recentHelmetEvent.actionLabel
                                resolved.durationMs > 0L -> "${formatMediaTime(resolved.positionMs)} / ${formatMediaTime(resolved.durationMs)}"
                                resolved.isPlaying -> "PLAYING"
                                else -> "STANDBY"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = MonoFontFamily,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (recentHelmetEvent != null) palette.sodium else palette.dust,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        Button(
                            onClick = onOpenMusicLibrary,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.kerb,
                                contentColor = palette.sodium
                            ),
                            contentPadding = PaddingValues(0.dp),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .size(width = 56.dp, height = 48.dp)
                                .testTag("media_overlay_library")
                        ) {
                            Icon(
                                imageVector = Icons.Default.LibraryMusic,
                                contentDescription = "Open Music Library",
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Button(
                            onClick = onToggleExpanded,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.kerb,
                                contentColor = palette.laneWhite
                            ),
                            contentPadding = PaddingValues(0.dp),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .size(width = 56.dp, height = 48.dp)
                                .testTag("media_overlay_collapse")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ExpandMore,
                                contentDescription = "Collapse media controls",
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }

                    // High-contrast Title & Artist
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = resolved.title,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = 20.sp,
                                lineHeight = 24.sp
                            ),
                            color = palette.laneWhite,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("media_overlay_title")
                        )
                        Text(
                            text = resolved.artist,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 14.sp,
                                lineHeight = 18.sp
                            ),
                            color = palette.sodium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("media_overlay_artist")
                        )
                    }

                    // Progress indicator bar
                    MediaProgressBar(
                        progress = progress,
                        fillColor = if (resolved.isPlaying) palette.reflector else palette.sodium,
                        trackColor = palette.hairline.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                    )

                    // Oversized Glove-First Transport Row (>= 72dp height & width per control)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = handleSkipPrevious,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.kerb,
                                contentColor = palette.laneWhite
                            ),
                            border = BorderStroke(1.5.dp, palette.hairline),
                            contentPadding = PaddingValues(0.dp),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(76.dp)
                                .testTag("media_overlay_prev")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = "Previous track",
                                modifier = Modifier.size(38.dp)
                            )
                        }

                        Button(
                            onClick = handlePlayPause,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (resolved.isPlaying) palette.reflector else palette.sodium,
                                contentColor = palette.tarmac
                            ),
                            contentPadding = PaddingValues(0.dp),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .weight(1.4f)
                                .height(76.dp)
                                .testTag("media_overlay_play_pause")
                        ) {
                            Icon(
                                imageVector = if (resolved.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (resolved.isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(44.dp)
                            )
                        }

                        Button(
                            onClick = handleSkipNext,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.kerb,
                                contentColor = palette.laneWhite
                            ),
                            border = BorderStroke(1.5.dp, palette.hairline),
                            contentPadding = PaddingValues(0.dp),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(76.dp)
                                .testTag("media_overlay_next")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = "Next track",
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }

                    if (onHideOverlay != null) {
                        Surface(
                            onClick = onHideOverlay,
                            color = palette.kerb.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("media_overlay_hide_button")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DragIndicator,
                                    contentDescription = "Minimize to tab",
                                    tint = palette.dust,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "MINIMIZE MEDIA BAR",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.dust
                                )
                            }
                        }
                    }
                }
            } else {
                // Compact Glove-Friendly Cockpit Pill (76dp tall with 72dp Play/Pause & Skip Next targets)
                Row(
                    modifier = Modifier
                        .widthIn(min = 276.dp, max = 356.dp)
                        .height(80.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = onToggleExpanded,
                        color = Color.Transparent,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("media_overlay_expand_area")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (resolved.isPlaying) Icons.Default.GraphicEq else Icons.Default.MusicNote,
                                contentDescription = "Expand media controls",
                                tint = (if (resolved.isPlaying) palette.reflector else palette.sodium)
                                    .copy(alpha = if (resolved.isPlaying) eqPulseAlpha else 1f),
                                modifier = Modifier.size(26.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = resolved.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.laneWhite,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("media_overlay_title")
                                )
                                Text(
                                    text = resolved.artist,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.sodium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("media_overlay_artist")
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.ExpandLess,
                                contentDescription = "Expand",
                                tint = palette.dust,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Button(
                        onClick = handlePlayPause,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (resolved.isPlaying) palette.reflector else palette.sodium,
                            contentColor = palette.tarmac
                        ),
                        contentPadding = PaddingValues(0.dp),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .size(72.dp)
                            .testTag("media_overlay_play_pause")
                    ) {
                        Icon(
                            imageVector = if (resolved.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (resolved.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(38.dp)
                        )
                    }

                    Button(
                        onClick = handleSkipNext,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.kerb,
                            contentColor = palette.laneWhite
                        ),
                        border = BorderStroke(1.5.dp, palette.hairline),
                        contentPadding = PaddingValues(0.dp),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .size(72.dp)
                            .testTag("media_overlay_next")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next track",
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Draggable, collapsible floating Media3 cockpit playback overlay that positions cleanly around
 * existing speedometer and navigation HUDs without blocking map visibility.
 */
@Composable
fun FloatingMediaPlaybackOverlay(
    player: Player?,
    playback: MusicPlaybackState = MusicPlaybackState(),
    externalNowPlaying: ExternalNowPlaying? = null,
    helmetEvent: HelmetMediaEvent? = null,
    dockAtTopEnd: Boolean = false,
    topClearanceDp: Dp = 0.dp,
    initialExpanded: Boolean = false,
    onOpenMusicLibrary: () -> Unit = {},
    onPlayPauseFallback: () -> Unit = {},
    onSkipNextFallback: () -> Unit = {},
    onSkipPreviousFallback: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current
    var expanded by remember { mutableStateOf(initialExpanded) }
    var minimized by remember { mutableStateOf(false) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val baseAlignment = if (dockAtTopEnd) Alignment.TopEnd else Alignment.BottomEnd

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val reserveW = with(density) { 180.dp.toPx() }
    val reserveH = with(density) { 120.dp.toPx() }
    val maxWidthPx = (containerSize.width.toFloat() - reserveW).coerceAtLeast(0f)
    val maxHeightPx = (containerSize.height.toFloat() - reserveH).coerceAtLeast(0f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(
                start = 14.dp,
                end = 14.dp,
                top = if (dockAtTopEnd) topClearanceDp else 14.dp,
                bottom = 12.dp
            )
            .onSizeChanged { containerSize = it }
    ) {
        Box(
            modifier = Modifier
                .align(baseAlignment)
                .offset {
                    val yClamped = if (dockAtTopEnd) {
                        offsetY.coerceIn(0f, maxHeightPx)
                    } else {
                        offsetY.coerceIn(-maxHeightPx, 0f)
                    }
                    IntOffset(
                        x = offsetX.coerceIn(-maxWidthPx, 0f).roundToInt(),
                        y = yClamped.roundToInt()
                    )
                }
                .pointerInput(dockAtTopEnd, maxWidthPx, maxHeightPx) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        offsetX = (offsetX + dragAmount.x).coerceIn(-maxWidthPx, 0f)
                        offsetY = if (dockAtTopEnd) {
                            (offsetY + dragAmount.y).coerceIn(0f, maxHeightPx)
                        } else {
                            (offsetY + dragAmount.y).coerceIn(-maxHeightPx, 0f)
                        }
                    }
                }
        ) {
            if (minimized) {
                val isPlaying = player?.isPlaying == true ||
                    playback.isPlaying ||
                    externalNowPlaying?.isPlaying == true
                Surface(
                    onClick = { minimized = false },
                    color = palette.tarmac.copy(alpha = 0.94f),
                    border = BorderStroke(2.dp, if (isPlaying) palette.reflector else palette.sodium),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .height(72.dp)
                        .testTag("media_overlay_restore_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.GraphicEq else Icons.Default.MusicNote,
                            contentDescription = "Show Media Controls",
                            tint = if (isPlaying) palette.reflector else palette.sodium,
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = if (isPlaying) "MEDIA PLAYING" else "MEDIA",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.laneWhite
                        )
                    }
                }
            } else {
                MediaPlaybackCockpitOverlay(
                    player = player,
                    playback = playback,
                    externalNowPlaying = externalNowPlaying,
                    helmetEvent = helmetEvent,
                    expanded = expanded,
                    onToggleExpanded = { expanded = !expanded },
                    onHideOverlay = {
                        expanded = false
                        minimized = true
                    },
                    onOpenMusicLibrary = onOpenMusicLibrary,
                    onPlayPauseFallback = onPlayPauseFallback,
                    onSkipNextFallback = onSkipNextFallback,
                    onSkipPreviousFallback = onSkipPreviousFallback
                )
            }
        }
    }
}

@Composable
private fun MediaProgressBar(
    progress: Float,
    fillColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = radius
        )
        if (progress > 0.01f) {
            drawRoundRect(
                color = fillColor,
                topLeft = Offset.Zero,
                size = Size(width = size.width * progress, height = size.height),
                cornerRadius = radius
            )
        }
    }
}

private fun formatMediaTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
