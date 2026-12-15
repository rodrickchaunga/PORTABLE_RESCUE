package com.portablerescue.android

/**
 * Fixed, read-only command for collecting a small recent warning/error log snapshot.
 * Log output can contain private information; it is displayed locally and is not exported.
 */
internal const val SYSTEM_DIAGNOSTICS_COMMAND =
    "logcat -d -t 200 -v threadtime '*:W'"

private val NOISE_MARKERS = listOf(
    "avc:",                              // SELinux audit messages
    "Access denied finding property",    // restricted property reads
    "AbstractCursor.close",              // unclosed cursor warnings
    "Athena"                             // vendor debug banner
)

internal fun formatSystemDiagnostics(rawOutput: String): String = buildString {
    appendLine("RECENT ANDROID WARNINGS AND ERRORS")
    appendLine()
    val allLines = rawOutput.trim().lines()
    val kept = allLines.filterNot { line -> NOISE_MARKERS.any { line.contains(it) } }
    val hidden = allLines.size - kept.size
    val output = kept.joinToString("\n").trim()
    if (hidden > 0) {
        appendLine("Hidden $hidden routine lines (SELinux audits, property denials, vendor debug messages).")
        appendLine()
    }
    if (output.isBlank()) {
        appendLine("No warning or error entries were returned.")
        appendLine("The device may restrict log access, or no matching entries may be available.")
    } else {
        val limit = 24000
        if (output.length > limit) {
            appendLine("Showing the most recent portion of the collected log.")
            appendLine()
            appendLine(output.takeLast(limit))
        } else {
            appendLine(output)
        }
    }
    appendLine()
    appendLine("Read-only snapshot. Log access varies by Android version and manufacturer.")
}
