package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.OfflineRegion
import com.example.data.OfflineRegionCatalogPreset
import com.example.data.OfflineTileDownloadProgress
import com.example.data.SlippyTileMath
import com.example.ui.theme.LocalRidePalette
import java.util.Locale

@Composable
fun OfflineRegionsDialog(
    targetLat: Double,
    targetLng: Double,
    offlineRegions: List<OfflineRegion>,
    offlinePresets: List<OfflineRegionCatalogPreset>,
    downloadingRegion: String?,
    downloadProgress: OfflineTileDownloadProgress?,
    downloadError: String?,
    offlineTotalTiles: Int,
    offlineCacheSizeKb: Int,
    isOfflineLayerActive: Boolean,
    isDeviceOffline: Boolean,
    onToggleOfflineLayer: () -> Unit,
    onDownloadArea: (lat: Double, lng: Double, radiusKm: Int, customName: String?) -> Unit,
    onDownloadPreset: (OfflineRegionCatalogPreset) -> Unit,
    onCancelDownload: () -> Unit,
    onClearError: () -> Unit,
    onFocusRegion: (OfflineRegion) -> Unit,
    onDeleteRegion: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalRidePalette.current
    var selectedRadiusKm by remember { mutableIntStateOf(25) }
    var customRegionName by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()

    val estimatedTileCount = remember(targetLat, targetLng, selectedRadiusKm) {
        val bounds = SlippyTileMath.boundsForCenterRadius(targetLat, targetLng, selectedRadiusKm)
        SlippyTileMath.buildTilePlan(bounds, selectedRadiusKm).second.size
    }

    BackHandler(onBack = onDismiss)

    Box(
        modifier = Modifier
            .fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.tarmac.copy(alpha = 0.82f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
        )
        Surface(
            color = palette.tarmac,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.5.dp, palette.hairline),
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(12.dp)
                .fillMaxWidth()
                .widthIn(max = 680.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Offline Map Tiles", style = MaterialTheme.typography.titleLarge, color = palette.laneWhite)
                    Text(
                        text = "${offlineRegions.size} reg • $offlineTotalTiles tiles • ${formatCacheSizeKb(offlineCacheSizeKb)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.reflector
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(scrollState)
                        .testTag("offline_regions_list"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (downloadProgress != null || downloadingRegion != null) {
                        val p = downloadProgress ?: OfflineTileDownloadProgress(
                            regionName = downloadingRegion.orEmpty(),
                            downloadedTiles = 0,
                            totalTiles = 1
                        )
                        Surface(
                            color = palette.kerbElevated,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.5.dp, palette.sodium),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("offline_download_progress_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${p.phaseLabel}: ${p.regionName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.sodium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                LinearProgressIndicator(
                                    progress = { p.progressFraction },
                                    color = palette.reflector,
                                    trackColor = palette.tarmac,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${p.downloadedTiles}/${p.totalTiles} tiles • ${formatBytes(p.bytesDownloaded)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.laneWhite
                                    )
                                    Button(
                                        onClick = onCancelDownload,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.brake,
                                            contentColor = palette.laneWhite
                                        ),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("cancel_offline_download_button")
                                    ) {
                                        Text("CANCEL")
                                    }
                                }
                            }
                        }
                    }

                    if (offlineTotalTiles > 0) {
                        Surface(
                            color = palette.kerb,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.5.dp,
                                if (isOfflineLayerActive || isDeviceOffline) palette.reflector else palette.hairline
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isDeviceOffline) "CELLULAR OFFLINE • TILES ACTIVE"
                                        else if (isOfflineLayerActive) "PREVIEWING OFFLINE MAP TILES"
                                        else "LIVE GOOGLE BASE MAP",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isOfflineLayerActive || isDeviceOffline) palette.reflector else palette.laneWhite
                                    )
                                    Text(
                                        text = "Google Maps TileOverlay cache",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.dust
                                    )
                                }
                                if (!isDeviceOffline) {
                                    Spacer(Modifier.width(8.dp))
                                    Button(
                                        onClick = onToggleOfflineLayer,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isOfflineLayerActive) palette.reflector else palette.kerbElevated,
                                            contentColor = if (isOfflineLayerActive) palette.tarmac else palette.laneWhite
                                        ),
                                        contentPadding = PaddingValues(horizontal = 12.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("toggle_offline_tile_layer")
                                    ) {
                                        Icon(Icons.Default.Layers, contentDescription = "Toggle offline tile layer", modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            if (isOfflineLayerActive) "ON" else "OFF",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    downloadError?.let { err ->
                        Surface(
                            color = palette.brake.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, palette.brake),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = palette.brake)
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.laneWhite,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onClearError) {
                                    Text("DISMISS", color = palette.sodium)
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = String.format(Locale.US, "MAP CENTER (%.3f, %.3f)", targetLat, targetLng),
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.dust
                        )
                        OutlinedTextField(
                            value = customRegionName,
                            onValueChange = { customRegionName = it },
                            placeholder = { Text("Custom region name (optional)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = palette.laneWhite,
                                unfocusedTextColor = palette.laneWhite,
                                focusedBorderColor = palette.sodium,
                                unfocusedBorderColor = palette.hairline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("offline_region_name_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(10, 25, 40).forEach { km ->
                                val selected = selectedRadiusKm == km
                                Button(
                                    onClick = { selectedRadiusKm = km },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (selected) palette.sodium else palette.kerbElevated,
                                        contentColor = if (selected) palette.tarmac else palette.laneWhite
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                        .testTag("offline_radius_$km")
                                ) {
                                    Text("$km KM", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        Button(
                            onClick = {
                                val resolvedName = customRegionName.trim().ifEmpty { null }
                                onDownloadArea(targetLat, targetLng, selectedRadiusKm, resolvedName)
                                customRegionName = ""
                            },
                            enabled = downloadingRegion == null,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.reflector,
                                contentColor = palette.tarmac
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(72.dp)
                                .testTag("download_current_area_offline")
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "DOWNLOAD $selectedRadiusKm KM (~$estimatedTileCount TILES)",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (offlinePresets.isNotEmpty()) {
                        Text(
                            text = "CORRIDOR PRESETS",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.dust
                        )
                        offlinePresets.forEach { preset ->
                            OutlinedButton(
                                onClick = { onDownloadPreset(preset) },
                                enabled = downloadingRegion == null,
                                border = BorderStroke(1.dp, palette.hairline),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(64.dp)
                                    .testTag("offline_preset_${preset.id}")
                            ) {
                                Text(
                                    text = "Save ${preset.name} (${preset.radiusKm} km)",
                                    color = palette.laneWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (offlineRegions.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SAVED OFFLINE REGIONS",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.sodium
                            )
                            if (offlineRegions.size > 1) {
                                TextButton(onClick = onClearAll) {
                                    Text("CLEAR ALL", color = palette.brake)
                                }
                            }
                        }
                        offlineRegions.forEach { region ->
                            Surface(
                                color = palette.kerb,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, palette.hairline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("saved_offline_region_${region.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = region.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = palette.laneWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${region.tileCount} tiles • ${region.waypointCount} places • ${formatCacheSizeKb(region.sizeKb)} • z${region.minZoom}-${region.maxZoom}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = palette.dust,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Button(
                                        onClick = { onFocusRegion(region) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.kerbElevated,
                                            contentColor = palette.sodium
                                        ),
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .height(64.dp)
                                            .testTag("view_offline_region_${region.id}")
                                    ) {
                                        Icon(Icons.Default.Map, contentDescription = "View region on map", modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("VIEW")
                                    }
                                    Button(
                                        onClick = { onDeleteRegion(region.id) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.brake,
                                            contentColor = palette.laneWhite
                                        ),
                                        contentPadding = PaddingValues(0.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .size(64.dp)
                                            .testTag("delete_offline_region_${region.id}")
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete region")
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("offline_dialog_done")
                    ) {
                        Text("DONE", style = MaterialTheme.typography.titleLarge, color = palette.sodium)
                    }
                }
            }
        }
    }
}

private fun formatCacheSizeKb(kb: Int): String {
    return if (kb >= 1024) {
        String.format(Locale.US, "%.1f MB", kb / 1024.0)
    } else {
        "$kb KB"
    }
}

private fun formatBytes(bytes: Long): String {
    val kb = (bytes / 1024.0)
    return if (kb >= 1024.0) {
        String.format(Locale.US, "%.1f MB", kb / 1024.0)
    } else {
        String.format(Locale.US, "%.0f KB", kb)
    }
}
