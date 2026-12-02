package com.portablerescue.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private const val ACTION_USB_PERMISSION =
    "com.portablerescue.android.USB_PERMISSION"

class MainActivity : ComponentActivity() {
    private lateinit var usbManager: UsbManager

    private var usbDevices by mutableStateOf<List<UsbDevice>>(emptyList())
    private var status by mutableStateOf(
        "Connect a target phone using a USB OTG adapter."
    )

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    refreshDevices()
                    status = "USB device connected."
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    refreshDevices()
                    status = "USB device disconnected."
                }

                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(
                        UsbManager.EXTRA_PERMISSION_GRANTED,
                        false
                    )
                    status = if (granted) {
                        "USB permission granted. Device is ready for supported communication."
                    } else {
                        "USB permission was not granted."
                    }
                    refreshDevices()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager

        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_PERMISSION)
        }

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(
                usbReceiver,
                filter,
                Context.RECEIVER_NOT_EXPORTED
            )
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(usbReceiver, filter)
        }

        refreshDevices()

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            "POCKET RESCUE",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            "Multi-brand Android diagnostics",
                            style = MaterialTheme.typography.titleMedium
                        )

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "USB WORKSTATION",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(status)
                                Button(onClick = { refreshDevices() }) {
                                    Text("Refresh USB devices")
                                }
                            }
                        }

                        Text(
                            "Connected USB devices (${usbDevices.size})",
                            style = MaterialTheme.typography.titleMedium
                        )

                        if (usbDevices.isEmpty()) {
                            Text("No USB devices detected. Connect a phone through OTG.")
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(
                                    items = usbDevices,
                                    key = { it.deviceId }
                                ) { device ->
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(device.productName ?: "USB device")
                                            Text(
                                                "Vendor ID: ${device.vendorId} • Product ID: ${device.productId}"
                                            )
                                            Text("USB class: ${device.deviceClass}")
                                            Button(
                                                onClick = {
                                                    requestUsbPermission(device)
                                                }
                                            ) {
                                                Text(
                                                    if (usbManager.hasPermission(device)) {
                                                        "Permission granted"
                                                    } else {
                                                        "Request USB permission"
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            "Foundation milestone: USB detection and permission flow. " +
                                "ADB, Fastboot and repair operations are not implemented yet.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }

    private fun refreshDevices() {
        usbDevices = usbManager.deviceList.values.toList()
    }

    private fun requestUsbPermission(device: UsbDevice) {
        if (usbManager.hasPermission(device)) {
            status = "Permission already granted for this USB device."
            return
        }

        val permissionIntent = PendingIntent.getBroadcast(
            this,
            device.deviceId,
            Intent(ACTION_USB_PERMISSION).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        )

        usbManager.requestPermission(device, permissionIntent)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(usbReceiver) }
        super.onDestroy()
    }
}
