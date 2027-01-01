# Changelog

Notable changes to Freefall are documented here.

This is the initial changelog baseline, based on the features currently documented in the README. No formal release version is assigned yet.

## Unreleased — current project baseline

### Added

- In-app updates from GitHub releases (not yet tested on a phone).
- Android `key_press` and `mouse` tools for keyboard and mouse input through Shizuku (not yet tested on a phone).
- Self-hosted Cloudflare Worker that exposes Freefall through an MCP endpoint.
- Android app that connects to the Worker over an outbound WebSocket.
- Pairing flow using one-time codes and configurable Worker secrets.
- Device connection status, device details, battery, storage, and network information tools.
- App listing and app launching.
- URL opening.
- Screen screenshots and accessibility-based screen reading.
- Screen interaction tools for tapping, swiping, typing text, and system navigation.
- Android `hold` and `drag` touch gestures, each supporting durations up to 30 seconds.
- Windows desktop client with its own pairing token, permissions, and input tools.
- `windows_key_press` for holding one or more keyboard keys on the active Windows desktop for a bounded duration.
- Per-tool permission controls: Deny, Always ask, and Always allow.
- Optional accessibility-based screen control and a floating control bar.
- Claude plugin marketplace package and manually uploadable plugin ZIP.
- GitHub Actions workflow for building the Android APK and packaging the Claude plugin.
- Setup, protocol, security, and troubleshooting documentation.

### Security

- Pairing codes are single-use, expire, and lock after repeated incorrect attempts.
- Device tokens are stored as a hash by the Worker and encrypted by the Android app using Android Keystore.
- The app enforces per-tool permission settings; Windows keyboard actions use the existing screen permission and approval prompt.

### Known limitations

- Android does not expose a supported API for a regular app to inject arbitrary raw keyboard events into other apps. Android interaction remains touch-based, with text input limited to focused fields.
- Android holds and drags are simulated touch gestures, not physical mouse button or keyboard events.
- File access, notification reading, request-source identification, and a server-side activity log or permission check are not implemented.
- Screenshots and cursor gliding are documented as new and not yet confirmed on a physical phone.
- The Worker does not currently rate-limit password guesses.
