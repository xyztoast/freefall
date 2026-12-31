# Freefall for Claude

This plugin connects Claude Code to a user's own Freefall Android device through the user's self-hosted Cloudflare Worker.

## Install

Add this repository as a Claude Code marketplace:

```text
/plugin marketplace add xyztoast/freefall
/plugin install freefall@freefall
```

When prompted, paste the complete MCP endpoint for your own Worker. It looks like:

```text
https://freefall.YOURNAME.workers.dev/mcp/YOUR_MCP_SECRET
```

The endpoint is private because it contains your MCP secret. Do not post it in an issue, public repository, screenshot, or chat.

## Requirements

- Your own deployed Freefall Worker.
- Freefall installed and paired with your Android phone.
- A valid MCP endpoint from that Worker.

This plugin does not host a shared Freefall service. Each person connects to their own Worker and device.

## Claude.ai and Cowork

The plugin folder can also be submitted to Anthropic's plugin directory. Marketplace installation from a Git repository is the Claude Code workflow described above; Claude.ai directory submission is handled separately through Anthropic's plugin directory.

## Security

Freefall can expose screen contents and perform actions on the phone according to the permissions configured in the Android app. Review those permissions carefully. Screenshots and screen text are sent to your AI provider.
