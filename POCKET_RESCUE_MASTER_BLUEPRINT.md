# POCKET RESCUE --- Master Development Blueprint

**Project:** POCKET RESCUE\
**Package:** `com.portablerescue.android`\
**Purpose:** Offline-first, multi-brand Android diagnostics and
supported repair workstation\
**Document type:** Master scope, feature inventory, implementation
roadmap and verification baseline

------------------------------------------------------------------------

## 1. Product vision

POCKET RESCUE is intended to help users and technicians connect to
Android devices over USB OTG, identify them, inspect their condition,
investigate software problems, and perform carefully controlled
maintenance or recovery operations where the device and manufacturer
permit them.

The application should:

-   Work offline for its essential functions.
-   Support multiple Android manufacturers rather than being limited to
    one brand.
-   Build on the existing Kotlin and Jetpack Compose Android project.
-   Prefer diagnosis and data preservation before repair.
-   Clearly distinguish confirmed capabilities from planned
    capabilities.
-   Avoid claiming that a command or repair works on every Android
    device.

This document is the intended project scope. A feature listed as planned
is not evidence that it has already been implemented.

## 2. Current verified baseline

The following milestones have been reported as successfully tested on
the user's connected TECNO device:

-   USB device detection and permission handling.
-   USB device identification and interface inspection.
-   ADB USB connection and RSA authorization.
-   ADB shell communication.
-   Retrieval of device properties, including manufacturer, model,
    Android release, SDK level, build fingerprint and security patch
    where reported by the device.
-   Manual ADB disconnect and reconnect.
-   Physical USB removal detection and reconnection.
-   Returning to the app after backgrounding and screen lock.
-   Restarting the app and reconnecting using the retained ADB identity.
-   Successful installation of the updated APK over the existing
    installation.
-   GitHub Actions build reported green after the ADB lifecycle update.

The device report shown during testing identified a TECNO KL4 running
Android 14 (SDK 34). Device properties are reported by the connected
device and may differ on other models.

**Not yet established by these tests:** Fastboot functionality,
recovery-mode communication, cross-brand compatibility, destructive or
repair operations, and reliability across a broad device test matrix.

### Current ADB implementation notes

The project uses the Kadb Android library
(`com.flyfishxu:kadb-android:2.1.5`) and Kotlin coroutines. The ADB
lifecycle update includes serialized USB transport handling, managed
client cleanup, off-main-thread transport operations, timeout handling,
and ADB-key backup exclusions.

The ADB private key is stored under the app's private `files/adb/`
directory. Android backup rules exclude the `adb/` directory from full
backup, cloud backup and device transfer.

The permanent signing identity and GitHub Actions signing secrets are
project-critical assets. Preserve the existing keystore and signing
configuration for future updates; do not replace them casually.

## 3. Complete proposed feature inventory

### 3.1 USB scanner and connection manager

-   Detect USB-connected devices.
-   Detect USB detach and reconnect events.
-   Read USB vendor ID (VID) and product ID (PID).
-   Inspect USB interfaces and endpoints.
-   Request and manage USB permissions.
-   Identify likely device communication modes.
-   Display connection state and device identity.
-   Handle repeated connection attempts safely.
-   Maintain connection diagnostics and history.
-   Add device compatibility matching.

### 3.2 ADB communication engine

-   ADB USB transport.
-   RSA authentication and persistent app identity.
-   ADB shell command execution.
-   Command execution manager and safe command allowlist.
-   Output viewer and structured error reporting.
-   Connection and authorization diagnostics.
-   Timeout, cancellation and cleanup handling.
-   Session lifecycle and reconnect management.
-   Diagnostic command history.
-   Device capability detection.

### 3.3 Device information centre

-   Manufacturer, brand and model.
-   Device codename and build fingerprint.
-   Android release and SDK version.
-   Build number and security patch level.
-   Kernel and CPU architecture information.
-   Processor and hardware properties where exposed.
-   Display resolution and density.
-   System properties and build configuration.
-   Device capability summary.

### 3.4 Battery and power diagnostics

-   Battery level, temperature and voltage.
-   Charging state and power source.
-   Battery health and technology where exposed.
-   Charge-cycle information where exposed.
-   Power-related system information.
-   Charging anomaly indicators.
-   Battery diagnostic report.

Availability of health and cycle information varies by Android version
and manufacturer.

### 3.5 Storage diagnostics

-   Total, used and available storage.
-   Data and other accessible partition usage.
-   Filesystem information where accessible.
-   Low-storage and storage-pressure warnings.
-   Storage-related system errors.
-   Large-usage investigation where permitted.
-   Storage diagnostic report.

### 3.6 RAM, CPU and performance diagnostics

-   Total and available RAM.
-   Memory usage and pressure indicators.
-   Running process information.
-   CPU and architecture information.
-   System load and responsiveness indicators.
-   Resource usage investigation.
-   Process crash investigation.
-   Performance report.

Some process and resource details may be restricted on production
Android builds.

### 3.7 Android system diagnostics

-   Logcat collection and filtering.
-   System error investigation.
-   Application crash and ANR investigation.
-   Boot-related error investigation.
-   Android framework and service errors.
-   USB and permission-related errors.
-   Search within collected logs.
-   Export diagnostic logs and reports.

Logs can contain personal or sensitive information. Provide clear
warnings and allow users to review exports.

### 3.8 Application diagnostics and management

-   List installed applications where permitted.
-   Show package names and versions.
-   Distinguish system and user applications where possible.
-   Inspect application installation information.
-   Inspect accessible permission information.
-   Identify disabled applications and running processes where
    available.
-   Investigate application crashes.
-   Perform supported cache or package operations with confirmation.
-   Uninstall user applications only after explicit confirmation.
-   Export application diagnostic information.

Protected system applications must not be treated like ordinary user
applications.

### 3.9 ADB maintenance centre

-   Reboot to normal Android.
-   Reboot to supported recovery mode.
-   Reboot to bootloader where supported.
-   Inspect accessible package-manager and system-service status.
-   Restart supported debugging services where appropriate.
-   Run approved maintenance operations.
-   Record operation results and errors.

### 3.10 Fastboot engine

-   Detect Fastboot-mode devices.
-   Identify connected Fastboot devices.
-   Read bootloader information exposed by the device.
-   Inspect supported Fastboot commands and capabilities.
-   Diagnose Fastboot communication errors.
-   Reboot supported devices to normal Android or other supported modes.
-   Inspect partition information only where safely and legitimately
    exposed.
-   Check firmware and model compatibility before any future write
    operation.

Fastboot support is manufacturer- and bootloader-dependent. Do not
assume that all devices expose the same commands.

### 3.11 Recovery-mode engine

-   Detect supported recovery-mode connections.
-   Identify available recovery information.
-   Investigate recovery boot failures.
-   Determine whether recovery communication is available.
-   Explain recovery options and limitations.
-   Provide supported, model-specific recovery guidance.
-   Generate recovery diagnostic reports.

### 3.12 Bootloop and startup-failure investigation

-   Investigate devices stuck at a boot logo.
-   Investigate repeated restart behaviour.
-   Detect accessible recovery or Fastboot modes.
-   Inspect boot-related logs when available.
-   Inspect system properties when Android is running.
-   Classify possible startup failure causes.
-   Provide model-specific, data-preserving troubleshooting.
-   Generate boot-failure reports.

A device that cannot boot Android may expose very limited diagnostic
information. Diagnosis does not guarantee repair.

### 3.13 Guided repair engine

-   Turn diagnostic findings into troubleshooting recommendations.
-   Provide guided, model-aware procedures.
-   Verify device identity and compatibility before an operation.
-   Support approved ADB maintenance procedures.
-   Support application and configuration troubleshooting.
-   Provide recovery and bootloop assistance.
-   Require explicit confirmation for operations that change device
    state.
-   Record actions, results and errors.
-   Compare before-and-after diagnostic results.

### 3.14 Backup and recovery engine

-   Export diagnostic reports.
-   Back up accessible user data where Android permits.
-   Export supported application and configuration information.
-   Verify exported files.
-   Check available storage before backup.
-   Provide recovery instructions.
-   Restore only supported backup types.
-   Warn clearly about operations that may erase data.

Do not promise a complete backup of every app or device. Android
sandboxing, encryption and manufacturer restrictions limit what a
third-party app can access.

### 3.15 Offline technical knowledge base

-   Android troubleshooting guides.
-   Brand- and model-specific information.
-   ADB and Fastboot command explanations.
-   Recovery instructions.
-   Bootloop troubleshooting.
-   USB connection troubleshooting.
-   Common Android system error explanations.
-   Compatibility notes and safety warnings.
-   Searchable, locally packaged articles.

Essential knowledge content should be available without an internet
connection.

### 3.16 Multi-brand compatibility database

Initial target brands include:

-   TECNO
-   Infinix
-   itel
-   Samsung
-   Xiaomi and Redmi
-   OPPO
-   vivo
-   Motorola
-   OnePlus

Proposed database information:

-   Brand, model and device codename.
-   USB vendor/product identifiers where known.
-   Supported communication modes.
-   Android version compatibility.
-   Model-specific command compatibility.
-   Known manufacturer restrictions.
-   Recovery and maintenance guidance.
-   Repair procedure compatibility and warnings.

Brand coverage is a development target, not a claim that every model is
already supported.

### 3.17 Diagnostic reports centre

-   Full device report.
-   Battery, storage, RAM and performance reports.
-   Application report.
-   System log and error report.
-   Boot-failure report.
-   USB and ADB connection report.
-   Repair and maintenance history.
-   Export to readable files.
-   Compare diagnostic results over time.

### 3.18 Security and safety centre

-   Protect the ADB private key in app-private storage.
-   Exclude the ADB key from Android backup and device transfer.
-   Manage USB permissions safely.
-   Use an allowlist for supported commands.
-   Require confirmation for sensitive operations.
-   Keep an operation audit history.
-   Warn about data-loss risks.
-   Support safe cancellation and error recovery.
-   Avoid silent or automatic destructive operations.

### 3.19 Interface and user experience

Proposed screens:

-   Home dashboard.
-   Connected-device dashboard.
-   Device information.
-   ADB tools and output viewer.
-   Fastboot dashboard.
-   Recovery dashboard.
-   Battery diagnostics.
-   Storage diagnostics.
-   RAM and performance.
-   System logs.
-   Application management.
-   Bootloop investigation.
-   Repair centre.
-   Backup and recovery.
-   Offline knowledge base.
-   Diagnostic reports.
-   Settings and security.

The interface should remain usable on Android phones with limited memory
and screen space.

### 3.20 Future PC companion

A possible later expansion:

-   PC-based diagnostics and report viewing.
-   Local USB device connection.
-   Device compatibility management.
-   Offline technical database sharing.
-   Advanced troubleshooting tools.

This is a long-term proposal, not a prerequisite for the Android
application.

## 4. Development roadmap

### Phase 1 --- USB and ADB foundation

**Status: Core milestone achieved; continue hardening.**

-   Preserve working USB detection and permission handling.
-   Preserve authenticated ADB communication.
-   Continue lifecycle, timeout, cancellation and reconnect testing.
-   Add regression tests and clear connection diagnostics.

### Phase 2 --- Device information and core diagnostics

-   Complete the device information centre.
-   Implement battery diagnostics.
-   Implement storage diagnostics.
-   Implement RAM, CPU and performance diagnostics.
-   Add structured reports.

### Phase 3 --- System and application investigation

-   Implement logcat collection and filtering.
-   Add crash and ANR investigation.
-   Add process and service inspection where permitted.
-   Add application inventory and safe management.

### Phase 4 --- Fastboot and recovery

-   Research and select a compatible Android USB transport
    implementation.
-   Implement detection and read-only identification first.
-   Add supported reboot and recovery workflows.
-   Test on multiple manufacturers and bootloader variants.

### Phase 5 --- Bootloop investigation and guided repair

-   Build diagnostic classification.
-   Add model-aware troubleshooting.
-   Add carefully controlled maintenance operations.
-   Require compatibility checks and user confirmation.

### Phase 6 --- Backup and recovery

-   Define supported backup formats and scope.
-   Implement export and verification.
-   Add supported restore workflows and data-loss warnings.

### Phase 7 --- Offline knowledge and compatibility

-   Package searchable technical content.
-   Build the model compatibility database.
-   Add versioning and offline updates through user-provided packages if
    appropriate.

### Phase 8 --- Integration and production testing

-   Test across brands, Android versions and USB conditions.
-   Test permission denial, unplugging, timeouts and cancellation.
-   Test app backgrounding, process death and restart.
-   Verify signing continuity and upgrade installation.
-   Verify no unsupported or destructive command runs silently.
-   Prepare release documentation.

## 5. Non-negotiable engineering principles

1.  **Offline-first:** essential functions must not depend on cloud
    services, API keys, subscriptions or mandatory internet.
2.  **Multi-brand:** do not design the architecture around TECNO alone.
3.  **Preserve existing work:** extend the current project instead of
    rebuilding working features without a reason.
4.  **Read-only first:** implement and test diagnostics before
    write-capable repair operations.
5.  **Identify before acting:** confirm the exact device and
    compatibility before model-dependent operations.
6.  **Data preservation:** prefer non-destructive investigation and warn
    about potential data loss.
7.  **Explicit authorization:** require informed user confirmation for
    operations that modify device state.
8.  **Honest capability reporting:** distinguish implemented, tested,
    planned, restricted and unsupported features.
9.  **Resource awareness:** keep the app usable on modest Android
    hardware.
10. **Traceability:** maintain version control, change records, test
    results and diagnostic logs.

## 6. Definition of done for each feature

A feature should not be marked complete merely because its screen
exists. Each feature should have:

-   A defined purpose and supported-device scope.
-   An implementation integrated with the existing architecture.
-   Input validation and permission handling.
-   Error, timeout and cancellation handling.
-   A safe response to disconnects and app lifecycle changes.
-   A clear user-facing result.
-   Tests on at least one real device where hardware access is required.
-   Documented limitations.
-   No unintended changes to unrelated functionality.

For device-dependent functions, record the tested manufacturer, model,
Android version and relevant connection mode.

## 7. Release and project preservation checklist

Before each release:

-   Review the exact source changes.
-   Run available static and build checks.
-   Test the APK on a physical device.
-   Verify install-over-existing-app behaviour.
-   Preserve the permanent release keystore and alias.
-   Preserve GitHub Actions signing secrets.
-   Confirm the release certificate matches the established signing
    identity.
-   Increment `versionCode` for a new release.
-   Stage only intended files; do not use indiscriminate `git add .`.
-   Keep backups and unrelated local files out of commits.
-   Record known limitations and test results.

## 8. Current priority

The recommended immediate development priority is:

1.  Finish ADB lifecycle regression testing, including timeout,
    permission denial, rapid unplug/replug and Activity/process
    recreation.
2.  Audit the complete source tree against this blueprint so existing
    functionality is not duplicated or lost.
3.  Build the Device Information Centre using the existing ADB
    connection.
4.  Add battery, storage and memory diagnostics as separate read-only
    modules.
5.  Add structured diagnostic reports before expanding into Fastboot or
    repair operations.

------------------------------------------------------------------------

**Project status summary:** POCKET RESCUE has progressed from USB
detection to authenticated ADB communication and has passed several
real-device connection lifecycle tests on the user's TECNO device. The
broader diagnostic, Fastboot, recovery, backup and repair capabilities
remain proposed work until implemented and tested.

**This blueprint is the master scope document. Update its status labels
and test evidence as the project evolves.**
