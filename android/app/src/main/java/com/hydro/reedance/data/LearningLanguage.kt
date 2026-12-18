package com.hydro.reedance.data

/** UI language is configurable; teaching explanations and meanings are always Persian. */
object LearningLanguage {
    const val persian = true
    const val meaningKey = "fa"
    /**
     * The learner's teaching language (TEACHING_LANGUAGES_FA.md §6): `fa`, `en` or a code such as `tr` whose
     * `lang-tr.json` a song pack may carry. Persian for now; the Settings choice comes later, and with it [persian] has to
     * follow [com.hydro.reedance.install.TeachingLesson.persianSlots] of the lesson on screen.
     */
    val teaching: String = "fa"
}
