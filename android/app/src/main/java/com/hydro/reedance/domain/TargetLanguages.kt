package com.hydro.reedance.domain

import com.hydro.reedance.R

/**
 * The one list of song (target) languages. Must equal `$defs.language.enum` in
 * `assets/lesson.schema.json` (TargetLanguagesTest checks this).
 *
 * [launched] only decides whether the language picker offers it or shows "coming soon";
 * packages of every listed language are always accepted and installed.
 */
internal data class TargetLanguage(
    val code: String,
    val fa: String,
    val en: String,
    val defaultLocale: String,
    val flag: Int,
    val emoji: String,
    /** Spare letters for the honeycomb game: lowercase, no duplicates, the language's own script. */
    val alphabet: String,
    val launched: Boolean,
)

internal val TARGET_LANGUAGES: List<TargetLanguage> = listOf(
    TargetLanguage("en", "انگلیسی", "English", "en-GB", R.drawable.flag_gb_circle, "🇬🇧",
        "abcdefghijklmnopqrstuvwxyz", launched = true),
    TargetLanguage("tr", "ترکی", "Turkish", "tr-TR", R.drawable.flag_tr_circle, "🇹🇷",
        "abcçdefgğhıijklmnoöprsştuüvyzqwx", launched = true),
    TargetLanguage("es", "اسپانیایی", "Spanish", "es-ES", R.drawable.flag_es_circle, "🇪🇸",
        "abcdefghijklmnñopqrstuvwxyzáéíóúü", launched = false),
    TargetLanguage("ko", "کره‌ای", "Korean", "ko-KR", R.drawable.flag_kr_circle, "🇰🇷",
        "가각간갈감강개거건게겨고공과구그기나남너노누다달더도두드라리마만머모무미바버보부비사서소수시아어오우이자저조주차카타파하해호후", launched = false),
    TargetLanguage("de", "آلمانی", "German", "de-DE", R.drawable.flag_de_circle, "🇩🇪",
        "abcdefghijklmnopqrstuvwxyzäöüß", launched = false),
    TargetLanguage("fr", "فرانسوی", "French", "fr-FR", R.drawable.flag_fr_circle, "🇫🇷",
        "abcdefghijklmnopqrstuvwxyzàâæçéèêëîïôœùûüÿ", launched = false),
    TargetLanguage("ru", "روسی", "Russian", "ru-RU", R.drawable.flag_ru_circle, "🇷🇺",
        "абвгдеёжзийклмнопрстуфхцчшщъыьэюя", launched = false),
)

internal val TARGET_LANGUAGE_CODES: Set<String> = TARGET_LANGUAGES.mapTo(linkedSetOf()) { it.code }

internal fun targetLanguageOf(code: String): TargetLanguage? = TARGET_LANGUAGES.firstOrNull { it.code == code }

/** Languages written in Cyrillic; their text needs a font with Cyrillic glyphs (Vazirmatn has none). */
internal fun usesCyrillic(code: String): Boolean = code == "ru"
