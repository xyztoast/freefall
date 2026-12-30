# Setup (free, browser only)

1. Fork this repo on GitHub.
2. Sign in at https://dash.cloudflare.com (free plan).
3. Open Workers & Pages, choose Create, then import a repository. Pick your fork.
4. Set the project name to `freefall` and leave the root directory empty (top of the repo). Deploy.
5. Open the Worker, then Settings, Variables and Secrets. Add two entries of type Secret,
   each a different random text of 16+ characters (letters and numbers only):
   - `ADMIN_SECRET`: password for the pairing page
   - `MCP_SECRET`: key for your AI client
6. Your MCP URL is `https://freefall.YOURNAME.workers.dev/mcp/YOUR_MCP_SECRET`.
   Add it as a custom connector in your AI client. Keep it private: anyone with it can use your tools.
7. Pairing codes come from your Worker's home page. Get the app (freefall.apk) from your repo Releases page.
