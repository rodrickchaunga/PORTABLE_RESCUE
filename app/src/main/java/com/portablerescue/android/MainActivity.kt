package com.portablerescue.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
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
    private var usbPermissions by mutableStateOf<Map<Int, Boolean>>(emptyMap())
    private var status by mutableStateOf(
        "Connect a target phone using a USB OTG adapter."
    )
    private var inspectionReport by mutableStateOf(
        "Select a device and inspect its USB interfaces."
    )

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    refreshDevices()
                    inspectionReport = "Device detected. You can inspect its USB interfaces."
                    status = "USB device connected."
                }

                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    refreshDevices()
                    inspectionReport = "Device disconnected."
                    status = "USB device disconnected."
                }

                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(
                        UsbManager.EXTRA_PERMISSION_GRANTED,
                        false
                    )

                    refreshDevices()

                    status = if (granted) {
                        "USB permission granted. Interface inspection is available."
                    } else {
                        "USB permission was not granted."
                    }

                    inspectionReport = if (granted) {
                        "Permission granted. Tap Inspect USB interfaces to continue."
                    } else {
                        "USB permission was not granted. Try requesting permission again."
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
                        verticalArrangement = Arrangement.spacedBy(12.dp)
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
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(
                                    items = usbDevices,
                                    key = { it.deviceId }
                                ) { device ->
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                device.productName ?: "USB device",
                                                style = MaterialTheme.typography.titleMedium
                                            )

                                            Text(
                                                "Vendor ID: ${device.vendorId} • " +
                                                    "Product ID: ${device.productId}"
                                            )

                                            Text(
                                                "Device class: ${hex(device.deviceClass)}"
                                            )

                                            Button(
                                                onClick = {
                                                    requestUsbPermission(device)
                                                }
                                            ) {
                                                Text(
                                                    if (usbPermissions[device.deviceId] == true) {
                                                        "USB permission granted"
                                                    } else {
                                                        "Request USB permission"
                                                    }
                                                )
                                            }

                                            Button(
                                                enabled = usbPermissions[device.deviceId] == true,
                                                onClick = {
                                                    inspectUsbDevice(device)
                                                }
                                            ) {
                                                Text("Inspect USB interfaces")
                                            }

                                            Text(
                                                inspectionReport,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            "USB interface inspection milestone. " +
                                "ADB protocol, Fastboot and repair operations " +
                                "are not implemented yet.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }

    private fun refreshDevices() {
        val devices = usbManager.deviceList.values.toList()
        usbDevices = devices
        usbPermissions = devices.associate { device ->
            device.deviceId to usbManager.hasPermission(device)
        }

        if (devices.isNotEmpty() && inspectionReport == "Device disconnected.") {
            inspectionReport = "Device detected. You can inspect its USB interfaces."
        }
    }

    private fun requestUsbPermission(device: UsbDevice) {
        if (usbManager.hasPermission(device)) {
            usbPermissions = usbPermissions + (device.deviceId to true)
            status = "Permission already granted for this USB device."
            inspectionReport = "Permission granted. Tap Inspect USB interfaces to continue."
            return
        }

        val permissionIntent = PendingIntent.getBroadcast(
            this,
            device.deviceId,
            Intent(ACTION_USB_PERMISSION).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= 31) {
                    PendingIntent.FLAG_MUTABLE
                } else {
                    0
                }
        )

        usbManager.requestPermission(device, permissionIntent)
    }

    private fun inspectUsbDevice(device: UsbDevice) {
        if (!usbManager.hasPermission(device)) {
            status = "Grant USB permission before inspecting this device."
            return
        }

        inspectionReport = try {
            buildString {
                appendLine("USB INTERFACE REPORT")
                appendLine("Device: ${device.productName ?: "Unknown"}")
                appendLine("Vendor ID: ${hex(device.vendorId)}")
                appendLine("Product ID: ${hex(device.productId)}")
                appendLine("Interface count: ${device.interfaceCount}")
                appendLine()

                var adbFound = false

                if (device.interfaceCount == 0) {
                    appendLine("No USB interfaces were exposed.")
                }

                for (i in 0 until device.interfaceCount) {
                    val usbInterface = device.getInterface(i)

                    val interfaceClass = usbInterface.interfaceClass
                    val subclass = usbInterface.interfaceSubclass
                    val protocol = usbInterface.interfaceProtocol

                    val isAdb = interfaceClass == 0xFF &&
                        subclass == 0x42 &&
                        protocol == 0x01

                    if (isAdb) adbFound = true

                    appendLine("INTERFACE ${i + 1}")
                    appendLine("ID: ${usbInterface.id}")
                    appendLine("Class: ${hex(interfaceClass)}")
                    appendLine("Subclass: ${hex(subclass)}")
                    appendLine("Protocol: ${hex(protocol)}")
                    appendLine("Endpoints: ${usbInterface.endpointCount}")

                    if (isAdb) {
                        appendLine("ADB-compatible interface signature detected.")
                    }

                    for (j in 0 until usbInterface.endpointCount) {
                        val endpoint = usbInterface.getEndpoint(j)

                        val direction = when (endpoint.direction) {
                            UsbConstants.USB_DIR_IN -> "IN (device to host)"
                            UsbConstants.USB_DIR_OUT -> "OUT (host to device)"
                            else -> "Unknown"
                        }

                        val type = when (endpoint.type) {
                            UsbConstants.USB_ENDPOINT_XFER_CONTROL -> "CONTROL"
                            UsbConstants.USB_ENDPOINT_XFER_ISOC -> "ISOCHRONOUS"
                            UsbConstants.USB_ENDPOINT_XFER_BULK -> "BULK"
                            UsbConstants.USB_ENDPOINT_XFER_INT -> "INTERRUPT"
                            else -> "UNKNOWN"
                        }

                        appendLine(
                            "  Endpoint ${j + 1}: " +
                                "Address=${hex(endpoint.address)}, " +
                                "Direction=$direction, Type=$type, " +
                                "MaxPacket=${endpoint.maxPacketSize}"
                        )
                    }

                    appendLine()
                }

                appendLine("ADB INTERFACE CHECK")
                appendLine(
                    if (adbFound) {
                        "ADB-compatible interface signature found."
                    } else {
                        "No standard ADB interface signature detected."
                    }
                )
                appendLine()
                appendLine(
                    "Note: Interface detection alone does not establish " +
                        "an authenticated ADB connection."
                )
            }
        } catch (e: Exception) {
            "Interface inspection failed: ${e.message ?: "Unknown error"}"
        }
    }

    private fun hex(value: Int): String =
        "0x" + value.toString(16).uppercase().padStart(2, '0')

    override fun onDestroy() {
        runCatching { unregisterReceiver(usbReceiver) }
        super.onDestroy()
    }
}
