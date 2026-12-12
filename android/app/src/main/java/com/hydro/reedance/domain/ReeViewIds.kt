package com.hydro.reedance.domain

/** ReeView ids in the shared Room tables (REEVIEW_ANDROID_FA.md §9.1, D1: no schema change). */
internal const val ReeViewPrefix = "reeview:"
/** Leitner (ReviewCard.songId) and Bookmark.songId: one per film. */
internal fun reeViewFilmId(movieId: String) = "$ReeViewPrefix$movieId"
/** QuizResult.songId, PracticeKey.songId and the practice progress key: one per card. */
internal fun reeViewCardKey(movieId: String, cardId: String) = "$ReeViewPrefix$movieId#$cardId"
internal fun isReeViewSongId(id: String) = id.startsWith(ReeViewPrefix)
internal fun reeViewMovieId(id: String) = id.removePrefix(ReeViewPrefix).substringBefore('#')
internal fun reeViewLanguage(id: String) = reeViewMovieId(id).substringBefore('-')
