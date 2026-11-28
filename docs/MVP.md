# MVP requirements

## Product goal

Let a user choose Android applications whose internet access should be blocked while the rest of the device remains online. The first release is a local, rootless Android app; it does not use an external VPN server.

## Architecture direction

- React Native + TypeScript own the user interface.
- Kotlin owns Android `VpnService`, VPN authorization and lifecycle, app metadata, and the native configuration bridge.
- One Android application; the UI and VPN service are separate layers within it.
- Use Android's local TUN interface to receive traffic for selected packages. The prototype drops those packets and does not forward them.
- Persist native firewall choices with DataStore after validating the initial configuration format.

## MVP user flow

1. The user sees installed apps and selects apps to block.
2. The user enables the firewall and grants Android VPN authorization.
3. The VPN service routes selected-app traffic to its local TUN interface and discards it.
4. Apps not selected for blocking continue using the device's normal network.
5. The UI and foreground notification show the native service's confirmed state.
6. The user can disable the firewall; selected apps regain ordinary connectivity.

## Acceptance criteria for the first device prototype

- VPN consent is requested through Android's supported flow; no root access or remote VPN server is required.
- With one test app selected and blocking enabled, its DNS and ordinary internet requests fail over Wi-Fi.
- An unselected test app can still reach a known test endpoint over Wi-Fi while the selected app is blocked.
- Turning blocking off restores the selected app's connectivity.
- Revoking VPN authorization or stopping the service is reflected as inactive in the UI.
- Packet handling is verified for IPv4 and IPv6 before claiming both are blocked.
- Selected and unaffected app behavior is checked separately; device-wide loss of connectivity is a failure.

## Current implementation state

- The React Native screen lists launchable apps, supports search and selection, and requests VPN authorization before starting.
- The Kotlin native module connects the UI to `VpnService`; the service allowlists selected packages, establishes a local IPv4/IPv6 TUN, and discards packets read from it.
- The service shows a foreground notification and reports status back to the UI. Selected package IDs are stored locally with Preferences DataStore and restored after an app process restart; entries for apps no longer installed are excluded from the displayed selection.
- The debug app builds and runs on an Android 37 x86_64 emulator. In a manual isolation check, YouTube was the only selected app, Chrome remained unselected, and Chrome loaded `https://example.com` while the VPN indicator was active. After selecting YouTube, force-stopping the app, and reopening it, the UI restored the saved selection. The user separately reported that YouTube lost connectivity while selected and recovered when the firewall was turned off.
- A debug-only, payload-free packet classifier reports the first IPv4/IPv6 packet, DNS port-53 packet, TCP port-80 packet, and TCP/UDP port-443 packet reaching the tunnel dropper. With Chrome as the only selected app, separate direct HTTP requests to `1.1.1.1` and `[2606:4700:4700::1111]` produced matching IPv4 TCP/80 and IPv6 TCP/80 log entries. The dropper discards packets after logging them, confirming both direct-literal attempts reached the blocking path. A fresh hostname request produced DNS/53 over IPv4; no DNS/53-over-IPv6 packet was observed.
- A temporary named Cloudflare Secure DNS provider was selected in Chrome for a fresh-hostname probe while Chrome alone was selected. The tunnel logged DNS/53 over IPv4 but no TCP/UDP port-443 packet, so this run did not confirm that Chrome used DNS over HTTPS. Chrome's Secure DNS setting was restored to its prior current-provider/automatic mode afterward.
- Lifecycle checks on the Android 37 x86_64 emulator passed: force-stopping AdsFirewall removed its foreground VPN service; relaunch showed the firewall off and restored its saved one-app selection. After a full emulator reboot, the firewall remained off and the saved one-app selection was still present. Forgetting the VPN profile in Android settings caused the next start attempt to show Android's consent dialog; accepting it returned the app to Firewall active.
- Network transition checks passed on the emulator. The foreground service and active UI state survived Wi-Fi being toggled off and on. With YouTube selected and blocking active, Wi-Fi disabled, and Android reporting a validated simulated 5G mobile network, unselected Chrome loaded `https://example.com`. In a separate session with Chrome and YouTube both selected, a fresh hostname request produced a DNS port-53 packet in the tunnel; the diagnostic does not identify which selected app produced each packet, so per-app behavior in the multiple-selection case is not yet established.
- The app explains the no-selection prerequisite and surfaces VPN authorization/start failures. The revocation, reauthorization, force-stop, and Wi-Fi-toggle flows were manually exercised on the emulator.
- DNS over IPv6, DNS over HTTPS, per-app behavior with multiple apps selected, battery effects, and real-device/API coverage remain unverified.

## Explicitly outside the first prototype

- Forwarding or inspecting selected-app traffic.
- Content filtering, ad classification, analytics, accounts, or an external VPN provider.
- Reboot auto-start and manufacturer-specific persistence guarantees.
- A public release claim of complete blocking until DNS, IPv4, IPv6, and lifecycle cases are validated.

## Open decisions

- Product-supported Android versions. The generated template currently uses minSdk 24, targetSdk 36, and compileSdk 37; these are build defaults, not a validated support promise.
- Exact native-module interface version and persistence format.
- Whether the first prototype's interface is an intentionally minimal control screen or includes the full installed-app selector.
- Test endpoints and reproducible verification method for selected versus unaffected applications.
