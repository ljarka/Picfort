package com.github.ljarka.picfort.ui.wall

import android.content.Context
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.window.DialogProperties
import coil3.decode.BitmapFactoryDecoder
import coil3.request.ImageRequest
import java.time.format.DateTimeFormatter
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate

internal actual fun timeAgo(at: Long, now: Long): String =
    DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()

internal actual fun formatPanelDate(date: LocalDate, locale: Locale): String {
    val pattern = runCatching { DateFormat.getBestDateTimePattern(locale.platformLocale, "EEEEdMMMM") }
        .getOrNull()?.takeIf { it.isNotBlank() } ?: "EEEE, d MMMM"
    return date.toJavaLocalDate().format(DateTimeFormatter.ofPattern(pattern, locale.platformLocale))
}

/** With "Remove animations" on, a GIF shows only its first frame. */
@Composable
internal actual fun wallImage(url: String?): Any? {
    val context = LocalContext.current
    return remember(url) {
        if (url == null || !animationsOff(context)) {
            url
        } else {
            ImageRequest.Builder(context).data(url).decoderFactory(BitmapFactoryDecoder.Factory()).build()
        }
    }
}

private fun animationsOff(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

internal actual fun edgeToEdgeDialog() =
    DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

internal actual fun photoDialog() = DialogProperties(usePlatformDefaultWidth = false)
