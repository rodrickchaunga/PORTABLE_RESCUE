package com.portablerescue.android

/**
 * Fixed, read-only command for listing third-party installed packages.
 * It does not inspect private app data or modify installed applications.
 */
internal const val APP_DIAGNOSTICS_COMMAND =
    "pm list packages -3"

internal fun formatAppDiagnostics(rawOutput: String): String {
    val packages = rawOutput
        .lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("package:") }
        .map { it.removePrefix("package:").trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .sorted()
        .toList()

    return buildString {
        appendLine("INSTALLED THIRD-PARTY APPLICATIONS")
        appendLine()

        if (packages.isEmpty()) {
            appendLine("No third-party package entries were returned.")
            appendLine("The device may restrict package-list access, or no matching apps may be installed.")
        } else {
            appendLine("Applications found: ${packages.size}")
            appendLine()

            packages.forEach { appendLine(it) }
        }

        appendLine()
        appendLine("Read-only package inventory. No applications were changed.")
    }
}
