package com.portablerescue.android

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Combines existing read-only diagnostic results.
 * Does not execute ADB commands or modify the connected device.
 */
internal object DiagnosticReports {

    private val dateFormatter = DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm:ss z")
        .withZone(ZoneId.systemDefault())

    fun timestamp(): String =
        dateFormatter.format(Instant.now())

    fun build(
        connectionStatus: String,
        targetDevice: String,
        deviceReport: String,
        deviceTime: String,
        hardwareReport: String,
        hardwareTime: String,
        systemReport: String,
        systemTime: String,
        crashReport: String = "",
        crashTime: String = "",
        appReport: String,
        appTime: String,
        includeSystemLogs: Boolean
    ): String = buildString {

        appendLine("POCKET RESCUE")
        appendLine("DIAGNOSTIC REPORT")
        appendLine("Generated: ${timestamp()}")
        appendLine()
        appendLine("IMPORTANT")
        appendLine("This report contains read-only diagnostic information.")
        appendLine("It does not certify that the device is fault-free.")
        appendLine()

        appendLine("CONNECTION")
        appendLine("Status: $connectionStatus")
        val model = deviceReport.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("Model:") }
            ?.removePrefix("Model:")?.trim().orEmpty()
        val targetLabel = when {
            model.isNotBlank() && targetDevice.isNotBlank() -> "$model (USB $targetDevice)"
            model.isNotBlank() -> model
            targetDevice.isNotBlank() -> targetDevice
            else -> "Not identified"
        }
        appendLine("Target: $targetLabel")
        appendLine()

        section("DEVICE INFORMATION", deviceReport, deviceTime)
        section("HARDWARE DIAGNOSTICS", hardwareReport, hardwareTime)

        if (includeSystemLogs) {
            section("SYSTEM WARNINGS AND ERRORS", systemReport, systemTime)
            section("CRASH AND ANR INVESTIGATION", crashReport, crashTime)
        } else {
            appendLine("SYSTEM LOGS")
            appendLine("Not included. System logs may contain private information.")
            appendLine()
        }

        section("APPLICATION INVENTORY", appReport, appTime)

        appendLine("END OF REPORT")
    }

    private fun StringBuilder.section(
        title: String,
        report: String,
        collectedAt: String
    ) {
        appendLine(title)
        appendLine("Collected: ${collectedAt.ifBlank { "Not collected" }}")
        appendLine()

        if (report.isBlank()) {
            appendLine("No report available. Run this diagnostic from its section first.")
        } else {
            appendLine(report.trim())
        }

        appendLine()
    }
}
