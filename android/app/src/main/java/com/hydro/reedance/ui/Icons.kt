package com.hydro.reedance.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import com.hydro.reedance.R

// Exact Regular Rounded outlines from the web reference, drawn as native vectors.
object UiIcons {
    val Settings = R.drawable.uicon_settings
    val Headphones = R.drawable.uicon_headphones
    val HeadphonesFilled = R.drawable.uicon_headphones_filled
    val Game = R.drawable.uicon_game
    val GameFilled = R.drawable.uicon_game_filled
    val Dumbbell = R.drawable.uicon_dumbbell
    val DumbbellFilled = R.drawable.uicon_dumbbell_filled
    val Eye = R.drawable.uicon_eye
    val EyeClosed = R.drawable.uicon_eye_closed
    val Lyrics = R.drawable.uicon_lyrics
    val LyricsFilled = R.drawable.uicon_lyrics_filled
    val Notes = R.drawable.uicon_notes
    val NotesFilled = R.drawable.uicon_notes_filled
    val Words = R.drawable.uicon_words
    val WordsFilled = R.drawable.uicon_words_filled
    val BookOpen = R.drawable.uicon_book_open
    val BookOpenFilled = R.drawable.uicon_book_open_filled
    val Chalkboard = R.drawable.uicon_chalkboard
    val ChalkboardFilled = R.drawable.uicon_chalkboard_filled
    val Phrases = R.drawable.uicon_phrases
    val PhrasesFilled = R.drawable.uicon_phrases_filled
    val Original = R.drawable.uicon_original
    val OriginalFilled = R.drawable.uicon_original_filled
    val Lines = R.drawable.uicon_lines
    val LinesFilled = R.drawable.uicon_lines_filled
    val WordMode = R.drawable.uicon_word_mode
    val WordModeFilled = R.drawable.uicon_word_mode_filled
    val System = R.drawable.uicon_system
    val SystemFilled = R.drawable.uicon_system_filled
    val Light = R.drawable.uicon_light
    val LightFilled = R.drawable.uicon_light_filled
    val Dark = R.drawable.uicon_dark
    val DarkFilled = R.drawable.uicon_dark_filled
    val AllFilled = R.drawable.uicon_all_filled
    val CheckFilled = R.drawable.uicon_check_filled
    val GlobeFilled = R.drawable.uicon_globe_filled
    val VolumeFilled = R.drawable.uicon_volume_filled
    val HomeFilled = R.drawable.uicon_home_filled
    val ExploreFilled = R.drawable.uicon_explore_filled
    val ReviewFilled = R.drawable.uicon_review_filled
    val LibraryFilled = R.drawable.uicon_library_filled
    val Back = R.drawable.uicon_back
    /** ">" of a list row; mirrored in Persian. */
    val ChevronForward = R.drawable.uicon_chevron_forward
    val Backspace = R.drawable.uicon_backspace
    val AddToHome = R.drawable.uicon_add_to_home
    val Home = R.drawable.uicon_home
    val Explore = R.drawable.uicon_explore
    val Review = R.drawable.uicon_review
    val Library = R.drawable.uicon_library
    val User = R.drawable.uicon_user
    val UserFilled = R.drawable.uicon_user_filled
    /** Settings in the app header (a gear: Uicons «settings»). */
    val Gear = R.drawable.uicon_gear
    val UserAdd = R.drawable.uicon_user_add
    val Users = R.drawable.uicon_users
    val Gift = R.drawable.uicon_gift
    val PlayFilled = R.drawable.uicon_play_filled
    val PauseFilled = R.drawable.uicon_pause_filled
    val Share = R.drawable.uicon_share
    val ShareFilled = R.drawable.uicon_share_filled
    val CoffeeFilled = R.drawable.uicon_coffee_filled
    val Play = R.drawable.uicon_play
    val Film = R.drawable.uicon_film
    val FilmFilled = R.drawable.uicon_film_filled
    val Pause = R.drawable.uicon_pause
    val Lock = R.drawable.uicon_lock
    val LockOpen = R.drawable.uicon_lock_open
    val BookmarkFilled = R.drawable.uicon_bookmark_filled
    val Bookmark = R.drawable.uicon_bookmark
    /** The Leitner box on a word card: a package, outline when the word is out of the box, solid when it is in. */
    val Box = R.drawable.uicon_box
    val BoxFilled = R.drawable.uicon_box_filled
    /** A plain plus: adding a word of one's own to the Leitner box. */
    val Plus = R.drawable.uicon_plus
    val Quiz = R.drawable.uicon_quiz
    val QuizFilled = R.drawable.uicon_quiz_filled
    val Repeat = R.drawable.uicon_repeat
    val Replay10 = R.drawable.uicon_replay10
    val Replay5 = R.drawable.uicon_replay5
    val Forward10 = R.drawable.uicon_forward10
    val Volume = R.drawable.uicon_volume
    val Mute = R.drawable.uicon_mute
    val Star = R.drawable.uicon_star
    val CrownFilled = R.drawable.uicon_crown_filled
    val Crown = R.drawable.uicon_crown
    val Check = R.drawable.uicon_check
    val All = R.drawable.uicon_all
    val Search = R.drawable.uicon_search
    val CloudDownload = R.drawable.uicon_cloud_download
    val CloudDownloadFilled = R.drawable.uicon_cloud_download_filled
    val Globe = R.drawable.uicon_globe
    val Comment = R.drawable.uicon_comment
    val CommentFilled = R.drawable.uicon_comment_filled
    val Heart = R.drawable.uicon_heart
    val HeartFilled = R.drawable.uicon_heart_filled
    val MoreDots = R.drawable.uicon_menu_dots
    val Flag = R.drawable.uicon_flag
    val SendFilled = R.drawable.uicon_paper_plane_filled
    val Trash = R.drawable.uicon_trash
    val Copy = R.drawable.uicon_copy
    val Pencil = R.drawable.uicon_pencil
    val PencilFilled = R.drawable.uicon_pencil_filled
    val Eraser = R.drawable.uicon_eraser
    val Bulb = R.drawable.uicon_bulb
    val Cross = R.drawable.uicon_cross
    val Skip = R.drawable.uicon_skip
    val Fruit = R.drawable.uicon_fruit
    val FruitFilled = R.drawable.uicon_fruit_filled
    // Solid-only glyphs for the share dialog's floating sky.
    val StarFilled = R.drawable.uicon_star_filled
    val SparklesFilled = R.drawable.uicon_sparkles_filled
    val PlanetFilled = R.drawable.uicon_planet_filled
    val MusicNoteFilled = R.drawable.uicon_music_note_filled
    // The song equalizer (Settings): sliders-v, speaker (bass knob), waveform (depth knob), rotate-left (reset).
    val Equalizer = R.drawable.uicon_equalizer
    val EqualizerFilled = R.drawable.uicon_equalizer_filled
    val SpeakerFilled = R.drawable.uicon_speaker_filled
    val WaveformFilled = R.drawable.uicon_waveform_filled
    val RotateLeft = R.drawable.uicon_rotate_left
    // Settings → FAQ: the section badge and the accordion arrow (angle-small-down, turns up when open).
    val QuestionFilled = R.drawable.uicon_question_filled
    val ChevronDown = R.drawable.uicon_chevron_down
    // The Player tab (MusicPlayer.kt): music-note (the bar), smartphone (the phone's songs), list-music (empty lists),
    // shuffle, arrows-repeat-1 (repeat this song), step-backward / step-forward (previous / next song).
    val MusicNote = R.drawable.uicon_music_note
    val Phone = R.drawable.uicon_phone
    val PhoneFilled = R.drawable.uicon_phone_filled
    val ListMusic = R.drawable.uicon_list_music
    val Shuffle = R.drawable.uicon_shuffle
    val RepeatOne = R.drawable.uicon_repeat_one
    val PreviousFilled = R.drawable.uicon_previous_filled
    val NextFilled = R.drawable.uicon_next_filled
    // Lyrics: play a line slowly (turtle); speaking practice (microphone); privacy policy (shield).
    val Turtle = R.drawable.uicon_turtle
    val Microphone = R.drawable.uicon_microphone
    val MicrophoneFilled = R.drawable.uicon_microphone_filled
    val ShieldCheck = R.drawable.uicon_shield_check
    val ShieldCheckFilled = R.drawable.uicon_shield_check_filled
}
@Composable fun AppIcon(icon: Int, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    Icon(painterResource(icon), contentDescription, modifier, tint)
}
