
package com.portablerescue.android

/**
 * Read-only Android application inventory.
 */
internal object AppDiagnostics {

    enum class Filter(val title: String, val command: String) {
        ALL("All Apps", "pm list packages -f"),
        SYSTEM("System Apps", "pm list packages -f -s"),
        USER("User Apps", "pm list packages -f -3"),
        ENABLED("Enabled Apps", "pm list packages -f -e"),
        DISABLED("Disabled Apps", "pm list packages -f -d")
    }

    fun format(rawOutput: String, filter: Filter): String {
        val packages = rawOutput
            .lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:") }
            .map { entry ->
                val packageName = entry.substringAfterLast("=")
                val apkPath = entry.substringBeforeLast(
                    "=",
                    missingDelimiterValue = ""
                )
                packageName to apkPath
            }
            .filter { it.first.isNotBlank() }
            .distinctBy { it.first }
            .sortedBy { it.first }
            .toList()

        return buildString {
            appendLine("ANDROID APPLICATION INVENTORY")
            appendLine("Category: ${filter.title}")
            appendLine()

            if (packages.isEmpty()) {
                appendLine("No package entries were returned.")
                appendLine("Package access may be restricted.")
            } else {
                appendLine("Applications found: ${packages.size}")
                appendLine()

                packages.forEach { (name, path) ->
                    appendLine(name)
                    if (path.isNotBlank()) {
                        appendLine("  APK: $path")
                    }
                    appendLine()
                }
            }

            appendLine("Read-only inventory. No applications were changed.")
        }
    }
}
