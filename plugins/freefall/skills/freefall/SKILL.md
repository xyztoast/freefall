---
name: freefall
description: Use Freefall to check or interact with the user's Android device through its connected MCP tools. Use when the user asks about their phone's status, apps, screen, or to perform an Android device action.
---

# Freefall

Use the Freefall MCP tools only when the user asks you to inspect or interact with their connected Android device.

## Before acting

- Check `connection_status` first when device availability is uncertain.
- Use read-only tools such as `device_info`, `battery_info`, `storage_info`, `network_info`, and `list_apps` for status questions.
- Explain what you are about to do before consequential actions.
- Get explicit confirmation before sending messages, submitting forms, making purchases, deleting content, changing account or security settings, or sharing personal information.
- Do not attempt to bypass a device lock, access another person's device or account, or defeat Android permissions.
- Do not assume that a screen tap succeeded. Verify the result with `screenshot` or `screen_read` when appropriate.

## Screen interaction

- Use `screenshot` to understand visual layouts, especially in apps that do not expose accessibility elements.
- Use `screen_read` when accessibility text and element positions are available.
- Coordinates for `tap` and `swipe` use the same scaled coordinate space as Freefall screenshots.
- Use `type_text` only after confirming the intended field is focused.
- Use `press_button` only for the requested Android navigation action.

## Privacy

Screenshots and screen text are sent to the AI provider as part of the conversation. They may contain private information. Avoid opening or reading sensitive content unless it is necessary for the user's request, and do not repeat private details unnecessarily.

Freefall's per-tool permissions are enforced by the Android app. If a tool is denied or requires approval, respect that decision; never try to work around it.
