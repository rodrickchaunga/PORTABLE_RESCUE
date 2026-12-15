package com.portablerescue.android

/**
 * Fixed, read-only ADB commands used by the Hardware Diagnostics Centre.
 * No user-provided text is ever interpolated into a shell command.
 */
internal data class HardwareDiagnosticCommand(
    val label: String,
    val command: String
)

internal val HARDWARE_DIAGNOSTIC_COMMANDS = listOf(
    HardwareDiagnosticCommand("Battery service", "dumpsys battery"),
    HardwareDiagnosticCommand("Memory information", "cat /proc/meminfo"),
    HardwareDiagnosticCommand("Data storage", "df -k /data"),
    HardwareDiagnosticCommand("CPU ABI", "getprop ro.product.cpu.abi"),
    HardwareDiagnosticCommand("Supported CPU ABIs", "getprop ro.product.cpu.abilist"),
    HardwareDiagnosticCommand("Hardware platform", "getprop ro.hardware"),
    HardwareDiagnosticCommand("SoC model", "getprop ro.soc.model"),
    HardwareDiagnosticCommand("Board platform", "getprop ro.board.platform"),
    HardwareDiagnosticCommand("CPU details", "cat /proc/cpuinfo")
)

/** Maps ARM Ltd. CPU part ids to core names. Other vendors are shown as raw ids. */
private fun armCoreName(implementer: String?, part: String): String {
    if (implementer?.lowercase() != "0x41") return part
    val name = when (part.lowercase()) {
        "0xd03" -> "Cortex-A53"
        "0xd04" -> "Cortex-A35"
        "0xd05" -> "Cortex-A55"
        "0xd07" -> "Cortex-A57"
        "0xd08" -> "Cortex-A72"
        "0xd09" -> "Cortex-A73"
        "0xd0a" -> "Cortex-A75"
        "0xd0b" -> "Cortex-A76"
        "0xd0d" -> "Cortex-A77"
        "0xd41" -> "Cortex-A78"
        "0xd44" -> "Cortex-X1"
        "0xd46" -> "Cortex-A510"
        "0xd47" -> "Cortex-A710"
        "0xd48" -> "Cortex-X2"
        "0xd4d" -> "Cortex-A715"
        "0xd80" -> "Cortex-A520"
        "0xd81" -> "Cortex-A720"
        else -> null
    }
    return if (name != null) "$name ($part)" else part
}

internal fun formatHardwareDiagnostics(outputs: Map<String, String>): String =
    buildString {
        appendLine("READ-ONLY HARDWARE DIAGNOSTICS")
        appendLine()

        appendLine("BATTERY")
        val battery = outputs["Battery service"].orEmpty()
        if (battery.startsWith("Unavailable:") || battery.startsWith("Not reported")) {
            appendLine(battery)
        } else {
            fun batteryValue(key: String): String =
                battery.lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("$key:", ignoreCase = true) }
                    ?.substringAfter(":")
                    ?.trim()
                    .orEmpty()

            val status = when (batteryValue("status")) {
                "1" -> "Unknown"
                "2" -> "Charging"
                "3" -> "Discharging"
                "4" -> "Not charging"
                "5" -> "Full"
                else -> batteryValue("status").ifBlank { "Not reported" }
            }
            val health = when (batteryValue("health")) {
                "1" -> "Unknown"
                "2" -> "Good"
                "3" -> "Overheat"
                "4" -> "Dead"
                "5" -> "Over voltage"
                "6" -> "Unspecified failure"
                "7" -> "Cold"
                else -> batteryValue("health").ifBlank { "Not reported" }
            }
            appendLine("Level: ${batteryValue("level").ifBlank { "Not reported" }}%")
            appendLine("Status: $status")
            appendLine("Health: $health")
            appendLine("Temperature: ${batteryValue("temperature").let {
                if (it.toIntOrNull() != null) "%.1f °C".format(it.toInt() / 10.0)
                else "Not reported"
            }}")
            appendLine("Voltage: ${batteryValue("voltage").let {
                if (it.toIntOrNull() != null) "$it mV" else "Not reported"
            }}")
            appendLine("USB powered: ${batteryValue("USB powered").ifBlank { "Not reported" }}")
            appendLine("AC powered: ${batteryValue("AC powered").ifBlank { "Not reported" }}")
            appendLine("Technology: ${batteryValue("technology").ifBlank { "Not reported" }}")
        }

        appendLine()
        appendLine("RAM")
        val memory = outputs["Memory information"].orEmpty()
        if (memory.startsWith("Unavailable:") || memory.startsWith("Not reported")) {
            appendLine(memory)
        } else {
            fun memoryKb(key: String): Long? =
                memory.lineSequence()
                    .firstOrNull { it.trim().startsWith("$key:") }
                    ?.substringAfter(":")
                    ?.trim()
                    ?.substringBefore(" ")
                    ?.toLongOrNull()

            fun formatMb(kb: Long?): String =
                kb?.let { "%.0f MB".format(it / 1024.0) } ?: "Not reported"

            val total = memoryKb("MemTotal")
            val available = memoryKb("MemAvailable") ?: memoryKb("MemFree")
            val used = if (total != null && available != null) {
                (total - available).coerceAtLeast(0)
            } else null
            appendLine("Total: ${formatMb(total)}")
            appendLine("Used (estimated): ${formatMb(used)}")
            appendLine("Available: ${formatMb(available)}")
            appendLine("Swap total: ${formatMb(memoryKb("SwapTotal"))}")
            appendLine("Swap free: ${formatMb(memoryKb("SwapFree"))}")
        }

        appendLine()
        appendLine("INTERNAL DATA STORAGE")
        val storage = outputs["Data storage"].orEmpty()
        if (storage.startsWith("Unavailable:") || storage.startsWith("Not reported")) {
            appendLine(storage)
        } else {
            val row = storage.lineSequence()
                .map { it.trim() }
                .lastOrNull { it.isNotBlank() && !it.startsWith("Filesystem", true) }
            val columns = row?.split(Regex("\\s+")).orEmpty()
            if (columns.size >= 6) {
                val totalKb = columns[columns.size - 5].toLongOrNull()
                val usedKb = columns[columns.size - 4].toLongOrNull()
                val availableKb = columns[columns.size - 3].toLongOrNull()
                val usePercent = columns[columns.size - 2]
                fun formatGb(kb: Long?): String =
                    kb?.let { "%.2f GB".format(it / 1024.0 / 1024.0) } ?: "Not reported"
                appendLine("Total: ${formatGb(totalKb)}")
                appendLine("Used: ${formatGb(usedKb)}")
                appendLine("Available: ${formatGb(availableKb)}")
                appendLine("Usage: $usePercent")
                appendLine("Mount: ${columns.last()}")
            } else {
                appendLine(storage)
            }
        }

        appendLine()
        appendLine("CPU AND HARDWARE")
        for (label in listOf(
            "CPU ABI",
            "Supported CPU ABIs",
            "Hardware platform",
            "SoC model",
            "Board platform"
        )) {
            appendLine("$label: ${outputs[label].orEmpty().ifBlank { "Not reported" }}")
        }

        val cpuInfo = outputs["CPU details"].orEmpty()
        if (cpuInfo.startsWith("Unavailable:") || cpuInfo.startsWith("Not reported")) {
            appendLine("CPU details: $cpuInfo")
        } else {
            val lines = cpuInfo.lineSequence().map { it.trim() }.toList()
            fun value(prefix: String): List<String> = lines
                .filter { it.startsWith(prefix, true) }
                .map { it.substringAfter(":", "").trim() }
            val cores = lines.count { it.startsWith("processor", true) }
            if (cores == 0) {
                appendLine("CPU details: Not exposed by this device.")
            } else {
                appendLine("CPU cores: $cores")
                value("model name").firstOrNull()?.let { appendLine("CPU model: $it") }
                value("hardware").firstOrNull()?.let { appendLine("CPU hardware: $it") }
                value("cpu architecture").firstOrNull()?.let { appendLine("CPU architecture: $it") }
                value("cpu implementer").firstOrNull()?.let { appendLine("CPU implementer: $it") }
                val implementer = value("cpu implementer").firstOrNull()
                val parts = value("cpu part").groupingBy { it }.eachCount()
                if (parts.isNotEmpty()) {
                    appendLine(
                        "CPU core types: " +
                            parts.entries.joinToString(", ") {
                                "${armCoreName(implementer, it.key)} x ${it.value}"
                            }
                    )
                }
            }
        }

        appendLine()
        appendLine("Note: Values depend on Android version, manufacturer and access permissions.")
        appendLine("Battery health and RAM usage are system-reported estimates, not laboratory tests.")
    }
