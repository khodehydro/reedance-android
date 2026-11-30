package com.hydro.reedance.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val iconSize = 192

/** Use installed art offline; fall back to bundled art or the shared remote artwork cache. */
internal suspend fun songShortcutArtwork(context: Context, songId: String, path: String?, url: String): Bitmap? =
    withContext(Dispatchers.IO) {
        val local = path?.let {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(it, bounds)
            if(bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
                val sample = artworkSampleSize(bounds.outWidth, bounds.outHeight, iconSize, iconSize)
                BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }
        val artwork = local ?: cover(songId)?.let {
            BitmapFactory.decodeResource(context.resources, it, BitmapFactory.Options().apply { inScaled = false; inSampleSize = 2 })
        } ?: remoteCover(context, url) ?: return@withContext null
        val side = minOf(artwork.width, artwork.height)
        val left = (artwork.width - side) / 2
        val top = (artwork.height - side) / 2
        Bitmap.createBitmap(iconSize, iconSize, Bitmap.Config.ARGB_8888).also { icon ->
            Canvas(icon).drawBitmap(artwork, Rect(left, top, left + side, top + side),
                Rect(0, 0, iconSize, iconSize), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }
