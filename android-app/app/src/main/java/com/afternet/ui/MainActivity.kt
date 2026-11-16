package com.afternet.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.afternet.AfternetApplication
import com.afternet.ui.theme.AFTERNETTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AfternetApplication
        setContent {
            AFTERNETTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AppRoot(app)
                }
            }
        }
    }
}

private enum class Destination { HOME, CREATE, DETAIL, DIAGNOSTICS }

/** Minimal navigation: one destination state, saved across rotation. */
@Composable
private fun AppRoot(app: AfternetApplication) {
    var destination by rememberSaveable { mutableStateOf(Destination.HOME) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val rows by app.reports.reports.collectAsState(initial = emptyList())

    BackHandler(enabled = destination != Destination.HOME) { destination = Destination.HOME }

    when (destination) {
        Destination.HOME -> HomeScreen(
            rows = rows,
            onCreate = { destination = Destination.CREATE },
            onOpen = { id ->
                selectedId = id
                destination = Destination.DETAIL
            },
            onDiagnostics = { destination = Destination.DIAGNOSTICS },
        )
        Destination.CREATE -> CreateSosScreen(
            repository = app.reports,
            onSaved = { id ->
                selectedId = id
                destination = Destination.DETAIL
            },
            onBack = { destination = Destination.HOME },
        )
        Destination.DETAIL -> ReportDetailScreen(
            repository = app.reports,
            messageId = selectedId.orEmpty(),
            onBack = { destination = Destination.HOME },
        )
        Destination.DIAGNOSTICS -> DiagnosticsScreen(
            localDeviceId = app.localDeviceId,
            transports = app.transports,
            devTest = app.devTest,
            onBack = { destination = Destination.HOME },
        )
    }
}
