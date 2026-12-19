package com.example.music

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AudioTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val folderName: String,
    val uri: Uri
)

data class AudioAlbum(
    val albumId: Long,
    val name: String,
    val artist: String,
    val tracks: List<AudioTrack>
)

data class AudioPlaylist(
    val name: String,
    val tracks: List<AudioTrack>
)

data class MusicLibrary(
    val songs: List<AudioTrack> = emptyList(),
    val albums: List<AudioAlbum> = emptyList(),
    val playlists: List<AudioPlaylist> = emptyList()
)

class LocalMusicRepository(private val context: Context) {

    fun hasMediaPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun loadLibrary(): MusicLibrary = withContext(Dispatchers.IO) {
        if (!hasMediaPermission()) return@withContext MusicLibrary()

        val tracks = mutableListOf<AudioTrack>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.RELATIVE_PATH
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val pathCol = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol) ?: "Unknown Track"
                    val artist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" } ?: "Unknown Artist"
                    val album = cursor.getString(albumCol) ?: "Singles"
                    val albumId = cursor.getLong(albumIdCol)
                    val duration = cursor.getLong(durationCol)
                    val relPath = if (pathCol >= 0) cursor.getString(pathCol) ?: "Music/" else "Music/"
                    val folder = relPath.trimEnd('/').substringAfterLast('/', "Music").ifBlank { "Music" }
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    if (duration >= 5_000L) {
                        tracks.add(
                            AudioTrack(
                                id = id,
                                title = title,
                                artist = artist,
                                album = album,
                                albumId = albumId,
                                durationMs = duration,
                                folderName = folder,
                                uri = contentUri
                            )
                        )
                    }
                }
            }
        }

        val albums = tracks.groupBy { it.albumId }.map { (albumId, albumTracks) ->
            AudioAlbum(
                albumId = albumId,
                name = albumTracks.first().album,
                artist = albumTracks.first().artist,
                tracks = albumTracks
            )
        }.sortedBy { it.name }

        val playlists = buildList {
            if (tracks.isNotEmpty()) {
                add(AudioPlaylist(name = "All Riding Tracks", tracks = tracks))
            }
            tracks.groupBy { it.folderName }.forEach { (folder, folderTracks) ->
                if (folderTracks.isNotEmpty()) {
                    add(AudioPlaylist(name = folder, tracks = folderTracks))
                }
            }
        }

        MusicLibrary(songs = tracks, albums = albums, playlists = playlists)
    }
}
