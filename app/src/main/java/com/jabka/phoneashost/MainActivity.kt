package com.jabka.phoneashost

import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jabka.phoneashost.ui.ConnState
import com.jabka.phoneashost.ui.HostController
import com.jabka.phoneashost.ui.LogConsole
import com.jabka.phoneashost.ui.Mascot
import com.jabka.phoneashost.ui.RootMethodScreen
import com.jabka.phoneashost.ui.ScenariosScreen
import com.jabka.phoneashost.ui.SettingsScreen
import com.jabka.phoneashost.ui.TerminalScreen
import com.jabka.phoneashost.ui.theme.PhoneAsHostTheme
import androidx.compose.ui.res.stringResource
import com.jabka.phoneashost.usb.LinkMode

class MainActivity : ComponentActivity() {

    private lateinit var controller: HostController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = HostController(applicationContext)

        setContent {
            PhoneAsHostTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppScreen(controller)
                }
            }
        }

        handleUsbIntent(intent)
        controller.scanAndConnect()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUsbIntent(intent)
    }

    private fun handleUsbIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            device?.let { controller.connectTo(it) }
        }
    }

    override fun onDestroy() {
        controller.disconnect()
        super.onDestroy()
    }
}

@androidx.compose.runtime.Composable
private fun AppScreen(controller: HostController) {
    val state by controller.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("PhoneAsHost")
                        Text(
                            text = statusText(state.conn, state.deviceLabel),
                            style = MaterialTheme.typography.labelSmall,
                        ) // текст уже локализован ниже через stringResource по каждому состоянию
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Mascot(statusText = state.log.lastOrNull()?.text.orEmpty())

            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.tab_scenarios)) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.tab_root)) })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text(stringResource(R.string.tab_terminal)) })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text(stringResource(R.string.tab_settings)) })
            }

            when (tab) {
                0 -> ScenariosScreen(controller, state.mode, Modifier.weight(1f))
                1 -> RootMethodScreen(controller, Modifier.weight(1f))
                2 -> TerminalScreen(controller, state.mode, Modifier.weight(1f))
                3 -> SettingsScreen(Modifier.weight(1f))
            }

            LogConsole(
                lines = state.log,
                progress = state.progress,
                progressLabel = state.progressLabel,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

@androidx.compose.runtime.Composable
private fun statusText(conn: ConnState, label: String): String = when (conn) {
    ConnState.DISCONNECTED -> stringResource(R.string.status_disconnected)
    ConnState.CONNECTING -> stringResource(R.string.status_connecting)
    ConnState.WAITING_FOR_APPROVAL -> stringResource(R.string.status_waiting_approval)
    ConnState.READY -> label
    ConnState.ERROR -> stringResource(R.string.status_error)
}
