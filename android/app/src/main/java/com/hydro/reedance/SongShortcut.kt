package com.hydro.reedance

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

internal object SongShortcut {
    private const val action = "com.hydro.reedance.action.OPEN_PINNED_SONG"
    private const val scheme = "reedance"
    private const val host = "song"
    private val validId = Regex("[a-z0-9][a-z0-9-]{0,95}")

    fun songId(intent: Intent?): String? {
        if(intent?.action != action) return null
        val uri = intent.data ?: return null
        if(!uri.isHierarchical || uri.scheme != scheme || uri.encodedAuthority != host || uri.query != null || uri.fragment != null) return null
        val id = uri.pathSegments.singleOrNull()?.takeIf(validId::matches) ?: return null
        return id.takeIf { uri.encodedPath == "/$id" }
    }

    fun supported(context: Context): Boolean = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    fun launchIntent(context: Context, id: String): Intent =
        Intent(context, MainActivity::class.java).setAction(action)
            .setData(Uri.Builder().scheme(scheme).authority(host).appendPath(id).build())
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun request(context: Context, id: String, title: String, artwork: Bitmap?): Boolean {
        if(!validId.matches(id) || title.isBlank()) return false
        val shortcut = ShortcutInfoCompat.Builder(context, "song:$id")
            .setShortLabel(title.take(40))
            .setLongLabel(title)
            .setIcon(artwork?.let { IconCompat.createWithBitmap(it) }
                ?: IconCompat.createWithResource(context, R.drawable.reedance_logo))
            .setIntent(launchIntent(context, id))
            .build()
        return try {
            val pinned = ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED)
            if(pinned.any { it.id == shortcut.id }) ShortcutManagerCompat.updateShortcuts(context, listOf(shortcut))
            else ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
        } catch(_: IllegalStateException) { false }
        catch(_: IllegalArgumentException) { false }
        catch(_: SecurityException) { false }
    }
}
