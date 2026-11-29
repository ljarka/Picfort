package com.github.ljarka.picfort

import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.core.network.ServerUrlStore
import com.github.ljarka.picfort.local.hasLocalThumbnails
import com.github.ljarka.picfort.local.localImageUri
import com.github.ljarka.picfort.local.localThumbnailUrl
import com.github.ljarka.picfort.local.localVideoUri
import javax.inject.Inject

class UrlProvider @Inject constructor(private val serverUrlStore: ServerUrlStore) {

    fun getPreview(assetId: String, type: AssetType, isVideo: Boolean = false): String = when (type) {
        AssetType.LOCAL -> localUri(assetId, isVideo)
        AssetType.REMOTE -> "${serverUrlStore.serverUrl}/api/assets/$assetId/thumbnail?size=preview"
    }

    /** An Immich person's face (Search by people). */
    fun personThumbnail(personId: String): String = "${serverUrlStore.serverUrl}/api/people/$personId/thumbnail"

    fun getThumbnail(assetId: String, type: AssetType, isVideo: Boolean = false): String = when (type) {
        AssetType.LOCAL ->
            if (hasLocalThumbnails) localThumbnailUrl(assetId.toLong(), isVideo) else localUri(assetId, isVideo)

        AssetType.REMOTE -> "${serverUrlStore.serverUrl}/api/assets/$assetId/thumbnail"
    }

    /** Playable stream: Immich transcodes to a phone-friendly format when needed. */
    fun getVideo(assetId: String, type: AssetType): String = when (type) {
        AssetType.LOCAL -> localUri(assetId, isVideo = true)
        AssetType.REMOTE -> "${serverUrlStore.serverUrl}/api/assets/$assetId/video/playback"
    }

    /** Public Immich share link URL (`/s/<slug>` when a custom slug is set, else `/share/<key>`). */
    fun sharedLinkUrl(key: String, slug: String? = null): String =
        formatSharedLinkUrl(serverUrlStore.serverUrl, key, slug)

    private fun localUri(id: String, isVideo: Boolean) =
        (if (isVideo) localVideoUri(id.toLong()) else localImageUri(id.toLong())).toString()
}

internal fun formatSharedLinkUrl(serverUrl: String, key: String, slug: String? = null): String {
    val base = serverUrl.trimEnd('/')
    val cleanSlug = slug?.trim()?.takeIf { it.isNotEmpty() }
    return if (cleanSlug != null) "$base/s/$cleanSlug" else "$base/share/$key"
}
