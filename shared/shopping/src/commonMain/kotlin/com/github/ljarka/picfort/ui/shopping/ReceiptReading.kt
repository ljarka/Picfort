package com.github.ljarka.picfort.ui.shopping

/** Shop, date and total read from a receipt's photo; what wasn't legible is null. */
data class ReceiptReading(val shop: String? = null, val date: String? = null, val totalMinor: Long? = null)

/** Reads a receipt's photo on the phone. Only some Android phones can; an iPhone has none. */
interface ReceiptReader {
    suspend fun isSupported(): Boolean
    suspend fun read(photoBytes: ByteArray): ReceiptReading?

    /** The photo as the server keeps it, to read it again. */
    suspend fun storedPhoto(photoUrl: String): ByteArray
}
