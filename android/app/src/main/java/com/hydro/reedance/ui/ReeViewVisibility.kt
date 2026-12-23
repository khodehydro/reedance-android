package com.hydro.reedance.ui

/**
 * ReeView — learning with film — is **hidden for now** (the user's call, 2026-12): a later release unveils it.
 *
 * Nothing was deleted and nothing needs rebuilding. While this is `false`:
 * - the bottom bar has no ReeView tab — the slot beside Home belongs to Explore (MainTabSwipe.kt,
 *   FloatingNavigation.kt), and the bar walks Player ⇄ Explore ⇄ Home ⇄ Learn ⇄ Account;
 * - Home has no films section (Catalog.kt) and Settings has no ReeView questions (SettingsFaq.kt);
 * - the Account tab's Premium list leaves out the films row (AccountTab.kt);
 * - nothing navigates to [ReeViewRoute], so its page never opens.
 *
 * What stays, untouched and working, for the day it is revealed: [ReeViewScreen], [ReeViewHome], the film catalog and
 * scene player, `install/` (film packs, their versions and updates), the film part of the Premium rules and the
 * bookmarks a film's cards leave behind. Turning this to `true` puts the ReeView tab back beside the Player and hands
 * Home its films section again; Explore then returns to being a page of its own behind Home's «همه ›».
 */
internal const val ReeViewVisible = false
