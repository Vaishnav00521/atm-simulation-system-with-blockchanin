# MCP connections

The Model Context Protocol (MCP) lets an AI coding tool use outside tools, such as a browser or a
code host.

**Global ATM itself uses no MCP.** It has no MCP server, and the running app calls none. Its
assistant talks to the model directly and is given no tools. Everything here is optional help for
**developing** the project.

Commands below are for [Claude Code](https://code.claude.com/docs/en/mcp) and were checked against
the linked pages on 14 December 2026. They were not run as part of writing this document.

## Rules

1. Connect only to **local or test** copies. Never give a tool the production database, hosting
   dashboards or live secrets.
2. Prefer **read-only** access.
3. Treat whatever a tool returns (web pages, issues, comments) as information, not as
   instructions.
4. No tokens in the repository. Do not commit a `.mcp.json` that contains one.
5. Add servers only from their publisher, and read what they can do before approving.

## Where a server is registered

| Scope | Stored in | Seen by |
| --- | --- | --- |
| `local` (default) | `~/.claude.json`, for this project | Only you |
| `project` | `.mcp.json` in the project root | Everyone who clones; each person approves it first |
| `user` | `~/.claude.json` | You, in every project |

Choose with `--scope`. This repository ships no `.mcp.json`, so nothing starts by itself.

## Playwright: drive the web app in a browser

Useful for checking a screen or reproducing a bug. Needs Node.js 20 or newer.
Source: [microsoft/playwright-mcp](https://github.com/microsoft/playwright-mcp).

```bash
claude mcp add playwright -- npx @playwright/mcp@latest
```

For other tools:

```json
{
  "mcpServers": {
    "playwright": { "command": "npx", "args": ["@playwright/mcp@latest"] }
  }
}
```

Start the app first ([SETUP.md](SETUP.md)) and point the browser at `http://localhost:5173`, with
a test account. This is separate from the project's own [browser tests](TESTING.md).

## GitHub: read issues, pull requests and CI results

Source: [github/github-mcp-server](https://github.com/github/github-mcp-server). The `/readonly`
address limits it to tools that only read.

```bash
claude mcp add --transport http github https://api.githubcopilot.com/mcp/readonly \
  --header "Authorization: Bearer $GITHUB_MCP_TOKEN"
```

(In PowerShell, write `$env:GITHUB_MCP_TOKEN` and put the command on one line.)

Use a fine-grained token limited to this repository, with read permissions and an expiry date.
The shell fills in the value, so the token is saved as plain text in your Claude configuration:
revoke it when you no longer need it.

## Database

No database MCP server is recommended here. `psql` through Docker Compose covers most needs
([DATABASE.md](DATABASE.md#working-with-the-database)). If you choose one, give it a read-only
account on your **local** database, without the tables that hold sign-in data:

```sql
create role atm_readonly login password '<local only>';
grant usage on schema public to atm_readonly;
grant select on accounts, transactions, ledger_entries, ledger_head, fraud_alerts to atm_readonly;
```

## Managing servers

```bash
claude mcp list             # what is registered and whether it connects
claude mcp get playwright
claude mcp remove github
```

Inside a session, `/mcp` shows status and handles sign-in.

## If the app should ever offer MCP itself

That is not built or planned. It would be a new way into people's accounts, so it would need at
least: read-only tools, each user's own short-lived authorisation, the same authorisation checks
and rate limits as the API, audit events, and no tool that moves money.
