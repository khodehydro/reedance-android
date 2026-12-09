package com.hydro.reedance.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.ContentScale

/** [cornerRadius] must match the caller's clip, otherwise the catalog cover draws its own (larger) rounding inside it. */
@Composable internal fun SongArtwork(songId: String, title: String, path: String?, modifier: Modifier = Modifier, coverUrl: String = "",
    cornerRadius: Dp = GroupedCardRadius) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val image = installedArtwork(path.takeIf { coverUrl.isBlank() }, size)
    Box(modifier.onSizeChanged { size = it }) {
        if(image == null) CoverImage(songId, title, Modifier.fillMaxSize(), coverUrl = coverUrl, cornerRadius = cornerRadius)
        else Image(image, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}
