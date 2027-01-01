# Freefall

chatgpt skydive. for free. for android. as an mcp.

[![AllMCPs Verified](https://allmcps.com/api/badge/freefall)](https://allmcps.com/mcp/freefall?verify=f991f34a-de9c-40db-bcdf-9f8082112f2f)

Freefall lets an MCP-compatible AI client see and control your Android phone through a Cloudflare Worker that you deploy yourself. There is no central service. Everything can be set up from a browser and a phone.

## How it works

```
AI client  --MCP over HTTPS-->  your Worker  <--WebSocket (opened by the phone)--  Freefall app  -->  Android
```

- The Worker (`worker/src/index.ts`) serves the pairing page and the MCP endpoint.
- A Durable Object named `Device` (SQLite-backed) stores the pairing code and a hash of the device token, and holds the phone's WebSocket. No D1 database is used.
- The app dials out, so your phone needs no open ports or local network access.
- Tool definitions and message types live in `shared/protocol.ts`.

## Setup

Requirements: GitHub and Cloudflare accounts (free plans) and Android 10+. Screenshots need Android 11+.

1. **Fork** this repository.
2. **Deploy.** In the [Cloudflare dashboard](https://dash.cloudflare.com), open Workers & Pages, choose Create, import your fork, name it `freefall`, leave the root directory empty and deploy.
3. **Add secrets** under the Worker's Settings > Variables and Secrets, both of type Secret, different, and at least 16 characters (letters and numbers):
   - `ADMIN_SECRET`: password for the pairing page
   - `MCP_SECRET`: key for your AI client
4. **Build the app.** In your fork's Actions tab, enable workflows, choose Build APK and Run workflow.
5. **Install** `freefall.apk` from your fork's Releases page.
6. **Pair.** Open your Worker's address, get a code, then enter the Worker URL (no path) and the code in the app. Allow notifications.
7. **Screen control (optional).** In Capabilities, tap Turn on screen control and enable the accessibility service. If it is greyed out, open the app's system info page, then the menu, then Allow restricted settings.

## App updates

When the app opens, it checks your repository's latest release. If the APK there is different, an **Update app** button appears. The first time, Android asks you to allow installs from Freefall and to confirm. Your fork must be public. Updates only install over the old app if both were signed with the same key.

## Connect Claude

Freefall has a Claude plugin marketplace. You still need to deploy your own Freefall Worker and pair your phone first (see Setup above).

1. In Claude, open **Customize > Plugins**.
2. Choose **Add** and then **Add marketplace**.
3. Enter `xyztoast/freefall` as the GitHub repository.
4. Find and install the **Freefall** plugin.
5. When prompted, enter your complete private MCP endpoint:

   `https://freefall.YOURNAME.workers.dev/mcp/YOUR_MCP_SECRET`

The endpoint includes your `MCP_SECRET`. Keep it private; don't post it in issues, public repositories, screenshots, or chats.

### Upload the plugin manually

You can also download the packaged plugin and upload it directly to Claude:

1. Download [freefall-claude-plugin.zip](https://github.com/xyztoast/freefall/raw/refs/heads/main/freefall-claude-plugin.zip).
2. In Claude, open **Customize > Plugins > Add > Upload plugin**.
3. Select the downloaded ZIP file.
4. Complete the Freefall MCP endpoint setup when prompted.

The ZIP is generated from the plugin files whenever they change on the `main` branch. If the download is temporarily unavailable just after a change, wait for the **Package Claude plugin** workflow to finish in the Actions tab.

The endpoint includes your `MCP_SECRET`. Keep it private; don't post it in issues, public repositories, screenshots, or chats.

## Connect other MCP clients

For an MCP-compatible client other than Claude, add Freefall as a Streamable HTTP server, with no OAuth:

`https://freefall.YOURNAME.workers.dev/mcp/YOUR_MCP_SECRET`

Clients that can send headers may instead use `/mcp` with `Authorization: Bearer YOUR_MCP_SECRET`.

## Remote feature updates

When the Android app opens, it checks your Worker at `/features` and caches the latest feature catalog. You can also check manually in Settings. Remote features are declarative workflows hosted by your Worker and composed from existing Android actions; they do not download or execute Kotlin, DEX, scripts, or other executable code. Each workflow step still goes through the phone's normal capability approval settings. The initial feature is `open_android_settings`, available through the MCP tool `run_feature`. New workflows can be published by editing `worker/src/features.ts` and redeploying the Worker, without rebuilding the APK. New native Android capabilities still require an app update.

## Tools

| Tool | Arguments (all strings) | What it does |
|---|---|---|
| `connection_status` | none | Whether the phone is connected |
| `device_info` | none | Manufacturer, model, Android version |
| `battery_info` | none | Level and charging state |
| `storage_info` | none | Free and total bytes |
| `network_info` | none | Online and Wi-Fi state |
| `list_apps` | none | Launchable apps and package names |
| `launch_app` | `package` | Open an app |
| `open_url` | `url` | Open an http or https link |
| `screenshot` | none | JPEG of the screen |
| `screen_read` | none | Up to 200 accessibility elements with positions |
| `tap` | `x`, `y` | Tap a point |
| `swipe` | `x1`, `y1`, `x2`, `y2` | Swipe for 400 ms |
| `type_text` | `text`, `submit`: `yes` or `no` | Type into the focused field |
| `press_button` | `button`: `back`, `home`, `recents` | System navigation |
| `key_press` | `keys`, `duration_ms` | Hold keyboard keys (needs Shizuku) |
| `mouse` | `action`: `click`, `move`, `look`; `x`, `y`, `button`, `duration_ms` | Mouse clicks and movement (needs Shizuku) |

**Coordinates:** screenshots are scaled so the longest side is at most 1024 px. `screen_read`, `tap` and `swipe` use that same scale.

**Games on Android:** apps that draw their own interface, such as Minecraft, expose no accessibility elements. Use `screenshot` to inspect them and touch gestures to interact.

### Keyboard and mouse on Android

Android does not let a regular app send key presses or mouse input to other apps. `key_press` and `mouse` use [Shizuku](https://shizuku.rikka.app/), a free app that grants this without root.

1. Install Shizuku and start it with **Wireless debugging** (Android 11+, needs Wi-Fi). Its app has step-by-step instructions. Start it again after every reboot. Android 10 needs a computer to start it.
2. In Freefall, set **Keyboard keys** and **Mouse clicks and movement** to allow.
3. The first use fails and shows a Shizuku prompt. Approve it and try again.

`key_press` holds up to six comma-separated keys, such as `w,space`, for 20 to 10000 ms. Supported: `a`-`z`, `0`-`9`, `space`, `shift`, `ctrl`, `alt`, `enter`, `escape`, `tab`, `backspace`, `up`, `down`, `left`, `right`, `slash`, `f5`.

`mouse` can `click` (left, right or middle, held up to 10 seconds), `move` the pointer, or `look`, which sends relative movement for game cameras. Keys can stay held while the mouse is used. These are new and have not been tested on a phone.

## Windows desktop client

Freefall also includes a Windows desktop client. Android and Windows can stay connected to the same Worker at the same time. The Windows MCP tools use the `windows_` prefix, so existing Android tools and clients remain unchanged.

The desktop client can report Windows device, battery, storage and network information; list and launch Start menu apps; open web links; take screenshots; read visible UI text; click, drag, type text and press common navigation keys. It also supports `windows_key_press` for general keyboard input in the currently active app.

`windows_key_press` accepts one to four comma-separated key names and holds them together for 20–10000 ms before automatically releasing them. For example, `keys: "w,space"` holds W and Space at the same time. Supported names include letters, numbers, `space`, `enter`, `escape`, `tab`, `shift`, `ctrl`, `alt`, arrow keys, `home`, `end`, `pageup`, `pagedown`, `delete`, `insert`, `capslock`, `printscreen`, `pause`, and F1–F12. The target app must be focused first. The tool uses the existing screen permission and asks for approval by default.

To get the installer or portable EXE, open the repository's **Actions** tab and download the `freefall-windows` artifact from the latest **Build Windows desktop app** run. Pair it using the same Worker URL and a fresh pairing code. The Windows app has its own capability switches and asks for approval by default.

## Floating bar

With screen control on, a draggable, minimizable bar lets you type or dictate messages, edit custom instructions and stop the AI. Messages are delivered with the result of the AI's next action, so an idle AI will not see them until you prompt it again. Stop refuses further actions until you resume or send a new message. It does not end the AI's chat.

## Permissions

Every tool except `connection_status` is set in the app to **Deny**, **Always ask** (default) or **Always allow**. "Always ask" shows a notification that expires after 50 seconds.

Android permissions are separate and are never granted by these settings:

- Notifications: approvals, and "tap to open" prompts when screen control is off and the app is in the background.
- Accessibility service: screenshots, screen reading, taps, swipes and navigation.

## Protocol (version 1)

- `POST /pair` with `{"code":"12345678"}` returns `{"token","protocolVersion"}`.
- `GET /ws` with `Authorization: Bearer <token>` upgrades to a WebSocket.
- Command: `{type:"command", id, operation, args, capability, timestamp, protocolVersion}`
- Result: `{type:"result", id, ok, data}` or `{type:"result", id, ok:false, error:{code, message}}`

The Worker waits 60 seconds and never retries. The app ignores command ids it has already seen while its service is running.

## Security

- Pairing codes are 8 digits, single use, expire in 5 minutes and lock after 5 wrong tries.
- The Worker stores only a SHA-256 hash of the device token. The app encrypts the token with an Android Keystore key.
- One Android device and one Windows computer can connect to the same Worker. Each platform has its own pairing token and WebSocket; pairing again replaces only the same platform. The pairing page can remove the Android device.
- Anyone with your MCP URL can use whatever you set to Always allow. Keep it private.
- Screenshots and screen text go to your AI provider and may include private information. Text on screen could also try to mislead the AI, so be careful with Always allow.
- There is no rate limit on password guesses, so use long random secrets.

## Troubleshooting

| Problem | Fix |
|---|---|
| Error 1101 or `wrong_address` | Use the `/mcp/YOUR_MCP_SECRET` URL, and redeploy the latest code |
| `device_offline` | Press Connect in the app, set battery usage to unrestricted |
| `accessibility_not_enabled` | Turn screen control on again |
| New tools missing | Reconnect the connector in your AI client |
| Cannot update the app | The new build was signed with a different key. Uninstall once, install again and pair |

## Not built yet

File access, reading notifications, showing which AI client made a request, and a server-side activity log or permission check (the app enforces permissions).

Screenshots and cursor gliding are new and have not been confirmed on a phone yet.

## Contributing and support

- [Contributing guidelines](CONTRIBUTING.md)
- [Code of Conduct](CODE_OF_CONDUCT.md)
- [Security policy](SECURITY.md)
- [Support](SUPPORT.md)
- [Changelog](CHANGELOG.md)

For bugs, feature requests, and general questions, use [GitHub Issues](https://github.com/xyztoast/freefall/issues). Do not report security vulnerabilities there; use the private reporting process in [SECURITY.md](SECURITY.md).
