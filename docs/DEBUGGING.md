# Debugging

## Where to look

| What | How |
| --- | --- |
| API log | The terminal, or `docker compose logs -f backend` |
| Request that failed | Take `requestId` from the error (or the `X-Request-Id` header) and search the log for it |
| What a user did | `audit_log`, or the Account Activity screen |
| Browser | Developer tools: Network and Console |
| Database | `docker compose exec db psql -U atm_owner -d atm` |
| Browser test failure | `npx playwright show-trace <trace.zip>`; in CI, the `playwright-report` artifact |

SQL logging: `LOGGING_LEVEL_ORG_HIBERNATE_SQL=DEBUG`.

## The API does not start

| Message | Fix |
| --- | --- |
| `JWT_SECRET is not set` / `VAULT_AES_KEY is not set` | Set it; `prod` requires both |
| `VAULT_AES_KEY must be Base64 of exactly 32 bytes` | `openssl rand -base64 32` |
| `VAULT_AES_KEY does not match the data in this database` | Use the key this data was written with, or give the old one as `VAULT_AES_KEY_PREVIOUS` |
| `CORS_ALLOWED_ORIGINS must list exact https origins` | No `http`, wildcard, path or trailing slash |
| `The sign-in cookie must be Secure` | Remove `APP_AUTH_COOKIE_SECURE=false` in production |
| `The database account of the application (DB_USER) can change …` | `DB_USER` is the owner or a superuser. Use `atm_app` |
| `This database keeps money in …, but APP_CURRENCY is …` | Set the currency back |
| Password authentication failed | Database passwords differ from those the volume was first created with |
| Connection refused | Database not running, or wrong `DB_PORT` |
| Port 8081 already in use | Another API is running; stop it or set `PORT` |
| Flyway checksum mismatch | An applied migration was edited. Restore it and add a new one |
| Schema validation failed | Entity and migration disagree |

## Build problems

- **`Unresolved compilation problems` at run time.** An editor's compiler left broken classes in
  `backend/target/`. In `backend/`, run `./mvnw clean package`.
- **Tests cannot start a container.** Docker is not running.
- **Browser tests fail to start.** Ports 8081 or 5173 are in use (often an old `node` or `java`
  process, or the Compose stack), or the jar was not built.
- **Browser tests show old behaviour.** Rebuild in `backend/`: `./mvnw package -DskipTests`.

## Sign-in problems

| Symptom | Cause and fix |
| --- | --- |
| Signed out on every reload | The refresh cookie is not kept: plain HTTP with a `Secure` cookie, or the web app calls the API on another site without forwarding `/api` |
| `Missing or wrong X-CSRF-Token header` | The `atm_csrf` cookie is missing or stale; sign in again |
| `401` after changing network (API clients) | An access token is tied to the address it was issued to. Call refresh; the web app does this itself |
| Codes always rejected | Clock wrong on phone or server; or the code was already used, so wait for the next |
| Passkey prompt fails | `WEBAUTHN_RP_ID` / `WEBAUTHN_ORIGINS` do not match the address bar. Use `localhost`, not `127.0.0.1` |
| `Too many requests` | Wait for `Retry-After`; locally, restart the API to reset counts |
| `Too many suspicious requests from your network` | The address is blocked (see [SECURITY.md](SECURITY.md#blocking-attacking-addresses)). Wait, or restart the API. The audit log has `ADDRESS_BLOCKED` with the reason |
| Signed out after about ten minutes away | The idle timeout. An API client must call `keep-alive` |
| Everyone shares one rate limit | `PROXY_SECRET` or `TRUSTED_PROXIES` not set behind a proxy |

A request from this machine counts as coming from a trusted proxy, so a made-up
`X-Forwarded-For` is believed in local testing. That is expected.

## Payment problems

| Answer | Meaning |
| --- | --- |
| `400` about `Idempotency-Key` | Header missing or has other characters |
| `403 APPROVAL_REQUIRED` | No `X-Approval` |
| `403 APPROVAL_SETUP_REQUIRED` | The account has no passkey or authenticator |
| `403 APPROVAL_INVALID` | Expired, already used, or for a different amount or recipient |
| `403 Deposits are switched off` | Not in demonstration mode |
| `409` about the key | Same key, different request: make a new key |
| `409 The account is busy` | Retry with the **same** key |
| `422` | Not enough money |
| `429 VELOCITY_LIMIT_EXCEEDED` | Daily or weekly limit |

Stuck on **Processing**: no definite answer arrived. Check the history before doing anything;
pressing again reuses the key.

**A standing order stopped or skipped:** look for `SCHEDULE_FAILED` or a `_FAILED` event in the
audit log. Schedules run on the server's clock.

## Balance does not update on screen

The status shows **Connecting**: the WebSocket is not connected. Check that `/ws` is forwarded, or
that `VITE_WS_URL` is right, and that the user has fewer than 10 open connections. Refresh still
works.

## Assistant says it is unavailable

The log has `Assistant unavailable:` with the reason: no key, an HTTP status (wrong key, retired
model, quota) or a network failure.

## `LEDGER VERIFICATION FAILED`

Treat it as serious.

1. **Do not change the database.** Stop taking payments if you cannot explain it at once.
2. Save the log line, the output of `GET /api/admin/ledger/verify` and the checkpoint file.
3. Take a [backup](BACKUP_AND_RESTORE.md) of the current state.
4. Compare the reported entry with earlier backups, restored into separate databases.

One ordinary explanation: an older backup was restored and the checkpoint file remembers newer
entries. See [BACKUP_AND_RESTORE.md](BACKUP_AND_RESTORE.md#the-checkpoint-after-restoring-an-older-backup).

## Windows notes

- `openssl` output can end in a carriage return when captured in a script.
- In Git Bash, do not export `MSYS_NO_PATHCONV=1` for a whole session; it breaks paths such as
  `/dev/null`.
- If PostgreSQL is installed on the machine it may hold port 5432; set `DB_PORT`.

## Reporting a bug

Give the steps, what you expected, what happened, the `requestId`, and the commit. Remove tokens,
passwords and keys. Security problems go privately: [SECURITY.md](SECURITY.md).
