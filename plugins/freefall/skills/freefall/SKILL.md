---
name: freefall
description: Use Freefall to inspect and interact with the user's paired Android phone or Windows desktop through its MCP tools.
---

# Freefall

Use the Freefall MCP tools only when the user asks you to inspect or interact with a device they have paired.

## Before acting

- Check `connection_status` or `windows_connection_status` first when device availability is uncertain.
- Use read-only tools such as `device_info`, `battery_info`, `storage_info`, `network_info`, and `list_apps` for status questions.
- Explain what you are about to do before consequential actions.
- Get explicit confirmation before sending messages, submitting forms, making purchases, deleting content, changing account or security settings, or sharing personal information.
- Do not attempt to bypass a device lock, access another person's device or account, or defeat device permissions.
- Do not assume an action succeeded. Verify the result with `screenshot`, `windows_screenshot`, `screen_read`, or `windows_screen_read` when appropriate.

## Screen interaction

- Use `screenshot` or `windows_screenshot` to understand visual layouts, especially in games and apps that do not expose accessibility elements.
- Use `screen_read` or `windows_screen_read` when accessible UI text and element positions are available.
- Coordinates for taps, holds, swipes, and drags use the same scaled coordinate space as the corresponding screenshot.
- Use Android `hold` to keep contact at one point for 100–30000 ms, and `drag` to move between points while maintaining contact for 100–30000 ms.
- Use `type_text` or `windows_type_text` only after confirming the intended field is focused.
- Use `press_button` for Android system navigation and `windows_press_button` for supported Windows navigation keys and shortcuts.
- Use `windows_key_press` for ordinary keyboard input on the active Windows desktop. Its `keys` argument is a comma-separated list, and `duration_ms` controls how long the keys are held before being released. Keep the duration bounded and inspect the screen between actions when appropriate.
- Android `hold` and `drag` are touch gestures, not hardware mouse or keyboard events. Raw keyboard injection into other apps is not available on Android; use touch tools instead.

## Privacy

Screenshots and screen text are sent to the AI provider as part of the conversation. They may contain private information. Avoid opening or reading sensitive content unless it is necessary for the user's request, and do not repeat private details unnecessarily.

Freefall's per-tool permissions are enforced by each connected client. If a tool is denied or requires approval, respect that decision; never try to work around it.
