# Contributing to Freefall

Thanks for considering contributing to Freefall.

## Before you start

- Check existing issues and pull requests to avoid duplicating work.
- For a bug, feature, or significant change, open an issue first to discuss the approach.
- Small fixes such as typos, documentation corrections, and straightforward bug fixes can be submitted directly as a pull request.
- Do not open a public issue for a security vulnerability. Follow [SECURITY.md](SECURITY.md) instead.

## Pull requests

1. Fork the repository and create a branch for your change.
2. Keep changes focused. If a change is large, split it into smaller pull requests where practical.
3. Explain what changed and why in the pull request description.
4. Include steps to reproduce a bug or verify a feature when relevant.
5. Update documentation when behavior, setup, permissions, or tools change.
6. Test the affected parts before submitting. If you cannot test on a physical Android device, say so clearly.
7. Make sure you do not include secrets, private MCP endpoints, pairing codes, device tokens, personal screenshots, or other private data.

## Code and design expectations

- Follow the conventions already used in the part of the project you are changing.
- Prefer clear, maintainable code over unnecessary abstraction.
- Keep the shared protocol and its Android/Worker implementations compatible.
- Be careful with Android permissions and accessibility capabilities. Do not silently expand what the app can access or do.
- Preserve the user's ability to control permissions in the app.
- Avoid adding dependencies unless they provide a clear benefit.
- Do not claim a feature is tested on a device unless it actually has been.

## Scope

Contributions to the Android app, Cloudflare Worker, shared protocol, Claude plugin, documentation, and build workflows are welcome. Changes that introduce new data collection, external services, or broader device access should be discussed before implementation.

## Review

Submitting a pull request does not guarantee that it will be merged. The maintainer may ask for changes, decline a proposal, or close work that is out of scope. Please keep discussion constructive and follow the [Code of Conduct](CODE_OF_CONDUCT.md).

By contributing, you agree that your contributions will be distributed under the repository's MIT License.
