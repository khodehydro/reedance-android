package com.hydro.reedance.data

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

/**
 * One track of the Player tab (MusicPlayer.kt): a downloaded Reedance song ([songId] set, played from its installed
 * package) or a song on the phone (MediaStore, [id] = `local:<MediaStore id>`). [id] is the Media3 media id: a Reedance
 * song keeps its song id, so the Premium lock, the saved position and the floating lyrics work for it as on its page.
 */
data class MusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val uri: String,
    val durationMs: Long = 0,
    val songId: String? = null,
    val coverPath: String? = null,
    val coverUrl: String = "",
    /** A phone song's album art (content://…/albumart/<album>), also given to the notification. */
    val artworkUri: String? = null,
    /** A Premium song without a subscription: listed with a lock, never queued (it opens the Premium sheet). */
    val locked: Boolean = false,
)

internal const val LocalTrackPrefix = "local:"
internal fun isLocalTrackId(id: String): Boolean = id.startsWith(LocalTrackPrefix)

/** The permission that lets the app read the phone's songs (READ_MEDIA_AUDIO from Android 13, storage before). */
internal fun audioReadPermission(): String =
    if(Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

internal fun canReadPhoneMusic(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, audioReadPermission()) == PackageManager.PERMISSION_GRANTED

// Lazy: a top-level Uri.parse would run when any function of this file is first used (e.g. isLocalTrackId in a JVM test).
private val AlbumArtRoot: Uri by lazy { Uri.parse("content://media/external/audio/albumart") }

/**
 * The phone's music (MediaStore, music only: no ringtones, notifications or voice notes; at least 20 seconds), newest
 * first (the last added to the phone at the top, then by title). Empty without the permission.
 */
internal suspend fun phoneTracks(context: Context): List<MusicTrack> = withContext(Dispatchers.IO) {
    if(!canReadPhoneMusic(context)) return@withContext emptyList()
    val collection = if(Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION)
    val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 20000"
    val tracks = ArrayList<MusicTrack>()
    try {
        context.contentResolver.query(collection, projection, selection, null, "${MediaStore.Audio.Media.DATE_ADDED} DESC, ${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while(cursor.moveToNext() && tracks.size < 5_000) {
                val id = cursor.getLong(idColumn)
                val artist = cursor.getString(artistColumn).orEmpty().takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty()
                tracks += MusicTrack(
                    id = LocalTrackPrefix + id,
                    title = cursor.getString(titleColumn).orEmpty().ifBlank { "—" },
                    artist = artist,
                    uri = ContentUris.withAppendedId(collection, id).toString(),
                    durationMs = cursor.getLong(durationColumn),
                    artworkUri = ContentUris.withAppendedId(AlbumArtRoot, cursor.getLong(albumColumn)).toString(),
                )
            }
        }
    } catch(_: SecurityException) { return@withContext emptyList() }
    tracks
}
