package com.github.ljarka.picfort.ui.events.reminders

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.ljarka.picfort.core.ui.notifications.NotificationPermission
import com.github.ljarka.picfort.core.ui.page.SwipeBack
import com.github.ljarka.picfort.core.ui.page.WhileVisible
import com.github.ljarka.picfort.ui.events.EventsTab
import kotlinx.coroutines.launch

/** The iPhone's default reminders: the "Event reminders" section of Android's Settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventRemindersScreen(tab: EventsTab, onBack: () -> Unit) {
    val reminders = tab.reminders
    val defaults by reminders.store.defaults.collectAsStateWithLifecycle()
    var canNotify by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    // Read again when coming back from the iPhone's Settings.
    WhileVisible(reminders) { canNotify = !NotificationPermission.isDenied() }
    SwipeBack(onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Event reminders") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            EventReminderSettingsContent(
                defaults = defaults,
                notificationsOn = canNotify,
                onDefault = { kind, preset ->
                    reminders.store.setDefault(kind, preset)
                    if (preset != null) {
                        scope.launch {
                            reminders.askToNotify()
                            canNotify = !NotificationPermission.isDenied()
                        }
                    }
                },
                onAllowNotifications = NotificationPermission::openSettings,
            )
        }
    }
}
