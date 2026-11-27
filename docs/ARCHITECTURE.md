# Architecture foundation

## Product boundary

The app offers user-controlled, per-application internet blocking on Android. It is a single Android application with a React Native interface and Kotlin platform layer.

## Responsibilities

### React Native / TypeScript

- Render the firewall dashboard and global enabled state.
- Present installed application names and icons received from Android.
- Support search and selection of applications to block.
- Request actions through a typed native interface and show confirmed native status.

### Kotlin / Android

- Request and manage VPN authorization through `VpnService`.
- Create and manage the local TUN interface and own the VPN service lifecycle.
- Query installed applications and expose only the metadata the UI needs.
- Persist native firewall configuration using DataStore.
- Maintain the foreground notification and report service state to the UI.

### Native interface contract

The module should expose explicit operations (permission/status, start, stop, update selected apps) and status events (authorization, starting, running, stopped, error). Define error cases and persistence ownership before implementation. UI state is a presentation of native-confirmed state; it must not imply the VPN is active merely because a button was pressed.

## Initial data flow

1. The UI requests current native configuration and service status.
2. Kotlin returns the selected package identifiers and current VPN state.
3. A user action is sent through the native module.
4. Kotlin validates permission and lifecycle conditions, applies/persists configuration, and reports the resulting state.
5. The UI renders the reported state and any actionable error.

## Networking investigation

`VpnService` provides a TUN interface; it does not by itself provide a complete packet-forwarding implementation. The prototype must establish how packets are handled and what happens to non-selected applications. Verify DNS, IPv4/IPv6, transport behavior, VPN interruption, and recovery experimentally. Do not claim that traffic is protected or blocked until those paths have been tested.

## Decisions to resolve before implementation

- Minimum Android API level and target Android API level.
- Exact React Native and Community CLI versions and native-module interface.
- Whether the initial prototype drops selected-app packets or supports forwarding, and how unaffected apps retain connectivity.
- Package visibility and installed-app listing requirements for supported Android versions.
- DataStore schema, migration approach, and configuration ownership.
- Service restart and reboot policy, including user-visible behavior after revocation or process death.
- Privacy/data collection statement and Google Play VPN policy review.
