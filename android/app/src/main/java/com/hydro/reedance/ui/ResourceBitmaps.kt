package com.hydro.reedance.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Large drawable artwork (Home banners, the Premium mascot and hero) decoded once, off the UI thread.
 *
 * painterResource decodes a raster drawable synchronously on the main thread for every new composition.
 * Inside the Home grid and the banner pager, items are disposed when they leave the screen, so a
 * 1089×1361 banner was decoded again on each scroll back or auto-advance: a visible scroll hitch.
 */
private val resourceBitmaps = object : LruCache<Int, ImageBitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: Int, value: ImageBitmap) = value.width * value.height * 4
}

internal fun cachedResourceBitmap(@DrawableRes id: Int): ImageBitmap? = resourceBitmaps.get(id)

/** Decodes [id] (from drawable-nodpi, so never density-scaled) at most twice as large as [maxWidthPx]. */
internal suspend fun loadResourceBitmap(context: Context, @DrawableRes id: Int, maxWidthPx: Int): ImageBitmap? {
    cachedResourceBitmap(id)?.let { return it }
    return withContext(Dispatchers.IO) {
        cachedResourceBitmap(id) ?: try {
            val resources = context.resources
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
            BitmapFactory.decodeResource(resources, id, bounds)
            var sample = 1
            val target = maxWidthPx.coerceAtLeast(1)
            while(bounds.outWidth / (sample * 2) >= target) sample *= 2
            BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false; inSampleSize = sample })
                ?.also(Bitmap::prepareToDraw) // Upload to the GPU now, not on the first frame that draws it.
                ?.asImageBitmap()?.also { resourceBitmaps.put(id, it) }
        } catch(_: OutOfMemoryError) { null } catch(_: Exception) { null }
    }
}

/** Null until decoded (the caller's surface colour shows meanwhile); cached copies appear on the first frame. */
@Composable internal fun rememberResourceBitmap(@DrawableRes id: Int, maxWidthPx: Int = 0): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    val width = if(maxWidthPx > 0) maxWidthPx else context.resources.displayMetrics.widthPixels
    val bitmap by produceState(cachedResourceBitmap(id), id) {
        if(value == null) value = loadResourceBitmap(context, id, width)
    }
    return bitmap
}
