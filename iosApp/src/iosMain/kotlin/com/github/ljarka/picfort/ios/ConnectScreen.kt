package com.github.ljarka.picfort.ios

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import platform.Foundation.NSProcessInfo

/** For the pilot only (T-158): a plain form. The real one is Android's setup page (T-058). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConnectScreen(connector: Connector, onConnected: (Connection) -> Unit) {
    var immich by remember { mutableStateOf(fromLaunch("PICFORT_TEST_IMMICH_URL")) }
    var email by remember { mutableStateOf(fromLaunch("PICFORT_TEST_IMMICH_EMAIL")) }
    val password = rememberTextFieldState(fromLaunch("PICFORT_TEST_IMMICH_PASSWORD"))
    var picfort by remember { mutableStateOf(fromLaunch("PICFORT_TEST_SERVER_URL")) }
    val key = rememberTextFieldState()
    val form = ConnectForm(immich, email, password.text.toString(), picfort, key.text.toString())
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun connect() {
        busy = true
        error = null
        scope.launch {
            try {
                val connection = connector.connect(form)
                if (connection.save()) onConnected(connection) else error = "The iPhone couldn't save the login"
            } catch (e: ConnectException) {
                error = e.message
            } finally {
                busy = false
            }
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Connect Picfort") }) }) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .padding(padding)
                .imePadding()
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Field("Immich address", immich, KeyboardType.Uri) { immich = it }
            Field("Email", email, KeyboardType.Email) { email = it }
            SecretField("Password", password)
            Field("Picfort server address", picfort, KeyboardType.Uri) { picfort = it }
            SecretField("API key (if the server has one)", key)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = ::connect, enabled = form.isComplete && !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "Connecting…" else "Connect")
            }
        }
    }
}

/** Saves typing on a test phone: a Mac with the phone paired can start the app with these set (see AGENTS.md). */
private fun fromLaunch(name: String): String = NSProcessInfo.processInfo.environment[name] as? String ?: ""

@Composable
private fun Field(label: String, value: String, type: KeyboardType, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = type, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SecretField(label: String, state: TextFieldState) {
    OutlinedSecureTextField(state, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
}
