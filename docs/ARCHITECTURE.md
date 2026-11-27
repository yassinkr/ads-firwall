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

## Initial VPN routing hypothesis

Use `VpnService.Builder.addAllowedApplication()` for the selected package identifiers, configure the routes and addresses needed by the prototype, and establish the local TUN interface. Android routes only those allowed applications through the VPN; applications not added to the allowlist use the system network normally. The prototype can therefore drop packets read from the selected applications' TUN without forwarding them. Verify this behavior on a real device, including DNS and IPv4/IPv6, before making product claims.

`VpnService` provides a TUN interface; it does not by itself provide a complete packet-forwarding implementation. This MVP intentionally tests packet dropping, not forwarding. Verify VPN interruption, service recovery, and unaffected-app connectivity experimentally.

## Decisions to resolve before implementation

- Minimum Android API level and target Android API level.
- Exact React Native and Community CLI versions and native-module interface.
- Whether the initial prototype drops selected-app packets or supports forwarding, and how unaffected apps retain connectivity.
- Package visibility and installed-app listing requirements for supported Android versions.
- DataStore schema, migration approach, and configuration ownership.
- Service restart and reboot policy, including user-visible behavior after revocation or process death.
- Privacy/data collection statement and Google Play VPN policy review.
