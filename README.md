# Android Firewall

A single Android application for selective, per-app internet access control. React Native and TypeScript will provide the user interface; Kotlin will own Android-specific VPN and service functionality.

## Project status

Prototype stage. The React Native app-selection screen and Kotlin VPN packet-drop service build and run on the Android 37 emulator. In manual checks, unselected Chrome loaded `example.com` while YouTube was selected; a YouTube selection survived force-stopping and reopening the app. With Chrome selected and the VPN active, fresh hostname and direct-IP URLs stayed blank; the same hostname loaded after turning the VPN off. This is consistent with blocking, but DNS/IPv4/IPv6 acceptance still needs explicit endpoint-level confirmation. YouTube blocking was also reported working in the user's earlier test. Service recovery and real-device behavior remain to be verified.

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
- `docs/MVP.md` — first-device scope and acceptance criteria.
- `docs/ROADMAP.md` — staged delivery plan and release checkpoints.
- `mobile/` — React Native application, TypeScript UI, and generated Android project.
- `mobile/android/app/src/main/java/` — Kotlin Android implementation.

## Getting started

The app was generated with React Native 0.88.1 and its Community CLI template. Node/npm, JDK 17, Android Studio, and the Android SDK are installed. The SDK lives under `%LOCALAPPDATA%\Android\Sdk`; connect a device with USB debugging or create an emulator in Android Studio to run the prototype. The template currently supplies minSdk 24, targetSdk 36, and compileSdk 37; treat those as generated build defaults until device support is explicitly validated.

From `mobile/`, install JavaScript dependencies with `npm install`. Then build the Android app with `cd android` and `gradlew.bat :app:assembleDebug`. The Gradle wrapper must download its pinned distribution on first build.

## Key constraints to validate

- Android VPN consent, one active VPN at a time, foreground-service requirements, and lifecycle/recovery behavior.
- Whether the chosen packet-forwarding design can safely and reliably block only selected apps while preserving intended behavior for all other traffic.
- IPv4, IPv6, DNS, Wi-Fi/mobile transitions, process death, battery use, and reboot behavior.
- Google Play VPN disclosure, privacy policy, data safety, and review requirements before public release.

## Working principle

Treat each design choice as a hypothesis until verified on real Android devices. Keep the UI/native responsibility boundary explicit and document limitations alongside observed results.
