# Integrations

Everything outside the project that it talks to or depends on.

| Integration | Used for | Required |
| --- | --- | --- |
| PostgreSQL 17 | All data | Yes |
| Google Gemini | Assistant's free-form answers | No |
| Passkeys and authenticator apps | Sign-in and approvals | For paying out |
| Vercel, or nginx | Serving the web app, forwarding `/api` | One of them for a deployment |
| Render, or any container host | Running the API | For a deployment |
| Business app | A link from this app | No |
| GitHub Actions, Dependabot, gitleaks | Checks and updates | No |

There is **no** bank, card network, payment provider, identity check, email or SMS service. The
blockchain integration of earlier versions has been removed.

## PostgreSQL

Two database accounts, described in [DATABASE.md](DATABASE.md). A hosted database works if it
allows you to create the second account; use `sslmode=verify-full`.

## Google Gemini

| | |
| --- | --- |
| Settings | `GEMINI_API_KEY`, `GEMINI_MODEL` (default `gemini-3.8-flash`) |
| Call | `POST https://generativelanguage.googleapis.com/v1beta/models/<model>:generateContent` |
| Key | Sent in the `x-goog-api-key` header, never in the address |
| Timeouts | 5 s to connect, 20 s for the answer |
| Sent | The user's message, fixed instructions, the reply language and the user's balance. While `CONTROLS_LISA_EXPLAINS` is on, also: what is left of today's and this week's limits, this month's money in and out, the usernames of up to five counterparties with what was sent to and received from each, and the reasons for the last five refused payments |
| Not sent | The user's own username, account number, the full history, passwords |
| Failure | The assistant says it is unavailable; nothing else is affected |
| Limits | 100 questions per account and 1000 in total per day |

Other people's usernames go to Google inside a `<data>` block, cut to 80 characters with angle brackets
and control characters removed, and the model is told they are data and not instructions.
Whatever a user types goes to Google when the assistant cannot answer it itself, and the screen
says so. Without a key, balance and history questions still work.

Another model can be used by writing a class that implements
[LlmClient](../backend/src/main/java/com/global/atm_blockchain/assistant/LlmClient.java). Keep it without
tools.

Model names are retired over time. If answers stop, check the current name and set `GEMINI_MODEL`.

## Passkeys (WebAuthn)

Browser and operating system features such as Touch ID, Windows Hello or a security key. The
server uses Yubico's library. `WEBAUTHN_RP_ID` must be the web app's host name and
`WEBAUTHN_ORIGINS` its exact address. Passkeys made for one host name do not work on another.

## Authenticator apps

Any app that reads a standard `otpauth` QR code. Codes depend on the clock, so the server's and
phone's time must be right.

## Voice input

The browser's speech recognition, where it exists. It only fills the text box. Some browsers send
the audio to their maker to recognise it.

## Web hosting

**Vercel** ([vercel.json](../vercel.json)): sets security headers, forwards `/api` to the API with
`PROXY_SECRET`, and serves the app for every other address. Live updates connect to the API
directly.

**nginx** ([nginx.conf](../frontend/nginx.conf)): used by the Docker image; forwards
`/api` and `/ws`.

## API hosting

**Render** ([render.yaml](../render.yaml)) builds the [Dockerfile](../backend/Dockerfile) and checks `/`.
The container also has its own health check. Run one instance.

## Business app

`VITE_CASHFLOW_URL`, set when the web app is built, adds a link on the sign-in page and menu to a
separate app for businesses. It opens in a new tab and carries nothing about the visitor: no
shared accounts, data or sign-in.

## Development services

| Service | What it does |
| --- | --- |
| [GitHub Actions](../.github/workflows/ci.yml) | Both apps: API tests, web lint and build, browser tests, the two together in Compose, secret scan |
| Dependabot | Weekly minor and patch updates for Maven and npm (grouped), monthly for Docker images and actions. New major versions are not proposed: they are moved by hand |
| gitleaks | Secret scan; test dummy keys are allowed in `.gitleaks.toml` |
| k6 | [Load test](../loadtest/README.md) for a staging copy |

AI coding tool connections are in [MCP.md](MCP.md).
