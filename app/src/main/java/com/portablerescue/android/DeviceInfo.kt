package com.portablerescue.android

/**
 * Read-only Android build properties queried through an authenticated ADB shell.
 * Property names are fixed in source; no user-provided shell input is accepted.
 */
internal data class DeviceInfoField(
    val label: String,
    val property: String
)

internal val DEVICE_INFO_FIELDS = listOf(
    DeviceInfoField("Manufacturer", "ro.product.manufacturer"),
    DeviceInfoField("Brand", "ro.product.brand"),
    DeviceInfoField("Product name", "ro.product.name"),
    DeviceInfoField("Model", "ro.product.model"),
    DeviceInfoField("Device codename", "ro.product.device"),
    DeviceInfoField("Board", "ro.product.board"),
    DeviceInfoField("Hardware", "ro.hardware"),
    DeviceInfoField("Android version", "ro.build.version.release"),
    DeviceInfoField("Android SDK level", "ro.build.version.sdk"),
    DeviceInfoField("Build ID", "ro.build.id"),
    DeviceInfoField("Build display ID", "ro.build.display.id"),
    DeviceInfoField("Build incremental", "ro.build.version.incremental"),
    DeviceInfoField("Build type", "ro.build.type"),
    DeviceInfoField("Build tags", "ro.build.tags"),
    DeviceInfoField("Security patch", "ro.build.version.security_patch"),
    DeviceInfoField("Bootloader", "ro.bootloader"),
    DeviceInfoField("CPU ABI", "ro.product.cpu.abi"),
    DeviceInfoField("Supported CPU ABIs", "ro.product.cpu.abilist"),
    DeviceInfoField("Build fingerprint", "ro.build.fingerprint")
)
