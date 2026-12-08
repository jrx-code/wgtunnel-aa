package com.zaneschepke.wireguardautotunnel.ui.screens.autotunnel

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.zaneschepke.wireguardautotunnel.R
import com.zaneschepke.wireguardautotunnel.service.autotunnel.CarBluetooth
import com.zaneschepke.wireguardautotunnel.ui.common.button.SurfaceRow
import com.zaneschepke.wireguardautotunnel.ui.common.text.DescriptionText

@Composable
internal fun CarBluetoothPicker(address: String?, onAddressSelected: (String?) -> Unit) {
    val context = LocalContext.current
    var devices by remember { mutableStateOf(CarBluetooth.pairedDevices(context)) }
    var selecting by remember { mutableStateOf(false) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                devices = CarBluetooth.pairedDevices(context)
                selecting = true
            }
        }
    val selectedName = devices.firstOrNull { it.first == address }?.second ?: address

    SurfaceRow(
        leading = { Icon(Icons.Outlined.Bluetooth, contentDescription = null) },
        title = stringResource(R.string.android_auto_bluetooth_car),
        description = {
            DescriptionText(
                selectedName ?: stringResource(R.string.android_auto_bluetooth_disabled),
            )
        },
        onClick = {
            if (CarBluetooth.hasPermission(context)) {
                devices = CarBluetooth.pairedDevices(context)
                selecting = true
            } else {
                permission.launch(Manifest.permission.BLUETOOTH_CONNECT)
            }
        },
    )

    if (selecting) {
        AlertDialog(
            onDismissRequest = { selecting = false },
            title = { Text(stringResource(R.string.android_auto_bluetooth_car)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (devices.isEmpty())
                        Text(stringResource(R.string.android_auto_bluetooth_empty))
                    devices.forEach { (deviceAddress, name) ->
                        TextButton(
                            onClick = {
                                onAddressSelected(deviceAddress)
                                selecting = false
                            },
                        ) {
                            Text(name)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onAddressSelected(null)
                        selecting = false
                    },
                ) {
                    Text(stringResource(R.string.android_auto_bluetooth_projection_only))
                }
            },
            dismissButton = {
                TextButton(onClick = { selecting = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
