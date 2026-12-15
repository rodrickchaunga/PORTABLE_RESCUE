package com.portablerescue.android

/**
 * Read-only crash and ANR investigation.
 *
 * Runs two fixed, read-only commands and turns the output into a summary:
 *  - recent error-level log entries from the crash, system and main buffers
 *  - the Android DropBox entry list, which records crashes, ANRs, tombstones,
 *    watchdog events and boot/restart events
 *
 * Nothing on the target device is modified. Log content may be private.
 */
internal object CrashDiagnostics {

    const val LOG_COMMAND = "logcat -d -b crash,system,main -t 4000 -v threadtime '*:E'"
    const val DROPBOX_COMMAND = "dumpsys dropbox"

    enum class Kind(val title: String) {
        JAVA_CRASH("Java/Kotlin crash"),
        NATIVE_CRASH("Native crash"),
        ANR("App not responding (ANR)")
    }

    data class Event(
        val kind: Kind,
        val time: String,
        val process: String,
        val detail: String
    )

    private val logLine = Regex(
        """^(\d\d-\d\d \d\d:\d\d:\d\d\.\d+)\s+(\d+)\s+(\d+)\s+([VDIWEF])\s+(.+?)\s*:\s?(.*)$"""
    )
    private val processPid = Regex("""^Process:\s*([^,\s]+)""")
    private val nativeProc = Regex("""pid\s+\d+\s+\(([^)]*)\)""")
    private val nativeSignal = Regex("""\((SIG[A-Z0-9]+)\)""")
    private val dropboxEntry = Regex("""^(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d)\s+(\S+)\s+\(""")

    private class Open(val kind: Kind, val time: String, val pid: String, val tag: String) {
        var process = ""
        var detail = ""
        var reason = ""
        var lines = 0
    }

    fun parseEvents(rawLog: String): List<Event> {
        val events = mutableListOf<Event>()
        var open: Open? = null

        fun close() {
            val o = open ?: return
            val detail = when (o.kind) {
                Kind.ANR -> o.reason.ifBlank { o.detail }
                else -> o.detail
            }
            events += Event(o.kind, o.time, o.process.ifBlank { "unknown process" }, detail.ifBlank { "No detail logged" })
            open = null
        }

        rawLog.lineSequence().forEach { line ->
            val m = logLine.matchEntire(line.trimEnd()) ?: return@forEach
            val time = m.groupValues[1]
            val pid = m.groupValues[2]
            val tag = m.groupValues[5].trim()
            val msg = m.groupValues[6].trim()

            val current = open
            if (current != null) {
                val sameSource = current.tag == tag && (tag == "ActivityManager" || current.pid == pid)
                if (!sameSource || current.lines > 40) {
                    close()
                } else {
                    current.lines++
                    when (current.kind) {
                        Kind.JAVA_CRASH -> {
                            val p = processPid.find(msg)
                            if (p != null) {
                                current.process = p.groupValues[1]
                            } else if (current.detail.isBlank() && msg.isNotBlank() && !msg.startsWith("at ")) {
                                current.detail = msg.take(160)
                            }
                        }
                        Kind.ANR -> {
                            if (msg.startsWith("Reason:")) {
                                current.reason = msg.removePrefix("Reason:").trim().take(160)
                            }
                        }
                        Kind.NATIVE_CRASH -> Unit
                    }
                    return@forEach
                }
            }

            when {
                tag == "AndroidRuntime" && msg.startsWith("FATAL EXCEPTION") -> {
                    open = Open(Kind.JAVA_CRASH, time, pid, tag)
                }
                tag == "ActivityManager" && msg.startsWith("ANR in ") -> {
                    val o = Open(Kind.ANR, time, pid, tag)
                    o.process = msg.removePrefix("ANR in ").substringBefore(" ").substringBefore("(").trim()
                    open = o
                }
                msg.contains("Fatal signal") -> {
                    val o = Open(Kind.NATIVE_CRASH, time, pid, tag)
                    o.process = nativeProc.find(msg)?.groupValues?.get(1).orEmpty()
                    o.detail = nativeSignal.find(msg)?.groupValues?.get(1) ?: msg.take(120)
                    open = o
                }
            }
        }
        close()
        return events
    }

    fun parseDropbox(raw: String): Map<String, Int> {
        val counts = linkedMapOf<String, Int>()
        raw.lineSequence().forEach { line ->
            val m = dropboxEntry.find(line.trim()) ?: return@forEach
            val tag = m.groupValues[2]
            counts[tag] = (counts[tag] ?: 0) + 1
        }
        return counts.toList().sortedByDescending { it.second }.toMap(linkedMapOf())
    }

    private fun hint(tag: String): String? = when {
        tag == "system_server_watchdog" -> "System server hung and was restarted by the watchdog. Can cause soft reboots."
        tag == "system_server_crash" -> "Core Android system process crashed. Can cause restarts or bootloops."
        tag == "SYSTEM_TOMBSTONE" -> "Native crash dump recorded."
        tag == "SYSTEM_RESTART" -> "Android system restarted."
        tag == "SYSTEM_BOOT" -> "Device boot recorded."
        tag == "SYSTEM_LAST_KMSG" || tag == "SYSTEM_LAST_PSTORE" -> "Kernel log from before an unexpected reboot (kernel panic or power loss)."
        tag.endsWith("_anr") -> "App not responding."
        tag.endsWith("_crash") -> "App or service crash."
        else -> null
    }

    fun format(rawLog: String, rawDropbox: String): String = buildString {
        val events = parseEvents(rawLog)
        val dropbox = parseDropbox(rawDropbox)

        appendLine("CRASH AND ANR INVESTIGATION")
        appendLine()

        appendLine("RECENT EVENTS (from error-level logs)")
        if (events.isEmpty()) {
            appendLine("No crash or ANR entries found in the recent log window.")
            appendLine("The log buffer may have rolled over, or log access may be restricted.")
        } else {
            val crashes = events.count { it.kind == Kind.JAVA_CRASH }
            val native = events.count { it.kind == Kind.NATIVE_CRASH }
            val anrs = events.count { it.kind == Kind.ANR }
            appendLine("Java/Kotlin crashes: $crashes   Native crashes: $native   ANRs: $anrs")
            appendLine()

            appendLine("Most affected processes:")
            events.groupingBy { it.process }.eachCount()
                .entries.sortedByDescending { it.value }.take(8)
                .forEach { appendLine("  ${it.key}: ${it.value}") }
            appendLine()

            appendLine("Latest events (newest last):")
            events.takeLast(15).forEach {
                appendLine("  ${it.time}  ${it.kind.title}")
                appendLine("    ${it.process}")
                appendLine("    ${it.detail}")
            }
        }
        appendLine()

        appendLine("SYSTEM EVENT RECORD (DropBox)")
        if (dropbox.isEmpty()) {
            appendLine("No DropBox entries were returned. Access may be restricted on this device.")
        } else {
            dropbox.entries.take(20).forEach { (tag, n) ->
                appendLine("  $tag: $n")
                hint(tag)?.let { appendLine("    $it") }
            }
        }
        appendLine()

        appendLine("Read-only investigation. Frequent crashes in one process point to that app;")
        appendLine("watchdog, system server or kernel entries point to system-level problems.")
        appendLine("Log content may contain private information.")
    }
}
