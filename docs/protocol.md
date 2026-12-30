# Protocol, version 1

- `POST /pair` with `{"code":"12345678"}` returns `{"token","protocolVersion"}`.
- `GET /ws` upgrades to a WebSocket with header `Authorization: Bearer <token>`.
- Worker sends `command`: id, operation, args, capability, timestamp, protocolVersion.
- App replies `result`: id, ok, data or error {code, message}.

The app must enforce capability toggles, ask for approval when a capability is disabled,
check Android permissions, and ignore any command id it has already seen.
The Worker waits 60 seconds and never retries. One paired phone per Worker.
Storage is Durable Object SQLite, so D1 is not needed yet.
Not done yet: Worker-side activity log and Worker-side capability checks.
