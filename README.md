# Android Firewall

A single Android application for selective, per-app internet access control. React Native and TypeScript will provide the user interface; Kotlin will own Android-specific VPN and service functionality.

## Project status

Foundation stage. This workspace currently contains planning documentation and empty implementation directories. No application code or generated React Native/Android project exists yet.

## Product direction

The initial product should let a user inspect installed applications, choose which applications are blocked, and control the firewall with a global on/off switch. The Android VPN permission and foreground-service lifecycle must be clear to the user.

## Architecture at a glance

- **React Native + TypeScript:** screens, application list presentation, search, selection, and user-facing state.
- **Kotlin:** Android `VpnService`, VPN authorization flow, installed-app metadata access, foreground notification, and native persistence.
- **Boundary:** a typed native module/API carries commands and status between the UI and Kotlin. It is one Android app, not two apps.
- **Initial networking approach:** evaluate Android `VpnService` with a local TUN interface for selective routing. Validate packet handling and IPv4/IPv6 behavior before making product claims.
- **Persistence:** Android DataStore is the planned store for native configuration. The source of truth and synchronization contract must be documented before implementation.

## Repository map

- `docs/ARCHITECTURE.md` — component responsibilities, data flow, and open technical decisions.
- `docs/ROADMAP.md` — staged delivery plan and release checkpoints.
- `src/` — reserved for React Native/TypeScript application source.
- `android/app/src/main/java/` — reserved for Kotlin Android implementation.

## Getting started

The toolchain and generated project have not yet been installed or initialized. Before implementation, confirm the supported Android versions and device target, then choose compatible React Native, Node.js, JDK, Android SDK, Gradle, and Android Studio versions. Use the React Native Community CLI and record the selected versions in the project once established.

## Key constraints to validate

- Android VPN consent, one active VPN at a time, foreground-service requirements, and lifecycle/recovery behavior.
- Whether the chosen packet-forwarding design can safely and reliably block only selected apps while preserving intended behavior for all other traffic.
- IPv4, IPv6, DNS, Wi-Fi/mobile transitions, process death, battery use, and reboot behavior.
- Google Play VPN disclosure, privacy policy, data safety, and review requirements before public release.

## Working principle

Treat each design choice as a hypothesis until verified on real Android devices. Keep the UI/native responsibility boundary explicit and document limitations alongside observed results.
