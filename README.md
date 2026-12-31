# Freefall

chatgpt skydive. for free. for android. as an mcp.

Free, self-hosted Android control for AI assistants over MCP. You run your own copy. No computer tools needed, only a browser and a phone (Android 10+).

## Make your own copy

**1. Fork.** Click **Fork** at the top of this page, then **Create fork**.

**2. Deploy the server.** At [dash.cloudflare.com](https://dash.cloudflare.com) (free plan), open **Workers & Pages**, choose **Create**, import a repository and pick your fork. Keep the project name `freefall`, leave the root directory empty, and deploy.

**3. Add two secrets.** Open the Worker, then **Settings** > **Variables and Secrets**. Add both as type **Secret**, each a different random text of 16+ letters and numbers:

- `ADMIN_SECRET`: password for the pairing page
- `MCP_SECRET`: key for your AI client

**4. Build the app.** In your fork, open the **Actions** tab and enable workflows. Choose **Build APK**, then **Run workflow**. Wait until it turns green.

**5. Install.** On your phone, open your fork's **Releases** page and download `freefall.apk`. Allow installs from your browser when asked.

**6. Pair.** Open your Worker's address, enter `ADMIN_SECRET` and get a code. In the app, enter the Worker address (nothing after `.workers.dev`) and the code. Allow notifications.

**7. Connect your AI.** Add a custom connector with the URL `https://freefall.YOURNAME.workers.dev/mcp/YOUR_MCP_SECRET`. Keep it private.

## Good to know

- In the Capabilities tab, set each action to Deny, Always ask or Always allow. All start on Always ask.
- Updating the app: uninstall the old one first, then pair again (each build is signed differently).
- Disconnecting often: set the app's battery usage to unrestricted.

## Status

| Part | Status |
|---|---|
| Server, MCP endpoint, pairing | implemented |
| Android app | implemented, not yet tested on a phone |
| Device info, apps, web links | implemented, not yet tested on a phone |
| Screen reading, taps, swipes, cursor | implemented, not yet tested on a phone |
| Files, typing, notification reading | planned |

Technical details: [docs/protocol.md](docs/protocol.md).
