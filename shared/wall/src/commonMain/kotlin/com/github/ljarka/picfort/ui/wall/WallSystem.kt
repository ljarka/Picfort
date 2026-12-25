package com.github.ljarka.picfort.ui.wall

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.window.DialogProperties
import kotlinx.datetime.LocalDate

/** "25 minutes ago", in the phone's language; both times are in milliseconds, [at] at least a minute earlier. */
internal expect fun timeAgo(at: Long, now: Long): String

/** Today in full for [locale], without the year: "Wednesday, 11 November". */
internal expect fun formatPanelDate(date: LocalDate, locale: Locale): String

/** What Coil loads for a wall photo or GIF. A GIF stands still when the phone is set to fewer animations (T-147). */
@Composable
internal expect fun wallImage(url: String?): Any?

/** A window over everything that takes care of the system's bars and the keyboard itself. */
internal expect fun edgeToEdgeDialog(): DialogProperties

/** The window of a photo opened from a post. */
internal expect fun photoDialog(): DialogProperties
