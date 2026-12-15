package com.portablerescue.android

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager

/**
 * Read-only Fastboot identification.
 *
 * Detects a phone that is in Fastboot mode (USB interface class 0xFF, subclass 0x42,
 * protocol 0x03) and reads its identity with `getvar` queries only.
 *
 * Safety: [send] refuses every command that is not on the fixed read-only allowlist,
 * so this module cannot unlock, flash, erase or reboot a device.
 */
internal object FastbootDiagnostics {

    private const val FASTBOOT_CLASS = 0xFF
    private const val FASTBOOT_SUBCLASS = 0x42
    private const val FASTBOOT_PROTOCOL = 0x03
    private const val TIMEOUT_MS = 3000
    private const val MAX_ALL_LINES = 150
    private const val MAX_REPLY_LOOPS = 2000

    /** Variable name to label. Serial numbers are deliberately not queried. */
    private val VARIABLES = listOf(
        "product" to "Product",
        "variant" to "Variant",
        "version-bootloader" to "Bootloader version",
        "version-baseband" to "Baseband version",
        "secure" to "Secure boot",
        "unlocked" to "Bootloader unlocked",
        "current-slot" to "Current slot",
        "slot-count" to "Slot count",
        "max-download-size" to "Max download size",
        "is-userspace" to "Userspace Fastboot (fastbootd)",
        "battery-voltage" to "Battery voltage",
        "battery-soc-ok" to "Battery level OK for flashing"
    )

    private val ALLOWED_COMMANDS: Set<String> =
        VARIABLES.map { "getvar:${it.first}" }.toSet() + "getvar:all"

    private val PRIVATE_MARKERS = listOf("serial", "imei", "meid", "cid")

    fun findInterface(device: UsbDevice): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == FASTBOOT_CLASS &&
                intf.interfaceSubclass == FASTBOOT_SUBCLASS &&
                intf.interfaceProtocol == FASTBOOT_PROTOCOL
            ) {
                return intf
            }
        }
        return null
    }

    fun isFastbootDevice(device: UsbDevice): Boolean = findInterface(device) != null

    private class Reply(val status: String, val text: String, val info: List<String>)

    private fun send(
        connection: UsbDeviceConnection,
        outEndpoint: UsbEndpoint,
        inEndpoint: UsbEndpoint,
        command: String
    ): Reply {
        require(command in ALLOWED_COMMANDS) { "Command is not on the read-only allowlist." }

        val data = command.toByteArray(Charsets.US_ASCII)
        val sent = connection.bulkTransfer(outEndpoint, data, data.size, TIMEOUT_MS)
        if (sent < 0) return Reply("ERROR", "Could not send the query.", emptyList())

        val info = mutableListOf<String>()
        val buffer = ByteArray(256)
        var loops = 0
        while (loops++ < MAX_REPLY_LOOPS) {
            val n = connection.bulkTransfer(inEndpoint, buffer, buffer.size, TIMEOUT_MS)
            if (n < 4) return Reply("ERROR", "No reply from the device (timeout).", info)
            val text = String(buffer, 0, n, Charsets.UTF_8)
            val tag = text.substring(0, 4)
            val body = text.substring(4).trim()
            when (tag) {
                "INFO" -> if (info.size < MAX_ALL_LINES) info += body
                "OKAY" -> return Reply("OKAY", body, info)
                "FAIL" -> return Reply("FAIL", body, info)
                else -> return Reply("ERROR", "Unexpected reply type: $tag", info)
            }
        }
        return Reply("ERROR", "Too many reply lines.", info)
    }

    /** Blocking. Call from a background thread. */
    fun collect(usbManager: UsbManager, device: UsbDevice): String {
        val intf = findInterface(device)
            ?: return "No Fastboot interface was found on this USB device."

        var inEndpoint: UsbEndpoint? = null
        var outEndpoint: UsbEndpoint? = null
        for (i in 0 until intf.endpointCount) {
            val ep = intf.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN) inEndpoint = ep else outEndpoint = ep
            }
        }
        if (inEndpoint == null || outEndpoint == null) {
            return "The Fastboot interface does not expose the expected bulk endpoints."
        }

        val connection = usbManager.openDevice(device)
            ?: return "Could not open the USB device. Check USB permission."

        try {
            if (!connection.claimInterface(intf, true)) {
                return "Could not claim the Fastboot interface. Another app may be using it."
            }
            try {
                return buildReport(connection, outEndpoint, inEndpoint)
            } finally {
                connection.releaseInterface(intf)
            }
        } finally {
            connection.close()
        }
    }

    private fun buildReport(
        connection: UsbDeviceConnection,
        outEndpoint: UsbEndpoint,
        inEndpoint: UsbEndpoint
    ): String = buildString {
        appendLine("FASTBOOT INFORMATION")
        appendLine()

        val values = mutableMapOf<String, String>()
        var answered = 0
        for ((name, label) in VARIABLES) {
            val reply = send(connection, outEndpoint, inEndpoint, "getvar:$name")
            when (reply.status) {
                "OKAY" -> {
                    answered++
                    values[name] = reply.text
                    appendLine("$label: ${reply.text.ifBlank { "(empty)" }}")
                }
                "FAIL" -> appendLine("$label: not reported")
                else -> {
                    appendLine("$label: ${reply.text}")
                    if (answered == 0) {
                        appendLine()
                        appendLine("The device did not answer. Unplug it, put it back in Fastboot mode and try again.")
                        return@buildString
                    }
                }
            }
        }

        appendLine()
        when (values["unlocked"]?.lowercase()) {
            "yes", "true" -> appendLine("Bootloader state: reported UNLOCKED.")
            "no", "false" -> appendLine(
                "Bootloader state: reported LOCKED. Unlocking erases all data and must use " +
                    "the manufacturer's approved method."
            )
            else -> appendLine("Bootloader state: not reported by this device.")
        }
        appendLine()

        val all = send(connection, outEndpoint, inEndpoint, "getvar:all")
        if (all.info.isNotEmpty()) {
            appendLine("ALL REPORTED VARIABLES")
            var hidden = 0
            all.info.forEach { line ->
                if (PRIVATE_MARKERS.any { line.contains(it, ignoreCase = true) }) {
                    hidden++
                } else {
                    appendLine("  $line")
                }
            }
            if (hidden > 0) appendLine("  ($hidden identifier lines hidden for privacy)")
            appendLine()
        }

        appendLine("Read-only. No unlock, flash, erase or reboot command was sent.")
        appendLine("Fastboot behaviour varies by manufacturer. Unisoc phones often use a")
        appendLine("separate download mode that this feature does not cover.")
    }
}
