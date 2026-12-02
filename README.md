# POCKET RESCUE

Multi-brand Android diagnostics and recovery companion. Offline-first, with an Android phone acting as the USB host workstation. A PC companion may be added later.

## Project identity

- Application: Pocket Rescue
- Package: `com.portablerescue.android`
- Minimum Android: 8.0 (API 26)
- Compile / target SDK: 36
- Kotlin + Jetpack Compose + Material 3

## Current foundation

- Native Android USB Host detection
- USB attach/detach monitoring
- Per-device USB permission request
- GitHub Actions debug APK build

**Important:** This milestone detects USB devices and requests Android USB permission. It does not yet implement ADB, Fastboot, firmware flashing, bootloader unlocking, or repairs. A USB connection alone does not guarantee that a target phone exposes ADB or Fastboot.

## Build

GitHub Actions builds the debug APK on pushes to `main` or `master`, pull requests, and manual workflow dispatch. Download the `pocket-rescue-debug` artifact from the workflow run.

## Safety principles

- Prefer read-only diagnostics first.
- Verify exact model, region and build before any firmware operation.
- Never unlock bootloaders or erase partitions without explicit confirmation and a verified backup plan.
- Keep core diagnostics local; internet is optional for official updates and reference data.
