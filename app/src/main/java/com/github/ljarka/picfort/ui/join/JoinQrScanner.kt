package com.github.ljarka.picfort.ui.join

import android.content.Context
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** Opens the Google code scanner (ADR 0026) for a Picfort family QR code. */
fun scanJoinQr(context: Context, onScanned: (String?) -> Unit, onFailed: (String) -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    val showFailure: (Throwable) -> Unit = {
        onFailed("Couldn't open the scanner: ${it.message ?: "Google Play services"}")
    }
    runCatching { GmsBarcodeScanning.getClient(context, options).startScan() }
        .onSuccess { task ->
            task.addOnSuccessListener { onScanned(it.rawValue) }
                .addOnFailureListener(showFailure)
        }
        .onFailure(showFailure)
}
