package com.github.ljarka.picfort.ui.shopping

import androidx.compose.runtime.Composable
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.ui.photo.PhotoException
import com.github.ljarka.picfort.core.ui.photo.PhotoPicker
import com.github.ljarka.picfort.core.ui.photo.rememberPhotoPicker

/** As on Android: receipts need readable small print. */
private const val MAX_EDGE = 2400.0
private const val JPEG_QUALITY = 0.9

/** The two ways to a receipt's photo; [onPhoto] gets what makes the JPEG. */
@Composable
internal fun rememberReceiptPhoto(onPhoto: (suspend () -> ByteArray) -> Unit): PhotoPicker =
    rememberPhotoPicker { photo ->
        onPhoto {
            try {
                photo.jpeg(MAX_EDGE, JPEG_QUALITY)
            } catch (e: PhotoException) {
                throw PicfortServerException.Other(e.message.orEmpty())
            }
        }
    }
