# Delivery roadmap

This roadmap follows the planned LinkedIn series and separates investigation from implementation claims.

## Phase 1 — Problem and platform

- Establish the user problem and product scope.
- Investigate Android app isolation, networking, and relevant platform limits.
- Compare candidate blocking approaches against explicit requirements.

## Phase 2 — Requirements and architecture

- Define what “block an app” means, including DNS, IPv4/IPv6, and system traffic expectations.
- Select an approach based on findings and document tradeoffs.
- Define UI/native responsibilities, state synchronization, and failure behavior.

## Phase 3 — Design and build (posts 08–11)

- **08: Choosing the tech stack.** Confirm React Native + TypeScript for UI and Kotlin for Android-specific functionality; evaluate native module communication, `VpnService`, TUN, Zustand, DataStore, Gradle, and Android Studio.
- **09: First working prototype.** Initialize the Community CLI project, configure Android tooling, connect TypeScript to a Kotlin module, request VPN consent, and build a minimal VPN prototype.
- **10: User experience.** Add installed-app listing, search and selection, global controls, status synchronization, persistence, and foreground notification.
- **11: Testing and edge cases.** Validate Wi-Fi/mobile, IPv4/IPv6, DNS, multiple apps, interruption/recovery, background execution, process termination, battery, reboot, and device/API differences.

## Phase 4 — Release and learn (posts 12–13)

- **12: Preparing for Google Play.** Produce a signed AAB, configure release optimization, prepare listing assets and privacy disclosures, complete data safety details, and run test tracks.
- **13: Launch and reflection.** Demonstrate verified behavior, explain lessons and limitations, and invite feedback.

## Checkpoints before implementation

1. Agree on supported Android versions and minimum viable behavior.
2. Verify the toolchain and generate the baseline Community CLI project.
3. Demonstrate the smallest VPN prototype on a real device before building the full UI.
4. Define measurable acceptance checks for selected and unaffected applications.
5. Review privacy, foreground service, and Play policy requirements before release work.

The publishing cadence and post sequence are content planning only; they do not establish technical readiness or release dates.
