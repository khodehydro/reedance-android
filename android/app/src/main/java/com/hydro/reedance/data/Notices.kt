package com.hydro.reedance.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** What a notice is about: its colour, glyph and haptic in the banner (ui/NoticeBanner.kt). */
enum class NoticeKind { INFO, SUCCESS, ERROR, OFFLINE, PREMIUM }

/**
 * One short message of the app, shown as an iOS-style banner at the top of the screen (ui/NoticeBanner.kt).
 * [text] may be bilingual «فارسی / English» (the model's and installers' messages): the banner shows the side of the
 * app language. [icon]: a drawable that replaces the kind's glyph (copy, trash…). [repeat] grows when the same text is
 * posted again while it waits or shows: its timer restarts instead of a second banner.
 */
data class Notice(val text: String, val kind: NoticeKind = NoticeKind.INFO, val icon: Int? = null, val id: Long = 0, val repeat: Int = 0)

/** The app's notices, shown one at a time in order. Anything may post one (a screen, the model, a worker callback). */
object Notices {
    private const val MAX_WAITING = 4
    private var next = 0L
    private val pending = MutableStateFlow<List<Notice>>(emptyList())
    val queue: StateFlow<List<Notice>> = pending

    fun show(text: String, kind: NoticeKind = NoticeKind.INFO, icon: Int? = null) {
        val clean = text.trim()
        if(clean.isEmpty()) return
        // Every notice the app shows (a failed save, load or download, a copy…) goes to logcat too.
        com.hydro.reedance.AppLog.w("notice", "${kind.name.lowercase()}: $clean")
        synchronized(this) {
            pending.update { list ->
                val same = list.indexOfFirst { it.text == clean }
                if(same >= 0) list.toMutableList().also { it[same] = it[same].copy(kind = kind, icon = icon, repeat = it[same].repeat + 1) }
                else (list + Notice(clean, kind, icon, ++next)).takeLast(MAX_WAITING)
            }
        }
    }

    /** The banner of [id] has gone (its time ran out, or it was tapped or swiped away). */
    fun done(id: Long) = pending.update { list -> list.filterNot { it.id == id } }
}
