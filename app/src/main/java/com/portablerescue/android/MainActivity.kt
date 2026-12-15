package com.portablerescue.android

import android.app.PendingIntent
import androidx.compose.foundation.layout.Row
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.cert.KadbCert
import com.flyfishxu.kadb.cert.OkioFilePrivateKeyStore
import com.flyfishxu.kadb.usb.KadbUsb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.Path.Companion.toPath

private const val ACTION_USB_PERMISSION =
    "com.portablerescue.android.USB_PERMISSION"

class MainActivity : ComponentActivity() {
    private lateinit var usbManager: UsbManager

    private val activityScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val adbTransportMutex = Mutex()
    // Tracks every created client until it has been closed exactly once.
    // The separate lock also lets onDestroy close clients even if a coroutine
    // responsible for asynchronous cleanup is cancelled during teardown.
    private val adbClientCloseLock = Any()
    private val adbManagedClients = mutableSetOf<Kadb>()
    // Guarded by adbClientCloseLock so a client created during teardown
    // cannot be registered after onDestroy has claimed the remaining clients.
    private var activityDestroyed = false

    private var adbClient: Kadb? = null
    private var adbDeviceName: String? = null
    private var adbTargetDeviceName: String? = null
    private var adbAttemptId = 0

    private var adbBusy by mutableStateOf(false)
    private var adbConnected by mutableStateOf(false)
    private var adbStatus by mutableStateOf("ADB is waiting for a device.")
    private var adbReport by mutableStateOf("")
    private var deviceInfoBusy by mutableStateOf(false)
    private var deviceInfoRequestId = 0L
    private var hardwareDiagnosticsBusy by mutableStateOf(false)
    private var hardwareDiagnosticsRequestId = 0L
    private var hardwareDiagnosticsReport by mutableStateOf("")
    private var systemDiagnosticsBusy by mutableStateOf(false)
    private var systemDiagnosticsRequestId = 0L
    private var systemDiagnosticsReport by mutableStateOf("")
    private var fastbootBusy by mutableStateOf(false)
    private var fastbootRequestId = 0L
    private var fastbootDeviceId by mutableStateOf(-1)
    private var fastbootReport by mutableStateOf("")
    private var crashDiagnosticsBusy by mutableStateOf(false)
    private var crashDiagnosticsRequestId = 0L
    private var crashDiagnosticsReport by mutableStateOf("")
    private var crashCollectedAt by mutableStateOf("")
    private var appDiagnosticsBusy by mutableStateOf(false)
    private var appDiagnosticsRequestId = 0L
    private var appDiagnosticsReport by mutableStateOf("")
    private var deviceInfoCollectedAt by mutableStateOf("")
    private var hardwareCollectedAt by mutableStateOf("")
    private var systemCollectedAt by mutableStateOf("")
    private var appsCollectedAt by mutableStateOf("")
    private var includeSystemLogsInExport by mutableStateOf(false)
    private var diagnosticReportPreview by mutableStateOf("")
    private var reportExportStatus by mutableStateOf("")
    private var appDiagnosticsFilter by mutableStateOf(AppDiagnostics.Filter.ALL)
    private var selectedScreen by mutableStateOf(0)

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

                    if (adbTargetDeviceName != null &&
                        usbManager.deviceList.values.none {
                            it.deviceName == adbTargetDeviceName
                        }
                    ) {
                        closeAdbSession("ADB device disconnected.")
                    }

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

        val adbKeyFile = File(filesDir, "adb/adbkey.pem")
        adbKeyFile.parentFile?.mkdirs()

        KadbCert.configure(
            store = OkioFilePrivateKeyStore(
                adbKeyFile.absolutePath.toPath()
            )
        )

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
            val reportSaveLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("text/plain")
            ) { uri ->
                if (uri == null) {
                    reportExportStatus = "Report export cancelled."
                } else {
                    val reportContent = diagnosticReportPreview
                    reportExportStatus = "Saving diagnostic report..."

                    activityScope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val output = contentResolver.openOutputStream(uri)
                                    ?: error("Android could not open the selected destination.")
                                output.bufferedWriter(Charsets.UTF_8).use {
                                    it.write(reportContent)
                                }
                            }
                        }

                        reportExportStatus = result.fold(
                            { "Report saved successfully." },
                            { "Report save failed: ${it.message ?: "Unknown storage error"}" }
                        )
                    }
                }
            }

            MaterialTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedScreen == 0,
                                onClick = { selectedScreen = 0 },
                                icon = { Text("⌂") },
                                label = { Text("Home") }
                            )
                            NavigationBarItem(
                                selected = selectedScreen == 1,
                                onClick = { selectedScreen = 1 },
                                icon = { Text("ADB") },
                                label = { Text("ADB") }
                            )
                            NavigationBarItem(
                                selected = selectedScreen == 2,
                                onClick = { selectedScreen = 2 },
                                icon = { Text("i") },
                                label = { Text("Device") }
                            )
                            NavigationBarItem(
                                selected = selectedScreen == 3,
                                onClick = { selectedScreen = 3 },
                                icon = { Text("CPU") },
                                label = { Text("Hardware") }
                            )
                            NavigationBarItem(
                                selected = selectedScreen == 4,
                                onClick = { selectedScreen = 4 },
                                icon = { Text("LOG") },
                                label = { Text("System") }
                            )
                            NavigationBarItem(
                                selected = selectedScreen == 5,
                                onClick = { selectedScreen = 5 },
                                icon = { Text("APP") },
                                label = { Text("Apps") }
                            )
                        }
                    }
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "POCKET RESCUE",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            when (selectedScreen) {
                                0 -> "USB repair workstation"
                                1 -> "Android Debug Bridge"
                                2 -> "Device information"
                                3 -> "Read-only hardware checks"
                                4 -> "Recent Android warnings and errors"
                                5 -> "Installed applications"
                                else -> "USB repair workstation"
                            },
                            style = MaterialTheme.typography.titleSmall
                        )

                        when (selectedScreen) {
                            0 -> {
                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    item {
                                        Card(modifier = Modifier.fillMaxWidth()) {
                                            Column(
                                                modifier = Modifier.padding(14.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text("USB WORKSTATION", style = MaterialTheme.typography.titleSmall)
                                                Text(status)
                                                Button(onClick = { refreshDevices() }) {
                                                    Text("Refresh USB devices")
                                                }
                                            }
                                        }
                                    }
                                    item {
                                        Card(modifier = Modifier.fillMaxWidth()) {
                                            Column(
                                                modifier = Modifier.padding(14.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    "DIAGNOSTIC REPORTS CENTRE",
                                                    style = MaterialTheme.typography.titleMedium
                                                )
                                                Text(
                                                    "Combine the latest collected device, hardware, system and application results into one report."
                                                )
                                                Text(
                                                    "System logs can contain private information. Include them only after reviewing them."
                                                )
                                                Row(
                                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                                ) {
                                                    Checkbox(
                                                        checked = includeSystemLogsInExport,
                                                        onCheckedChange = {
                                                            includeSystemLogsInExport = it
                                                        }
                                                    )
                                                    Text("Include system logs in exported report")
                                                }
                                                Button(
                                                    enabled = adbConnected && !adbBusy &&
                                                        !deviceInfoBusy && !hardwareDiagnosticsBusy &&
                                                        !systemDiagnosticsBusy && !crashDiagnosticsBusy && !appDiagnosticsBusy,
                                                    onClick = {
                                                        diagnosticReportPreview = DiagnosticReports.build(
                                                            connectionStatus = adbStatus,
                                                            targetDevice = adbDeviceName
                                                                ?: adbTargetDeviceName.orEmpty(),
                                                            deviceReport = adbReport,
                                                            deviceTime = deviceInfoCollectedAt,
                                                            hardwareReport = hardwareDiagnosticsReport,
                                                            hardwareTime = hardwareCollectedAt,
                                                            systemReport = systemDiagnosticsReport,
                                                            systemTime = systemCollectedAt,
                                                            crashReport = crashDiagnosticsReport,
                                                            crashTime = crashCollectedAt,
                                                            appReport = appDiagnosticsReport,
                                                            appTime = appsCollectedAt,
                                                            includeSystemLogs = includeSystemLogsInExport
                                                        )
                                                        reportSaveLauncher.launch(
                                                            "Pocket_Rescue_Report.txt"
                                                        )
                                                    }
                                                ) {
                                                    Text("Export diagnostic report")
                                                }
                                                if (diagnosticReportPreview.isNotBlank()) {
                                                    Text(
                                                        "Report prepared. Choose a destination in the Android Save As screen."
                                                    )
                                                }
                                                if (reportExportStatus.isNotBlank()) {
                                                    Text(
                                                        reportExportStatus,
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    item {
                                        Text(
                                            "Connected USB devices (${usbDevices.size})",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                    }
                                    if (usbDevices.isEmpty()) {
                                        item {
                                            Text("No USB devices detected. Connect a phone through OTG.")
                                        }
                                    } else {
                                        items(items = usbDevices, key = { it.deviceId }) { device ->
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
                                                        "Vendor ID: ${device.vendorId} • Product ID: ${device.productId}"
                                                    )
                                                    Text("Device class: ${hex(device.deviceClass)}")
                                                    Button(onClick = { requestUsbPermission(device) }) {
                                                        Text(
                                                            if (usbPermissions[device.deviceId] == true)
                                                                "USB permission granted"
                                                            else "Request USB permission"
                                                        )
                                                    }
                                                    Button(
                                                        enabled = usbPermissions[device.deviceId] == true,
                                                        onClick = { inspectUsbDevice(device) }
                                                    ) {
                                                        Text("Inspect USB interfaces")
                                                    }
                                                    val adbCompatible = KadbUsb.isAdbDevice(device)
                                                    Button(
                                                        enabled = adbCompatible &&
                                                            usbPermissions[device.deviceId] == true &&
                                                            !adbBusy,
                                                        onClick = { connectAdb(device) }
                                                    ) {
                                                        Text(
                                                            when {
                                                                !adbCompatible -> "ADB interface not detected"
                                                                adbBusy -> "ADB connection in progress"
                                                                adbConnected && adbDeviceName == device.deviceName ->
                                                                    "ADB connected"
                                                                else -> "Connect using ADB"
                                                            }
                                                        )
                                                    }
                                                    if (FastbootDiagnostics.isFastbootDevice(device)) {
                                                        Button(
                                                            enabled = usbPermissions[device.deviceId] == true &&
                                                                !fastbootBusy,
                                                            onClick = { readFastbootInfo(device) }
                                                        ) {
                                                            Text(
                                                                if (fastbootBusy && fastbootDeviceId == device.deviceId)
                                                                    "Reading Fastboot information..."
                                                                else "Read Fastboot information (read-only)"
                                                            )
                                                        }
                                                        if (fastbootDeviceId == device.deviceId &&
                                                            fastbootReport.isNotBlank()
                                                        ) {
                                                            Text(fastbootReport, style = MaterialTheme.typography.bodySmall)
                                                        }
                                                    }
                                                    Text(inspectionReport, style = MaterialTheme.typography.bodySmall)
                                                }
                                            }
                                        }
                                    }
                                    item {
                                        Text(
                                            "More repair tools will be added in dedicated sections. " +
                                                "Fastboot information is read-only. Unlocking and flashing are not available yet.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                            1 -> {
                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    item {
                                        Card(modifier = Modifier.fillMaxWidth()) {
                                            Column(
                                                modifier = Modifier.padding(16.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Text("ADB CONNECTION", style = MaterialTheme.typography.titleMedium)
                                                Text(adbStatus)
                                                if (adbConnected || adbBusy) {
                                                    Button(onClick = { closeAdbSession("ADB session closed.") }) {
                                                        Text(if (adbBusy) "Cancel ADB connection" else "Disconnect ADB")
                                                    }
                                                }
                                                Text(
                                                    "Connect a target phone from Home, grant USB permission, " +
                                                        "then accept its USB debugging authorization prompt."
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            2 -> {
                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    item {
                                        Card(modifier = Modifier.fillMaxWidth()) {
                                            Column(
                                                modifier = Modifier.padding(16.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Text(
                                                    "DEVICE INFORMATION CENTRE",
                                                    style = MaterialTheme.typography.titleMedium
                                                )
                                                Text(
                                                    if (adbConnected)
                                                        "Read-only information reported by the connected Android device."
                                                    else
                                                        "Connect and authorize an Android device with ADB to view its information."
                                                )
                                                Button(
                                                    enabled = adbConnected && !adbBusy &&
                                                        !deviceInfoBusy && !hardwareDiagnosticsBusy &&
                                                        !systemDiagnosticsBusy && !crashDiagnosticsBusy && !appDiagnosticsBusy,
                                                    onClick = { refreshDeviceInformation() }
                                                ) {
                                                    Text(
                                                        if (deviceInfoBusy) "Refreshing device information..."
                                                        else "Refresh device information"
                                                    )
                                                }
                                                if (adbReport.isNotBlank()) {
                                                    Text(adbReport, style = MaterialTheme.typography.bodySmall)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            4 -> {
                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    item {
                                        Card(modifier = Modifier.fillMaxWidth()) {
                                            Column(
                                                modifier = Modifier.padding(16.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Text(
                                                    "SYSTEM DIAGNOSTICS CENTRE",
                                                    style = MaterialTheme.typography.titleMedium
                                                )
                                                Text(
                                                    "Collect a recent, read-only snapshot of Android warnings and errors."
                                                )
                                                Text(
                                                    "Privacy warning: system logs may contain personal information. " +
                                                        "Review the output before sharing it."
                                                )
                                                Button(
                                                    enabled = adbConnected && !adbBusy &&
                                                        !deviceInfoBusy && !hardwareDiagnosticsBusy &&
                                                        !systemDiagnosticsBusy && !crashDiagnosticsBusy && !appDiagnosticsBusy,
                                                    onClick = { refreshSystemDiagnostics() }
                                                ) {
                                                    Text(
                                                        if (systemDiagnosticsBusy)
                                                            "Collecting system logs..."
                                                        else "Collect recent system logs"
                                                    )
                                                }
                                                if (systemDiagnosticsReport.isNotBlank()) {
                                                    Text(
                                                        systemDiagnosticsReport,
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                }
                                                Text(
                                                    "CRASH AND ANR INVESTIGATION",
                                                    style = MaterialTheme.typography.titleMedium
                                                )
                                                Text(
                                                    "Summarize recent app crashes, native crashes, ANRs and " +
                                                        "system restart records. Read-only."
                                                )
                                                Button(
                                                    enabled = adbConnected && !adbBusy &&
                                                        !deviceInfoBusy && !hardwareDiagnosticsBusy &&
                                                        !systemDiagnosticsBusy && !crashDiagnosticsBusy && !appDiagnosticsBusy,
                                                    onClick = { refreshCrashDiagnostics() }
                                                ) {
                                                    Text(
                                                        if (crashDiagnosticsBusy)
                                                            "Investigating..."
                                                        else "Investigate crashes and ANRs"
                                                    )
                                                }
                                                if (crashDiagnosticsReport.isNotBlank()) {
                                                    Text(
                                                        crashDiagnosticsReport,
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            5 -> {
                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    item {
                                        Card(modifier = Modifier.fillMaxWidth()) {
                                            Column(
                                                modifier = Modifier.padding(16.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Text(
                                                    "ANDROID APPLICATION INVENTORY",
                                                    style = MaterialTheme.typography.titleMedium
                                                )

                                                Text(
                                                    "Inspect system and third-party applications installed on the connected Android device."
                                                )

                                                Text(
                                                    "Select an inventory category:"
                                                )

                                                Button(
                                                    enabled = !appDiagnosticsBusy,
                                                    onClick = {
                                                        appDiagnosticsFilter = AppDiagnostics.Filter.ALL
                                                    }
                                                ) {
                                                    Text(if (appDiagnosticsFilter == AppDiagnostics.Filter.ALL) "✓ All Apps" else "All Apps")
                                                }

                                                Button(
                                                    enabled = !appDiagnosticsBusy,
                                                    onClick = {
                                                        appDiagnosticsFilter = AppDiagnostics.Filter.SYSTEM
                                                    }
                                                ) {
                                                    Text(if (appDiagnosticsFilter == AppDiagnostics.Filter.SYSTEM) "✓ System Apps" else "System Apps")
                                                }

                                                Button(
                                                    enabled = !appDiagnosticsBusy,
                                                    onClick = {
                                                        appDiagnosticsFilter = AppDiagnostics.Filter.USER
                                                    }
                                                ) {
                                                    Text(if (appDiagnosticsFilter == AppDiagnostics.Filter.USER) "✓ User Apps" else "User Apps")
                                                }

                                                Button(
                                                    enabled = !appDiagnosticsBusy,
                                                    onClick = {
                                                        appDiagnosticsFilter = AppDiagnostics.Filter.ENABLED
                                                    }
                                                ) {
                                                    Text(if (appDiagnosticsFilter == AppDiagnostics.Filter.ENABLED) "✓ Enabled Apps" else "Enabled Apps")
                                                }

                                                Button(
                                                    enabled = !appDiagnosticsBusy,
                                                    onClick = {
                                                        appDiagnosticsFilter = AppDiagnostics.Filter.DISABLED
                                                    }
                                                ) {
                                                    Text(if (appDiagnosticsFilter == AppDiagnostics.Filter.DISABLED) "✓ Disabled Apps" else "Disabled Apps")
                                                }

                                                Text(
                                                    "Selected category: ${appDiagnosticsFilter.title}"
                                                )

                                                Text(
                                                    "APK installation paths are displayed where Android makes them available. Private application data is not accessed."
                                                )

                                                Button(
                                                    enabled = adbConnected && !adbBusy &&
                                                        !deviceInfoBusy && !hardwareDiagnosticsBusy &&
                                                        !systemDiagnosticsBusy && !crashDiagnosticsBusy && !appDiagnosticsBusy,
                                                    onClick = { refreshAppDiagnostics() }
                                                ) {
                                                    Text(
                                                        if (appDiagnosticsBusy)
                                                            "Scanning applications..."
                                                        else "Scan selected category"
                                                    )
                                                }

                                                if (appDiagnosticsReport.isNotBlank()) {
                                                    Text(
                                                        appDiagnosticsReport,
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            3 -> {
                                LazyColumn(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    item {
                                        Card(modifier = Modifier.fillMaxWidth()) {
                                            Column(
                                                modifier = Modifier.padding(16.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Text(
                                                    "HARDWARE DIAGNOSTICS CENTRE",
                                                    style = MaterialTheme.typography.titleMedium
                                                )
                                                Text(
                                                    if (adbConnected)
                                                        "Read-only battery, memory, storage and CPU checks from the connected Android device."
                                                    else
                                                        "Connect and authorize an Android device with ADB to run hardware diagnostics."
                                                )
                                                Button(
                                                    enabled = adbConnected && !adbBusy &&
                                                        !deviceInfoBusy && !hardwareDiagnosticsBusy &&
                                                        !systemDiagnosticsBusy && !crashDiagnosticsBusy && !appDiagnosticsBusy,
                                                    onClick = { refreshHardwareDiagnostics() }
                                                ) {
                                                    Text(
                                                        if (hardwareDiagnosticsBusy)
                                                            "Running hardware diagnostics..."
                                                        else "Run hardware diagnostics"
                                                    )
                                                }
                                                if (hardwareDiagnosticsReport.isNotBlank()) {
                                                    Text(
                                                        hardwareDiagnosticsReport,
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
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
        if (devices.none { it.deviceId == fastbootDeviceId }) {
            fastbootRequestId++
            fastbootBusy = false
            fastbootReport = ""
            fastbootDeviceId = -1
        }

        if (devices.isNotEmpty() && inspectionReport == "Device disconnected.") {
            inspectionReport = "Device detected. You can inspect its USB interfaces."
        }
    }

    private fun readFastbootInfo(device: UsbDevice) {
        if (fastbootBusy) return
        if (!usbManager.hasPermission(device)) {
            status = "Grant USB permission before reading Fastboot information."
            return
        }
        if (adbConnected && adbDeviceName == device.deviceName) {
            fastbootReport = "This device is connected using ADB. Disconnect ADB first."
            fastbootDeviceId = device.deviceId
            return
        }

        val requestId = ++fastbootRequestId
        fastbootBusy = true
        fastbootDeviceId = device.deviceId
        fastbootReport = ""

        activityScope.launch {
            try {
                val report = withContext(Dispatchers.IO) {
                    FastbootDiagnostics.collect(usbManager, device)
                }
                if (fastbootRequestId == requestId) {
                    fastbootReport = report
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (fastbootRequestId == requestId) {
                    fastbootReport =
                        "Fastboot read failed: ${e.message ?: "The device may have been unplugged."}"
                }
            } finally {
                if (fastbootRequestId == requestId) {
                    fastbootBusy = false
                }
            }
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

    private fun connectAdb(device: UsbDevice) {
        if (!usbManager.hasPermission(device)) {
            adbStatus = "Grant USB permission before connecting with ADB."
            return
        }

        if (!KadbUsb.isAdbDevice(device)) {
            adbStatus = "This USB device does not expose a standard ADB interface."
            return
        }

        if (adbBusy) return

        adbAttemptId++
        val attempt = adbAttemptId
        val oldClient = adbClient

        adbClient = null
        adbDeviceName = null
        adbTargetDeviceName = device.deviceName
        adbConnected = false
        adbBusy = true
        adbReport = ""
        deviceInfoCollectedAt = ""
        hardwareDiagnosticsReport = ""
        hardwareCollectedAt = ""
        systemDiagnosticsReport = ""
        systemCollectedAt = ""
        crashDiagnosticsReport = ""
        crashCollectedAt = ""
        appDiagnosticsReport = ""
        appsCollectedAt = ""
        diagnosticReportPreview = ""
        reportExportStatus = ""
        deviceInfoRequestId++
        deviceInfoBusy = false
        hardwareDiagnosticsRequestId++
        hardwareDiagnosticsBusy = false
        hardwareDiagnosticsReport = ""
        appDiagnosticsRequestId++
        appDiagnosticsBusy = false
        appDiagnosticsReport = ""
        adbStatus = "Preparing ADB connection."

        activityScope.launch {
            var client: Kadb? = null
            var timeoutJob: kotlinx.coroutines.Job? = null

            try {
                // Serialize transport shutdown and creation. Never overlap USB clients.
                adbTransportMutex.withLock {
                    if (oldClient != null) {
                        withContext(Dispatchers.IO) {
                            closeAdbClientOnce(oldClient)
                        }
                    }

                    if (attempt != adbAttemptId) return@withLock

                    val stillConnected = usbManager.deviceList.values.any {
                        it.deviceName == device.deviceName
                    }
                    if (!stillConnected || !usbManager.hasPermission(device)) {
                        throw IllegalStateException(
                            "USB device disconnected or permission is no longer available."
                        )
                    }

                    // KadbUsb.create opens the USB transport; keep this blocking
                    // operation off the Android main thread.
                    val createdClient = withContext(Dispatchers.IO + NonCancellable) {
                        // Keep creation and registry hand-off in one non-cancellable
                        // IO section: cancellation must not discard a newly opened
                        // USB client before teardown can claim or close it.
                        val newClient = KadbUsb.create(this@MainActivity, device)
                        val registered = synchronized(adbClientCloseLock) {
                            if (activityDestroyed) {
                                false
                            } else {
                                adbManagedClients.add(newClient)
                                true
                            }
                        }

                        if (registered) {
                            newClient
                        } else {
                            runCatching { newClient.close() }
                            null
                        }
                    }

                    // Teardown won the race while USB creation was in progress.
                    if (createdClient == null) return@withLock

                    if (attempt != adbAttemptId) {
                        withContext(Dispatchers.IO) {
                            runCatching { closeAdbClientOnce(createdClient) }
                        }
                        return@withLock
                    }

                    client = createdClient
                    adbClient = createdClient
                    adbDeviceName = device.deviceName
                }

                if (attempt != adbAttemptId) return@launch

                val activeClient = client
                    ?: throw IllegalStateException("ADB connection was cancelled before startup.")

                adbStatus =
                    "Connecting. Accept the USB debugging authorization prompt on the target phone."

                // This 45-second limit covers authorization and the device report.
                timeoutJob = activityScope.launch {
                    delay(45_000)

                    if (attempt == adbAttemptId &&
                        adbClient === activeClient &&
                        adbBusy
                    ) {
                        adbAttemptId++
                        val timedOutAttempt = adbAttemptId
                        adbBusy = true
                        adbStatus = "ADB connection/report timed out. Closing USB session."

                        adbTransportMutex.withLock {
                            withContext(Dispatchers.IO) {
                                runCatching { closeAdbClientOnce(activeClient) }
                            }
                        }

                        if (adbAttemptId == timedOutAttempt &&
                            adbClient === activeClient
                        ) {
                            adbClient = null
                            adbDeviceName = null
                            adbTargetDeviceName = null
                            adbConnected = false
                            adbBusy = false
                            adbReport = ""
                            adbStatus =
                                "ADB timed out. Reconnect and accept the USB debugging authorization prompt."
                        }
                    }
                }

                val report = withContext(Dispatchers.IO) {
                    buildString {
                        appendLine("READ-ONLY ANDROID DEVICE INFORMATION")
                        appendLine()

                        for (field in DEVICE_INFO_FIELDS) {
                            val value = activeClient.shell(
                                "getprop ${field.property}"
                            ).output.trim()
                            appendLine(
                                "${field.label}: ${value.ifBlank { "Not reported" }}"
                            )
                        }
                    }
                }

                if (attempt == adbAttemptId && adbClient === activeClient) {
                    adbConnected = true
                    adbBusy = false
                    adbReport = report
                    deviceInfoCollectedAt = DiagnosticReports.timestamp()
                    adbStatus = "ADB authenticated. Device information retrieved."
                }
            } catch (e: Exception) {
                val failedClient = client

                if (attempt == adbAttemptId) {
                    if (failedClient != null) {
                        adbTransportMutex.withLock {
                            withContext(Dispatchers.IO) {
                                runCatching { closeAdbClientOnce(failedClient) }
                            }
                        }
                    }

                    if (attempt == adbAttemptId) {
                        if (adbClient === failedClient) adbClient = null
                        adbDeviceName = null
                        adbTargetDeviceName = null
                        adbConnected = false
                        adbBusy = false
                        adbReport = ""
                        adbStatus =
                            "ADB connection failed or was not authorized: " +
                                (e.message ?: "Unknown error")
                    }
                } else if (failedClient != null && adbClient !== failedClient) {
                    // A newer attempt owns the UI; ensure this stale client is closed.
                    adbTransportMutex.withLock {
                        withContext(Dispatchers.IO) {
                            runCatching { closeAdbClientOnce(failedClient) }
                        }
                    }
                }
            } finally {
                timeoutJob?.cancel()
                if (attempt == adbAttemptId && !adbConnected) {
                    adbBusy = false
                }
            }
        }
    }

    private fun refreshDeviceInformation() {
        val activeClient = adbClient
        if (activeClient == null || !adbConnected) {
            adbStatus = "Connect and authorize an Android device before refreshing its information."
            return
        }
        if (deviceInfoBusy || hardwareDiagnosticsBusy || systemDiagnosticsBusy || crashDiagnosticsBusy || appDiagnosticsBusy) return

        val requestId = ++deviceInfoRequestId
        deviceInfoBusy = true
        activityScope.launch {
            try {
                val report = withContext(Dispatchers.IO) {
                    buildString {
                        appendLine("READ-ONLY ANDROID DEVICE INFORMATION")
                        appendLine()

                        for (field in DEVICE_INFO_FIELDS) {
                            val value = activeClient.shell(
                                "getprop ${field.property}"
                            ).output.trim()
                            appendLine(
                                "${field.label}: ${value.ifBlank { "Not reported" }}"
                            )
                        }
                    }
                }

                if (deviceInfoRequestId == requestId && adbClient === activeClient && adbConnected) {
                    adbReport = report
                    deviceInfoCollectedAt = DiagnosticReports.timestamp()
                    adbStatus = "Device information refreshed successfully."
                }
            } catch (e: Exception) {
                if (deviceInfoRequestId == requestId && adbClient === activeClient) {
                    adbReport = "Device information refresh failed: " +
                        (e.message ?: "Unknown error")
                }
            } finally {
                if (deviceInfoRequestId == requestId) {
                    deviceInfoBusy = false
                }
            }
        }
    }

    private fun refreshHardwareDiagnostics() {
        val activeClient = adbClient
        if (activeClient == null || !adbConnected) {
            adbStatus = "Connect and authorize an Android device before running hardware diagnostics."
            return
        }
        if (deviceInfoBusy || hardwareDiagnosticsBusy || systemDiagnosticsBusy || crashDiagnosticsBusy || appDiagnosticsBusy) return

        val requestId = ++hardwareDiagnosticsRequestId
        hardwareDiagnosticsBusy = true

        activityScope.launch {
            try {
                val report = withContext(Dispatchers.IO) {
                    val outputs = linkedMapOf<String, String>()

                    for (field in HARDWARE_DIAGNOSTIC_COMMANDS) {
                        outputs[field.label] = try {
                            activeClient.shell(field.command).output.trim()
                                .ifBlank { "Not reported by this device." }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            "Unavailable: ${e.message ?: "Command not supported or access restricted."}"
                        }
                    }

                    formatHardwareDiagnostics(outputs)
                }

                if (hardwareDiagnosticsRequestId == requestId &&
                    adbClient === activeClient &&
                    adbConnected
                ) {
                    hardwareDiagnosticsReport = report
                    hardwareCollectedAt = DiagnosticReports.timestamp()
                    adbStatus = "Hardware diagnostics completed. All checks were read-only."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (hardwareDiagnosticsRequestId == requestId &&
                    adbClient === activeClient
                ) {
                    hardwareDiagnosticsReport =
                        "Hardware diagnostics failed: ${e.message ?: "Unknown error"}"
                }
            } finally {
                if (hardwareDiagnosticsRequestId == requestId) {
                    hardwareDiagnosticsBusy = false
                }
            }
        }
    }

    private fun refreshSystemDiagnostics() {
        val activeClient = adbClient
        if (activeClient == null || !adbConnected) {
            adbStatus = "Connect and authorize an Android device before collecting system logs."
            return
        }
        if (deviceInfoBusy || hardwareDiagnosticsBusy || systemDiagnosticsBusy || crashDiagnosticsBusy || appDiagnosticsBusy) return

        val requestId = ++systemDiagnosticsRequestId
        systemDiagnosticsBusy = true

        activityScope.launch {
            try {
                val report = withContext(Dispatchers.IO) {
                    val output = activeClient.shell(SYSTEM_DIAGNOSTICS_COMMAND).output
                    formatSystemDiagnostics(output)
                }

                if (systemDiagnosticsRequestId == requestId &&
                    adbClient === activeClient &&
                    adbConnected
                ) {
                    systemDiagnosticsReport = report
                    systemCollectedAt = DiagnosticReports.timestamp()
                    adbStatus = "System log snapshot collected. No device settings were changed."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (systemDiagnosticsRequestId == requestId &&
                    adbClient === activeClient
                ) {
                    systemDiagnosticsReport =
                        "System log collection failed: ${e.message ?: "Access may be restricted."}"
                }
            } finally {
                if (systemDiagnosticsRequestId == requestId) {
                    systemDiagnosticsBusy = false
                }
            }
        }
    }

    private fun refreshCrashDiagnostics() {
        val activeClient = adbClient
        if (activeClient == null || !adbConnected) {
            adbStatus = "Connect and authorize an Android device before investigating crashes."
            return
        }
        if (deviceInfoBusy || hardwareDiagnosticsBusy || systemDiagnosticsBusy || crashDiagnosticsBusy || appDiagnosticsBusy) return

        val requestId = ++crashDiagnosticsRequestId
        crashDiagnosticsBusy = true

        activityScope.launch {
            try {
                val report = withContext(Dispatchers.IO) {
                    val log = activeClient.shell(CrashDiagnostics.LOG_COMMAND).output
                    val dropbox = runCatching {
                        activeClient.shell(CrashDiagnostics.DROPBOX_COMMAND).output
                    }.getOrDefault("")
                    val details = StringBuilder()
                    CrashDiagnostics.DROPBOX_DETAIL_TAGS.split(" ").forEach { tag ->
                        val out = runCatching {
                            activeClient.shell("dumpsys dropbox --print $tag").output
                        }.getOrDefault("")
                        details.appendLine(out.takeLast(60000))
                    }
                    CrashDiagnostics.format(log, dropbox, details.toString())
                }

                if (crashDiagnosticsRequestId == requestId &&
                    adbClient === activeClient &&
                    adbConnected
                ) {
                    crashDiagnosticsReport = report
                    crashCollectedAt = DiagnosticReports.timestamp()
                    adbStatus = "Crash and ANR investigation complete. No device settings were changed."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (crashDiagnosticsRequestId == requestId &&
                    adbClient === activeClient
                ) {
                    crashDiagnosticsReport =
                        "Crash investigation failed: ${e.message ?: "Access may be restricted."}"
                }
            } finally {
                if (crashDiagnosticsRequestId == requestId) {
                    crashDiagnosticsBusy = false
                }
            }
        }
    }

    private fun refreshAppDiagnostics() {
        val activeClient = adbClient
        if (activeClient == null || !adbConnected) {
            adbStatus = "Connect and authorize an Android device before scanning installed apps."
            return
        }

        if (adbBusy || deviceInfoBusy || hardwareDiagnosticsBusy ||
            systemDiagnosticsBusy || crashDiagnosticsBusy || appDiagnosticsBusy
        ) return

        val filter = appDiagnosticsFilter
        val requestId = ++appDiagnosticsRequestId
        appDiagnosticsBusy = true
        appDiagnosticsReport = ""

        activityScope.launch {
            try {
                val report = withContext(Dispatchers.IO) {
                    val output = activeClient.shell(filter.command).output
                    AppDiagnostics.format(output, filter)
                }

                if (appDiagnosticsRequestId == requestId &&
                    adbClient === activeClient &&
                    adbConnected
                ) {
                    appDiagnosticsReport = report
                    appsCollectedAt = DiagnosticReports.timestamp()
                    adbStatus = "Application inventory collected. No apps were changed."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (appDiagnosticsRequestId == requestId &&
                    adbClient === activeClient
                ) {
                    appDiagnosticsReport =
                        "App inventory failed: ${e.message ?: "Package access may be restricted."}"
                }
            } finally {
                if (appDiagnosticsRequestId == requestId) {
                    appDiagnosticsBusy = false
                }
            }
        }
    }

    /** Close a client once, even if timeout, disconnect and teardown race. */
    private fun closeAdbClientOnce(client: Kadb) {
        // Claim ownership under the lock, but never perform blocking USB I/O
        // while holding a monitor. This keeps Activity teardown responsive.
        val shouldClose = synchronized(adbClientCloseLock) {
            adbManagedClients.remove(client)
        }

        if (shouldClose) {
            client.close()
        }
    }

    private fun closeAdbSession(message: String) {
        adbAttemptId++
        val closingAttempt = adbAttemptId
        val oldClient = adbClient

        adbClient = null
        adbDeviceName = null
        adbTargetDeviceName = null
        adbConnected = false
        adbReport = ""
        deviceInfoCollectedAt = ""
        hardwareCollectedAt = ""
        systemCollectedAt = ""
        appsCollectedAt = ""
        diagnosticReportPreview = ""
        reportExportStatus = ""
        adbBusy = oldClient != null
        deviceInfoRequestId++
        deviceInfoBusy = false
        hardwareDiagnosticsRequestId++
        hardwareDiagnosticsBusy = false
        hardwareDiagnosticsReport = ""
        systemDiagnosticsRequestId++
        systemDiagnosticsBusy = false
        systemDiagnosticsReport = ""
        crashDiagnosticsRequestId++
        crashDiagnosticsBusy = false
        crashDiagnosticsReport = ""
        crashCollectedAt = ""
        appDiagnosticsRequestId++
        appDiagnosticsBusy = false
        appDiagnosticsReport = ""
        adbStatus = message

        if (oldClient != null) {
            activityScope.launch {
                adbTransportMutex.withLock {
                    withContext(Dispatchers.IO) {
                        runCatching { closeAdbClientOnce(oldClient) }
                    }
                }

                if (adbAttemptId == closingAttempt) {
                    adbBusy = false
                }
            }
        }
    }

    private fun hex(value: Int): String =
        "0x" + value.toString(16).uppercase().padStart(2, '0')

    override fun onDestroy() {
        adbAttemptId++
        runCatching { unregisterReceiver(usbReceiver) }
        // Claim all clients that have not already entered their close path.
        // USB close may block while interrupting a pending read, so never do it
        // on Android's main thread during Activity destruction.
        val clientsToClose = synchronized(adbClientCloseLock) {
            activityDestroyed = true
            adbManagedClients.toList().also { adbManagedClients.clear() }
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            clientsToClose.forEach { client ->
                runCatching { client.close() }
            }
        }
        adbClient = null
        adbDeviceName = null
        adbTargetDeviceName = null
        adbConnected = false
        adbBusy = false
        activityScope.cancel()
        super.onDestroy()
    }
}
