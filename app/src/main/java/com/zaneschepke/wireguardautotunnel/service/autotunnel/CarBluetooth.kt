package com.zaneschepke.wireguardautotunnel.service.autotunnel

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import timber.log.Timber

object CarBluetooth {
    fun hasPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun pairedDevices(context: Context): List<Pair<String, String>> {
        if (!hasPermission(context)) return emptyList()
        return try {
            context
                .getSystemService(BluetoothManager::class.java)
                ?.adapter
                ?.bondedDevices
                .orEmpty()
                .map { it.address to (it.name ?: it.address) }
                .sortedBy { it.second }
        } catch (e: SecurityException) {
            Timber.w(e, "Bluetooth permission required to list paired devices")
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun connected(context: Context, address: String): Flow<Boolean> = callbackFlow {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (
            adapter == null ||
                !hasPermission(context) ||
                !BluetoothAdapter.checkBluetoothAddress(address)
        ) {
            trySend(false)
            close()
            return@callbackFlow
        }
        val device = adapter.getRemoteDevice(address)
        var receivedLinkState = false
        val filter =
            IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            }
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                        if (
                            intent.getIntExtra(
                                BluetoothAdapter.EXTRA_STATE,
                                BluetoothAdapter.ERROR,
                            ) == BluetoothAdapter.STATE_OFF
                        ) {
                            receivedLinkState = true
                            trySend(false)
                        }
                        return
                    }
                    val remote =
                        IntentCompat.getParcelableExtra(
                            intent,
                            BluetoothDevice.EXTRA_DEVICE,
                            BluetoothDevice::class.java,
                        )
                    if (remote != device) return
                    if (
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            intent.getIntExtra(
                                BluetoothDevice.EXTRA_TRANSPORT,
                                BluetoothDevice.TRANSPORT_AUTO,
                            ) == BluetoothDevice.TRANSPORT_LE
                    )
                        return
                    receivedLinkState = true
                    trySend(intent.action == BluetoothDevice.ACTION_ACL_CONNECTED)
                }
            }

        // Bluetooth broadcasts can originate from a system app outside the system UID.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        try {
            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                    Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
            ) {
                trySend(device.isConnected(BluetoothDevice.TRANSPORT_BREDR))
            } else {
                trySend(false)
                // Older Android exposes an initial device state through audio profiles. Once an
                // ACL event arrives it takes precedence over these asynchronous initial reads.
                val listener =
                    object : BluetoothProfile.ServiceListener {
                        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                            try {
                                if (
                                    !receivedLinkState &&
                                        proxy.getConnectionState(device) ==
                                            BluetoothProfile.STATE_CONNECTED
                                ) {
                                    trySend(true)
                                }
                            } catch (e: SecurityException) {
                                Timber.w(
                                    e,
                                    "Bluetooth permission required to read car connection state",
                                )
                            } finally {
                                adapter.closeProfileProxy(profile, proxy)
                            }
                        }

                        override fun onServiceDisconnected(profile: Int) = Unit
                    }
                if (adapter.isEnabled) {
                    adapter.getProfileProxy(context, listener, BluetoothProfile.HEADSET)
                    adapter.getProfileProxy(context, listener, BluetoothProfile.A2DP)
                }
            }
        } catch (e: SecurityException) {
            Timber.w(e, "Bluetooth permission required to monitor the car")
            trySend(false)
        }
        awaitClose { context.unregisterReceiver(receiver) }
    }
        .flowOn(Dispatchers.Main.immediate)
        .distinctUntilChanged()
}
