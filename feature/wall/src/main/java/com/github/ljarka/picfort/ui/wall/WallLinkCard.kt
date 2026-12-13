package com.github.ljarka.picfort.ui.wall

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.decode.BitmapFactoryDecoder
import coil3.request.ImageRequest

/**
 * Link previews: wide image over the title (pages, and YouTube at 16:9 with a play badge);
 * a reel's tall thumbnail next to it.
 */
private const val PAGE_IMAGE_RATIO = 1.91f
private const val WIDE_VIDEO_IMAGE_RATIO = 16f / 9f
private const val VIDEO_IMAGE_RATIO = 9f / 16f
private val VIDEO_THUMB_WIDTH = 128.dp

/**
 * The preview of a post's link (T-147). A tap opens the link with `ACTION_VIEW`, so a reel
 * opens in the Instagram (TikTok, YouTube) app when it is installed: Picfort never plays it.
 */
@Composable
internal fun WallLinkCard(link: WallLink, modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    val shape = RoundedCornerShape(12.dp)
    val open = Modifier.clickable(role = Role.Button, onClickLabel = "Open ${link.site}") {
        runCatching { uriHandler.openUri(link.url) }
    }
    val container = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .then(open)
    when {
        link.isWideVideo && link.imageUrl != null -> Column(container) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(WIDE_VIDEO_IMAGE_RATIO)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = link.imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                PlayBadge(size = 56.dp)
            }
            LinkText(link, Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
        }

        link.isVideo || link.imageUrl == null -> Row(container, verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(VIDEO_THUMB_WIDTH)
                    .then(
                        if (link.isVideo && link.imageUrl != null) {
                            Modifier.aspectRatio(VIDEO_IMAGE_RATIO)
                        } else {
                            Modifier.height(72.dp)
                        },
                    )
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (link.imageUrl != null) {
                    AsyncImage(
                        model = link.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (!link.isVideo) {
                    Text(
                        link.site.take(1).uppercase(),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (link.isVideo) PlayBadge()
            }
            LinkText(link, Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp))
        }

        else -> Column(container) {
            AsyncImage(
                model = link.imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(PAGE_IMAGE_RATIO)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            LinkText(link, Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun LinkText(link: WallLink, modifier: Modifier) {
    Column(modifier) {
        // Without a title the site (often just the domain) is the title: no line twice.
        if (link.title != null) {
            Text(
                link.site,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
        }
        Text(
            link.title ?: link.site,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlayBadge(size: Dp = 36.dp) {
    Box(
        Modifier
            .size(size)
            .background(Color.Black.copy(alpha = 0.55f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.PlayArrow, contentDescription = "Video", tint = Color.White)
    }
}

/** [text] with every URL clickable (opened by the system) and underlined in the primary colour. */
@Composable
internal fun linkified(text: String): AnnotatedString {
    val styles = TextLinkStyles(
        SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline),
    )
    return remember(text, styles) {
        buildAnnotatedString {
            var at = 0
            urlsIn(text).forEach { range ->
                append(text.substring(at, range.first))
                val url = text.substring(range)
                withLink(LinkAnnotation.Url(url, styles)) { append(url) }
                at = range.last + 1
            }
            append(text.substring(at))
        }
    }
}

/** A wall photo or GIF; with "Remove animations" on, a GIF shows only its first frame (T-147). */
@Composable
internal fun wallImage(url: String?): Any? {
    val context = LocalContext.current
    return remember(url) {
        if (url == null || !animationsOff(context)) {
            url
        } else {
            ImageRequest.Builder(context).data(url).decoderFactory(BitmapFactoryDecoder.Factory()).build()
        }
    }
}
