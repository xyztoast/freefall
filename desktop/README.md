# Freefall for Windows

The desktop client pairs with the same self-hosted Freefall Worker as the Android app. Android and Windows use separate pairing tokens and WebSocket connections, so both can stay connected to one Worker.

## Build

Use the Build Windows desktop app workflow in the repository Actions tab. It creates an installer and a portable EXE as workflow artifacts. The app is Windows-only and supports Windows 10 or newer.

For local development, install Node.js 22 or newer, open this folder in a terminal, run npm install, then npm start. To package locally, run npm run dist.

## Pairing

1. Deploy the updated Worker.
2. Open the Worker pairing page and generate a pairing code.
3. Open Freefall for Windows, enter the Worker origin (for example, https://your-worker.example.com) and the 8-digit code, then select Pair.
4. The Windows app reconnects automatically when Connect on startup is enabled.

The pairing code is single-use and shared with the Worker's existing pairing page. Pairing Windows does not replace an existing Android token.

## Windows MCP tools

The desktop tools use the windows_ prefix, keeping the Android tools unchanged. They cover device, battery, storage and network information; Start menu apps; HTTP(S) links; screenshots; UI Automation text reading; clicks, drags, text entry and common navigation keys.

The desktop client asks for approval before actions in a capability group unless Always allow is enabled for that group. Permissions are stored on this computer. Windows screenshots and screen text may contain private information and are sent to the AI provider through your Worker.

Windows control uses built-in PowerShell, Windows UI Automation and Win32 input APIs. It does not expose an arbitrary shell, file manager, terminal or command-execution tool to the MCP client.
