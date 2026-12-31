# Changelog

Notable changes to Freefall are documented here.

This is the initial changelog baseline, based on the features currently documented in the README. No formal release version is assigned yet.

## Unreleased — current project baseline

### Added

- Self-hosted Cloudflare Worker that exposes Freefall through an MCP endpoint.
- Android app that connects to the Worker over an outbound WebSocket.
- Pairing flow using one-time codes and configurable Worker secrets.
- Device connection status, device details, battery, storage, and network information tools.
- App listing and app launching.
- URL opening.
- Screen screenshots and accessibility-based screen reading.
- Screen interaction tools for tapping, swiping, typing text, and system navigation.
- Per-tool permission controls: Deny, Always ask, and Always allow.
- Optional accessibility-based screen control and a floating control bar.
- Claude plugin marketplace package and manually uploadable plugin ZIP.
- GitHub Actions workflow for building the Android APK and packaging the Claude plugin.
- Setup, protocol, security, and troubleshooting documentation.

### Security

- Pairing codes are single-use, expire, and lock after repeated incorrect attempts.
- Device tokens are stored as a hash by the Worker and encrypted by the Android app using Android Keystore.
- The app enforces per-tool permission settings.

### Known limitations

- File access, notification reading, request-source identification, and a server-side activity log or permission check are not implemented.
- Screenshots and cursor gliding are documented as new and not yet confirmed on a physical phone.
- The Worker does not currently rate-limit password guesses.
