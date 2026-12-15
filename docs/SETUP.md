# Setup

## What you need

| Tool | Version | For |
| --- | --- | --- |
| Docker | recent | Database, the full stack, API and browser tests |
| JDK | 21 or newer | The API |
| Node.js | 20.19 or newer (CI uses 22) | The web app |
| bash and gpg | | Backup scripts (Git Bash on Windows has both) |

## 1. Settings file

```bash
cp .env.example .env
```

Fill in at least:

```bash
DB_OWNER_PASSWORD=   # openssl rand -hex 24
DB_PASSWORD=         # openssl rand -hex 24   (a different one)
JWT_SECRET=          # openssl rand -base64 48
VAULT_AES_KEY=       # openssl rand -base64 32
```

`.env` is ignored by Git. Never commit it.

For development only the two database passwords are required: a missing `JWT_SECRET` or
`VAULT_AES_KEY` is replaced by a random one for that run. A random vault key means values
encrypted in one run cannot be read in the next, so set it if you keep your database.

## 2a. Run everything in Docker

```bash
docker compose up --build
```

Open <http://localhost:5173> and register. This starts PostgreSQL, the API (port 8081) and the web
app (port 5173), all bound to this machine only.

```bash
docker compose ps           # state and health
docker compose logs -f backend
docker compose down         # stop, keep the data
docker compose down -v      # stop and DELETE the data
```

### Both apps together

```bash
node scripts/integration-env.mjs     # adds the values .env is missing; prints none of them
docker compose -f docker-compose.integration.yml up --build
```

The Demo Bank is on <http://localhost:8000>, Dueflow on <http://127.0.0.1:8001>, linked to each other and
behind one gateway ([INTEGRATION.md](INTEGRATION.md#running-together-locally-built)). It uses its own
containers and data, so the two separate set-ups above can stay as they are. The values the script adds
are `CASHFLOW_DB_PASSWORD`, `OTP_PEPPER`, `BANK_TO_CASHFLOW_SECRET` and `CASHFLOW_TO_BANK_SECRET`, plus the
bank's own four if they are missing. To test it: `node --test scripts/integration-test/stack.test.mjs`. To watch the whole thing in real browsers and save screenshots:
`node scripts/integration-test/tour.mjs`. In the bank, the screens are under the menu place "Dueflow link"; in Dueflow, the code goes into Settings, "Demo Bank link".

## 2b. Run for development

```bash
docker compose up -d db     # PostgreSQL on localhost:5432
cd backend && ./mvnw spring-boot:run   # API on http://localhost:8081
npm install && npm run dev  # web app on http://localhost:5173
```

On Windows use `mvnw.cmd` instead of `./mvnw`. The API reads `.env` from the project root, one
level above `backend/`. The web dev server forwards `/api` and `/ws` to port 8081.

If port 5432 is taken, set `DB_PORT` in `.env`.

## 3. First steps in the app

1. Register. The account starts with play money.
2. In **Settings → Security & MFA**, add a passkey or an authenticator app. Money cannot leave
   the account without one.
3. To try a transfer, register a second user in another browser profile.

### Make an administrator

Register the account, set `ADMIN_USERNAME=<that name>` and restart the API. Only one account is
the administrator; changing the name demotes the previous one.

## Profiles

| Profile | Effect |
| --- | --- |
| `local` (default) | Reads `.env`, plain HTTP, play money and deposits |
| `prod` | Secrets required, HTTPS required, exact CORS origins |
| `demo` | New accounts get play money and deposits are allowed |

`SPRING_PROFILES_ACTIVE=prod,demo` is a public demonstration.

## Settings

All are environment variables. With the `local` profile the API also reads `.env`
([.env.example](../.env.example) lists them).

### Required in production

| Variable | Meaning |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `prod`, and `demo` for play money |
| `JWT_SECRET` | Signs access tokens. Base64 of 32 or more random bytes |
| `VAULT_AES_KEY` | Encrypts sensitive columns. Base64 of exactly 32 bytes |
| `DB_URL` | For example `jdbc:postgresql://<host>/<database>?sslmode=verify-full` |
| `DB_USER`, `DB_PASSWORD` | The application's account, `atm_app` |
| `DB_OWNER_USER`, `DB_OWNER_PASSWORD` | The owner; only migrations use it |
| `CORS_ALLOWED_ORIGINS` | Exact web app addresses: `https`, no wildcard or path |
| `WEBAUTHN_RP_ID`, `WEBAUTHN_ORIGINS` | Host name and address of the web app, for passkeys |

### Optional

| Variable | Default | Meaning |
| --- | --- | --- |
| `APP_CURRENCY` | `INR` | Cannot be changed once accounts exist |
| `DEMO_OPENING_BALANCE` | `100000.00` | Play money for a new account |
| `DAILY_WITHDRAWAL_LIMIT` | `50000.00` | Money out per 24 hours |
| `WEEKLY_WITHDRAWAL_LIMIT` | `200000.00` | Money out per 7 days |
| `LEDGER_CHECKPOINT_FILE` | `data/ledger-checkpoints.log` | Put it on a disk that survives restarts |
| `LEDGER_VERIFY_INTERVAL` | `PT15M` | How often the ledger is checked |
| `FRAUD_LARGE_AMOUNT` | `25000.00` | A payment out from this amount raises an alert |
| `FRAUD_REPEATED_FAILURES` | `5` | Refusals that raise an alert |
| `FRAUD_FAILURE_WINDOW` | `PT15M` | …within this time |
| `ADMIN_USERNAME` | empty | The administrator |
| `PROXY_SECRET` | empty | Behind Vercel: the same random value on both sides |
| `TRUSTED_PROXIES` | loopback and private ranges | Proxies whose `X-Forwarded-For` is believed |
| `AUTH_COOKIE_SAMESITE`, `AUTH_COOKIE_PARTITIONED` | `Strict`, `false` | Change only without the `/api` rewrite |
| `GEMINI_API_KEY` | empty | Lets the assistant answer free-form questions |
| `GEMINI_MODEL` | `gemini-3.8-flash` | |
| `CONTROLS_FREEZE` | `true` | Freezing payments. Off stops new freezes; one already set holds and can be lifted |
| `CONTROLS_OWN_LIMITS` | `true` | Limits below the bank's. Off stops new ones; one already set holds |
| `CONTROLS_NOTICES` | `true` | Notices, the note a day before a scheduled payment, and skipping one run |
| `CONTROLS_INSIGHTS` | `true` | The monthly summary, and offers to turn repeating payments into schedules |
| `CONTROLS_LISA_EXPLAINS` | `true` | Lisa's answers on limits and the month, and the extra figures she is given |
| `INTEGRATION_ENABLED` | `false` | The link to the Cashflow Platform ([INTEGRATION.md](INTEGRATION.md)). Off, its endpoints are 404 and nothing is queued |
| `CASHFLOW_SERVICE_URL` | empty | Address of the Cashflow API. `https` in production |
| `BANK_TO_CASHFLOW_SECRET` | empty | Signs what the bank sends. Base64 of at least 32 random bytes; the same value as in the Cashflow Platform |
| `CASHFLOW_TO_BANK_SECRET`, `CASHFLOW_TO_BANK_SECRET_PREVIOUS` | empty | Checks what the Cashflow Platform sends; the old value while changing it |
| `INTEGRATION_MAX_ATTEMPTS` | `8` | Tries before an event moves to the dead letters |
| `INTEGRATION_RECONCILE_CRON` | `0 0 2 * * *` | When yesterday is compared with the Cashflow Platform, India time |
| `INTEGRATION_ALLOW_PLAIN_HTTP` | `false` | Lets production call an `http://` Cashflow address. Only for a private network (the local Docker stack); logs a warning |
| `VAULT_KEY_VERSION`, `VAULT_AES_KEY_PREVIOUS` | `1`, empty | For changing the key |
| `PORT` | `8081` | API port |
| `MAX_CONNECTIONS` | `10000` | Open connections; a signed-in person uses about two |
| `DB_POOL_SIZE` | `10` | Database connections; keep below the database's limit |
| `DB_PORT`, `DB_NAME`, `DB_SHARED_BUFFERS` | `5432`, `atm`, `512MB` | Docker Compose |
| `APP_RATELIMIT_*` | | See [API.md](API.md#rate-limits) |
| `APP_ATTACKGUARD_STRIKES` | `20` | Strikes that block an address; `0` switches blocking off |
| `APP_ATTACKGUARD_WINDOW`, `APP_ATTACKGUARD_BLOCK`, `APP_ATTACKGUARD_MAXBLOCK` | `10m`, `15m`, `24h` | Counting time, first block, longest block |
| `APP_AUTH_REFRESHTOKENTTL` | `10m` | Idle timeout of a session |

### Web app build

| Variable | Meaning |
| --- | --- |
| `VITE_API_URL` | API address; empty when `/api` is forwarded |
| `VITE_WS_URL` | Live update address (`wss://<api>/ws`) |
| `VITE_CASHFLOW_URL` | Address of the separate business app; empty shows no link |

## Changing the encryption key

Put the current key in `VAULT_AES_KEY_PREVIOUS`, a new one (`openssl rand -base64 32`) in
`VAULT_AES_KEY`, raise `VAULT_KEY_VERSION` by one and restart. Every stored value is rewritten
with the new key at startup, after which the previous key can be removed. Keep it for as long as
you keep backups made before the change.

A database from before keys were Base64 (the key was 16, 24 or 32 characters) moves over the
same way: the old characters go in `VAULT_AES_KEY_PREVIOUS`, and the version stays 1.

## Deploying

A push to `main` deploys wherever the hosting is connected to the repository, so treat a merge as
a release.

1. **Database.** PostgreSQL 17, hosted or your own. Create the application account once, as the
   owner, before the first start:

   ```bash
   APP_DB_PASSWORD='<a new password>' psql "<owner connection string>" -f backend/db/init/01-app-user.sql
   ```

   Migrations run at startup. This version starts with an empty database: nothing is carried over
   from the MySQL database of earlier versions.
2. **API.** [render.yaml](../render.yaml) describes a Render service built from the
   [Dockerfile](../backend/Dockerfile); any container host works. Run **one instance**. Set the required
   variables above.
3. **Checkpoints.** A host that empties its disk on each deploy loses the checkpoint file. Attach
   a persistent disk and point `LEDGER_CHECKPOINT_FILE` at it.
4. **Web app.** [vercel.json](../vercel.json) builds on Vercel and forwards `/api` to the API, so
   that cookies are first-party. Set `PROXY_SECRET` in Vercel and in the API to the same value,
   or every visitor seems to come from Vercel and they share one rate limit. For your own API,
   change its address in both `vercel.json` files (root and `frontend/`) and set
   `VITE_WS_URL`.
5. **Backups.** Schedule them: [BACKUP_AND_RESTORE.md](BACKUP_AND_RESTORE.md).
6. **Check.** Register, make a payment, then run `GET /api/admin/ledger/verify`. Confirm that the
   Account Activity screen shows your own address, not the proxy's: otherwise every visitor shares
   one rate limit and one block. Until it does, set `APP_ATTACKGUARD_STRIKES=0`.

Problems starting up are listed in [DEBUGGING.md](DEBUGGING.md).
