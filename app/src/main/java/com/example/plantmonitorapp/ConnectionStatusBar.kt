package com.example.plantmonitorapp

import android.net.nsd.NsdServiceInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.plantmonitorapp.ui.theme.BackgroundGrey
import com.example.plantmonitorapp.ui.theme.CustomGold
import com.example.plantmonitorapp.ui.theme.CustomSilver
import com.example.plantmonitorapp.ui.theme.ElevatedGrey

@Composable
fun DeviceConnectionStatusBar(deviceName: String,
                              connectionViewModel: ConnectionViewModel)
{
    val connectionSts = connectionViewModel.connectionSts.collectAsStateWithLifecycle(
        DeviceConnectionSts.CONNECTED)

    // This places the button in the center of the screen
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(BackgroundGrey)
            .statusBarsPadding()
            .padding(start = 8.dp, end = 8.dp, top = 8.dp)
    ) {
        println("Receiving Status: ${connectionSts.value}")
        TopPanel(deviceName, connectionSts.value)

        when(connectionSts.value)
        {
            DeviceConnectionSts.DISCONNECTED -> AlertDisconnect(connectionViewModel)
            DeviceConnectionSts.CONNECTING -> ConnectingDialog()
            DeviceConnectionSts.NOT_CONNECTED -> Unit
            DeviceConnectionSts.CONNECTED -> Unit
            else -> Unit
        }

    }
}

@Composable
fun TopPanel(deviceName: String, connectionSts: DeviceConnectionSts)
{
    ElevatedCard(
        shape = RoundedCornerShape(10.dp),
        elevation = CardDefaults.cardElevation(2.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = ElevatedGrey),
        modifier = Modifier.fillMaxWidth(1.0f)
    )
    {
        Row(modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically)
        {
            Text(text = deviceName,
                color = CustomSilver,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            TopPanelDevConnectStsIcon(connectionSts)

            Spacer(modifier = Modifier.width(8.dp))

            TopPanelDevConnectStsText(connectionSts)
        }
    }
}

@Composable
fun TopPanelDevConnectStsText(connectionSts: DeviceConnectionSts)
{
    Text(
        text =
            when(connectionSts)
            {
                DeviceConnectionSts.CONNECTED ->
                {
                    "Connected"
                }

                DeviceConnectionSts.UNKNOWN,
                DeviceConnectionSts.RECONNECTING,
                DeviceConnectionSts.CONNECTING ->
                {
                    "Connecting..."
                }

                DeviceConnectionSts.FAILED_TO_CONNECT,
                DeviceConnectionSts.NOT_CONNECTED,
                DeviceConnectionSts.DISCONNECTED ->
                {
                    "Disconnected"
                }
            },
        color = CustomSilver,
        style = MaterialTheme.typography.bodyMedium
    )
}

@Composable
fun TopPanelDevConnectStsIcon(connectionSts: DeviceConnectionSts)
{
    Icon(
        imageVector =
            when(connectionSts)
            {
                DeviceConnectionSts.CONNECTED ->
                {
                    Icons.Filled.Wifi
                }

                DeviceConnectionSts.UNKNOWN,
                DeviceConnectionSts.RECONNECTING,
                DeviceConnectionSts.CONNECTING ->
                {
                    Icons.Filled.Sync
                }

                DeviceConnectionSts.FAILED_TO_CONNECT,
                DeviceConnectionSts.NOT_CONNECTED,
                DeviceConnectionSts.DISCONNECTED ->
                {
                    Icons.Filled.WifiOff
                }


            },
        contentDescription = "Connection status",
        tint =
            when(connectionSts)
            {
                DeviceConnectionSts.CONNECTED ->
                {
                    Color(0xFF6FCF97)
                }

                DeviceConnectionSts.UNKNOWN,
                DeviceConnectionSts.RECONNECTING,
                DeviceConnectionSts.CONNECTING ->
                {
                    CustomGold
                }
                DeviceConnectionSts.FAILED_TO_CONNECT,
                DeviceConnectionSts.NOT_CONNECTED,
                DeviceConnectionSts.DISCONNECTED ->
                {
                    Color(0xFFFF7070)
                }
            },
        modifier = Modifier
            .size(24.dp)
    )
}

@Composable
fun AlertDisconnect(connectionViewModel: ConnectionViewModel)
{
    AlertDialog(
        onDismissRequest = {
            connectionViewModel.clearDisconnectState()
        },
        title = {
            Text("Connection Status")
        },
        text = {
            Text("Lost connection to device.")
        },
        confirmButton = {
            Button(
                onClick = {
                    connectionViewModel.clearDisconnectState()
                },
                colors = ButtonDefaults.buttonColors(containerColor = CustomGold,
                                                     contentColor = Color.Black)
            ) {
                Text("OK")
            }
        },
        containerColor = ElevatedGrey,
        titleContentColor = CustomSilver,
        textContentColor = CustomSilver
    )
}

@Composable
fun AlertFailedToConnect(connectionViewModel: ConnectionViewModel)
{
    AlertDialog(
        onDismissRequest = {
            connectionViewModel.clearDisconnectState()
        },
        title = {
            Text("Connection Status")
        },
        text = {
            Text("Failed to connect to selected device.")
        },
        confirmButton = {
            Button(
                onClick = {
                    connectionViewModel.clearDisconnectState()
                },
                colors = ButtonDefaults.buttonColors(containerColor = CustomGold,
                                                     contentColor = Color.Black)
            ) {
                Text("OK")
            }
        },
        containerColor = ElevatedGrey,
        titleContentColor = CustomSilver,
        textContentColor = CustomSilver
    )
}

@Composable
fun ConnectingDialog()
{
    Dialog(onDismissRequest = {}) {
        Card(colors = CardDefaults.cardColors(containerColor = ElevatedGrey)) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = CustomGold)
                Spacer(Modifier.height(16.dp))
                Text("Connecting...", color = CustomSilver)
            }
        }
    }
}
