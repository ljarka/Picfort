package com.github.ljarka.picfort.locked

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/**
 * Immich requires the user's PIN (or initial 6-digit PIN setup) before assets can move into the
 * Locked Folder. Shared by the full-screen viewer's padlock and the timeline's "Lock" action (T-144).
 */
@Composable
fun LockedFolderPinDialog(setupRequired: Boolean, onConfirm: (pinCode: String) -> Unit, onDismiss: () -> Unit) {
    var pin by remember(setupRequired) { mutableStateOf("") }
    var confirm by remember(setupRequired) { mutableStateOf("") }
    val pinMismatch = setupRequired && confirm.isNotEmpty() && pin != confirm
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (setupRequired) "Set up Locked Folder PIN" else "Enter Locked Folder PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit).take(if (setupRequired) 6 else 12) },
                    singleLine = true,
                    label = { Text(if (setupRequired) "6-digit PIN" else "PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                if (setupRequired) {
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it.filter(Char::isDigit).take(6) },
                        singleLine = true,
                        label = { Text("Confirm PIN") },
                        isError = pinMismatch,
                        supportingText = if (pinMismatch) {
                            { Text("PINs don't match") }
                        } else {
                            null
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    )
                }
            }
        },
        confirmButton = {
            val ready = if (setupRequired) pin.length == 6 && pin == confirm else pin.isNotBlank()
            TextButton(
                enabled = ready,
                onClick = { onConfirm(pin) },
            ) { Text(if (setupRequired) "Set PIN" else "Unlock") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
