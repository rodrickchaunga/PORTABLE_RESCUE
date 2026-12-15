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

private val STACK_LINE = Regex(
    """^\d\d-\d\d \d\d:\d\d:\d\d\.\d+\s+\d+\s+\d+\s+[VDIWEF]\s+.+?:\s+(at\s+\S+\(|\.\.\. \d+ more)"""
)

internal fun formatSystemDiagnostics(rawOutput: String): String = buildString {
    appendLine("RECENT ANDROID WARNINGS AND ERRORS")
    appendLine()
    val allLines = rawOutput.trim().lines()
    val kept = allLines.filterNot { line -> NOISE_MARKERS.any { line.contains(it) } }
    val hidden = allLines.size - kept.size
    var collapsed = 0
    var run = 0
    val compact = mutableListOf<String>()
    for (line in kept) {
        if (STACK_LINE.containsMatchIn(line)) {
            run++
            collapsed++
        } else {
            if (run > 0) {
                compact += "    ... $run stack lines hidden"
                run = 0
            }
            compact += line
        }
    }
    if (run > 0) compact += "    ... $run stack lines hidden"
    val output = compact.joinToString("\n").trim()
    if (hidden > 0) {
        appendLine("Hidden $hidden routine lines (SELinux audits, property denials, vendor debug messages).")
    }
    if (collapsed > 0) {
        appendLine("Collapsed $collapsed stack-trace lines. Only the first line of each error is shown.")
    }
    if (hidden > 0 || collapsed > 0) appendLine()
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
