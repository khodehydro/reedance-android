package com.hydro.reedance.ui

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Image links may use any common image extension, in any letter case. The decoder reads the real
 * format from the file's bytes, so a link's extension never has to match one fixed format.
 */
internal val CoverImageExtensions = listOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "avif")
private const val ext = "[.](?i:png|jpe?g|webp|gif|bmp|hei[cf]|avif)"
private val reeTalkPath = Regex("/reetalk/[a-z]{2}/[0-9]{2}/[0-9]{2,6}$ext")
private val artistPath = Regex("/artists/[a-z0-9-]+$ext")
// Song catalog: /songs/<lang>/<artist NN>.<ext> for the artist photo, /songs/<lang>/<artist>/<song NN>.<ext> for covers.
private val songPath = Regex("/songs/[a-z]{2}/[0-9]{2}(/[0-9]{2}){1,2}$ext")
// ReeView films: /reeview/<film NN>/<film NN>.<ext>, beside the film's /reeview/NN/NN.rdpack.
private val reeViewPath = Regex("/reeview/[0-9]{2}/[0-9]{2}$ext")
private val extensionAtEnd = Regex("$ext$")
// The CDN is tried with these when the listed file is missing (e.g. the catalog says .png but .jpg was uploaded).
private val fallbackExtensions = listOf("jpg", "png", "webp", "jpeg")

/**
 * The listed link first, then (for the Reedance CDN only) the same file name with the other common
 * extensions. Pure, so it is unit-tested.
 */
internal fun coverUrlCandidates(link: String): List<String> {
    val url = allowedCoverUrl(link) ?: return emptyList()
    if(url.host != "dl.reedance.ir") return listOf(url.toString())
    val path = url.encodedPath
    val current = path.substringAfterLast('.').lowercase()
    val stem = path.replace(extensionAtEnd, "")
    val others = fallbackExtensions.filter { it != current }.map { url.newBuilder().encodedPath("$stem.$it").build().toString() }
    return listOf(url.toString()) + others
}

internal fun allowedCoverUrl(link: String): HttpUrl? {
    val url = link.toHttpUrlOrNull() ?: return null
    val allowed = url.host == "raw.githubusercontent.com" ||
        // Reedance CDN: ReeTalk topic/season/dialogue covers, song covers, artist profile images and ReeView film covers.
        (url.host == "dl.reedance.ir" && (url.encodedPath.matches(reeTalkPath) || url.encodedPath.matches(artistPath) ||
            url.encodedPath.matches(songPath) || url.encodedPath.matches(reeViewPath)))
    if(!url.isHttps || !allowed || url.port != 443 ||
        url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) return null
    return url
}
