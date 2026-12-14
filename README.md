# Global ATM

A demonstration bank with a cash-machine style web interface: deposits, withdrawals and
transfers on a PostgreSQL ledger, scheduled payments, statements and an assistant.

**The money is simulated.** It is built the way a real system would be, but it is not one:
see [Limitations](#limitations).

## How it fits together

```
React app (Vite) ──HTTPS──▶ Spring Boot API ──▶ PostgreSQL
       ▲                        │
       └──── STOMP /ws ─────────┘
```

- **The ledger is double entry.** Every movement of money is one transaction with two ledger
  entries that add up to zero, written under row locks and protected by an `Idempotency-Key`
  against being sent twice. A balance cannot go negative: the database refuses it.
- **The ledger is a hash chain.** Each entry holds the SHA-256 hash of the one before it. A job
  checks the chain and every balance, and writes the latest hash to a file outside the database,
  so that even a rewritten chain shows.
- **The application cannot rewrite history.** Migrations run as the database owner. The API signs
  in as `atm_app`, which may add to the ledger and audit log but not change or delete them.
- **The browser is told, not polled.** Balance changes arrive over a WebSocket.

| Path | Contents |
| --- | --- |
| `src/` | The API: Java 21, Spring Boot 3.5, Flyway migrations, tests |
| `atm-global-frontend/` | The web app: React 19, Vite, TanStack Query, browser tests in `e2e/` |
| `db/init/` | Creates the application's database account |
| `loadtest/` | A [k6 test for a staging copy, and an older generator](loadtest/README.md) |
| `docs/` | Plans and the security audit prompt |

## Run it

### Everything in Docker

Needs Docker. Starts PostgreSQL, the API and the web app.

```bash
cp .env.example .env   # set DB_OWNER_PASSWORD, DB_PASSWORD, JWT_SECRET and VAULT_AES_KEY
docker compose up --build
```

Open <http://localhost:5173> and register. New accounts receive play money.
`docker compose down` keeps the data; `docker compose down -v` deletes it.

### For development

Needs JDK 21 or newer, Node.js 20.19 or newer, and Docker for the database.

```bash
docker compose up -d db     # PostgreSQL on localhost:5432
./mvnw spring-boot:run      # API on http://localhost:8081
npm install && npm run dev  # web app on http://localhost:5173
```

With the default `local` profile the API reads the two database passwords from `.env`; other
missing secrets are replaced by random ones for that run.

## Settings

Settings are environment variables. With the `local` profile the API also reads `.env`
([.env.example](.env.example) lists them).

| Variable | Needed | Meaning |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | in production | `prod` for required secrets; add `demo` for play money and deposits, which are refused without it. Default `local` |
| `JWT_SECRET` | prod | Signs access tokens. Base64 of 32 or more random bytes |
| `VAULT_AES_KEY` | prod | Encrypts sensitive columns with AES-256. Base64 of exactly 32 bytes |
| `VAULT_KEY_VERSION` | when changing the key | Stored with every value, default 1 |
| `VAULT_AES_KEY_PREVIOUS` | when changing the key | The old key; data is re-encrypted at startup ([below](#changing-the-encryption-key)) |
| `DB_URL` | prod | For example `jdbc:postgresql://<host>/<database>?sslmode=verify-full` |
| `DB_USER`, `DB_PASSWORD` | yes | The application's account, `atm_app` |
| `DB_OWNER_USER`, `DB_OWNER_PASSWORD` | yes | The account that owns the database; only the migrations use it |
| `APP_CURRENCY` | no | Default `INR`. Cannot be changed once accounts exist |
| `DEMO_OPENING_BALANCE` | no | Play money for a new account, default 100000.00 |
| `DAILY_WITHDRAWAL_LIMIT`, `WEEKLY_WITHDRAWAL_LIMIT` | no | Money out per 24 hours and 7 days, default 50000.00 and 200000.00 |
| `LEDGER_CHECKPOINT_FILE` | no | Where the latest ledger hash is kept. Use a disk that survives restarts |
| `LEDGER_VERIFY_INTERVAL` | no | How often the ledger is checked, default `PT15M` |
| `FRAUD_LARGE_AMOUNT` | no | A payment out from this amount up raises an alert, default 25000.00 |
| `FRAUD_REPEATED_FAILURES`, `FRAUD_FAILURE_WINDOW` | no | So many refused attempts in this time raise one, default 5 in `PT15M` |
| `PORT` | no | API port, default 8081 |
| `MAX_CONNECTIONS` | no | Connections the API holds open, default 10000. Each signed-in person uses about two |
| `DB_POOL_SIZE` | no | Database connections, default 10. Keep below what the database allows |
| `CORS_ALLOWED_ORIGINS` | prod | Exact addresses of the web app: `https`, no wildcard or path. Anything else stops the start |
| `WEBAUTHN_RP_ID`, `WEBAUTHN_ORIGINS` | prod | Host name and address of the web app, for passkeys |
| `PROXY_SECRET` | behind Vercel | A random value set on both Vercel and the API, so that visitors' addresses are believed |
| `ADMIN_USERNAME` | no | The administrator's account. Register it first, then set this and restart |
| `AUTH_COOKIE_SAMESITE`, `AUTH_COOKIE_PARTITIONED` | no | Default `Strict` and `false`, right when `/api` is forwarded as below |
| `TRUSTED_PROXIES` | no | Proxies whose `X-Forwarded-For` header is believed |
| `GEMINI_API_KEY`, `GEMINI_MODEL` | no | Lets the assistant answer free-form questions. Default model `gemini-3.8-flash` |
| `VITE_WS_URL` | for your own deployment | Address of the live-update socket (`wss://<api>/ws`), set when the web app is built |
| `VITE_CASHFLOW_URL` | no | Address of the separate [business app](docs/LINKING_PLAN.md). When set at build time, the sign-in page and menu link to it |

Raise `MAX_CONNECTIONS` only with the server's memory. How many people one server holds has not
been measured on this version; see [the load tests](loadtest/README.md).

### Changing the encryption key

Put the current key in `VAULT_AES_KEY_PREVIOUS`, a new one (`openssl rand -base64 32`) in
`VAULT_AES_KEY`, raise `VAULT_KEY_VERSION` by one and restart. Every stored value is rewritten
with the new key at startup, after which the previous key can be removed. Keep it for as long as
you keep backups made before the change.

A database from before keys were Base64 (the key was 16, 24 or 32 characters) moves over the
same way: the old characters go in `VAULT_AES_KEY_PREVIOUS`, and the version stays 1.

## Backups

[scripts/backup.sh](scripts/backup.sh) writes an encrypted dump, and
[scripts/restore.sh](scripts/restore.sh) restores it into a new database and checks the ledger.
[docs/BACKUP_AND_RESTORE.md](docs/BACKUP_AND_RESTORE.md) has the steps and what was tested.

## Deploying

- **API:** [render.yaml](render.yaml) describes a Render service built from the
  [Dockerfile](Dockerfile). Any host that runs a container works.
- **Web app:** [vercel.json](vercel.json) builds it on Vercel and forwards `/api` to
  `https://global-atm-backend.onrender.com`, so that the cookies are first-party. Set
  `PROXY_SECRET` in Vercel and in the API to the same random value: without it, every visitor
  seems to come from Vercel's addresses and they share one rate limit. Live updates connect to
  the API directly. For another API, change the address in both `vercel.json` files and set
  `VITE_WS_URL`.
- **Database:** PostgreSQL 17 (or a hosted one such as Neon). Create the application's account
  once, as the owner, before the first start:

  ```bash
  APP_DB_PASSWORD='<a new password>' psql "<owner connection string>" -f db/init/01-app-user.sql
  ```

  Migrations run at startup. This version starts with an empty database: nothing is carried over
  from the MySQL database of earlier versions, which is left as it is.
- **Ledger checkpoints:** a host whose disk is emptied on each deploy (Render's default) loses
  the checkpoint file. Attach a persistent disk and point `LEDGER_CHECKPOINT_FILE` at it.

## Security

- Passwords have at least 10 characters and are stored with BCrypt. TOTP two-factor sign-in
  with recovery codes, and passkeys, are optional for signing in.
- **Money leaves only with an approval.** Each withdrawal, transfer and new standing order is
  approved with a passkey, or an authenticator code where there is none. The approval names the
  amount and recipient and works once. An account with neither can sign in and deposit only.
  Adding or removing a factor needs an approval from an existing one.
- Access tokens last 10 minutes and are kept in memory only. The refresh token is an HttpOnly,
  `SameSite=Strict` cookie that changes on every use; reusing an old one ends the session.
  Requests that use it must also carry the session's CSRF token.
- One account, named by `ADMIN_USERNAME`, may check the ledger (`GET /api/admin/ledger/verify`)
  and read every alert (`GET /api/admin/alerts`).
- Sensitive changes ask for the password again, including a password change, which ends every
  session. The screen locks after five idle minutes.
- Sign-in, password and code, payment and assistant requests are rate limited.
- **Fraud alerts** are raised for large payments, a sign-in from a new browser and repeated
  refusals, on the Alerts screen. They inform; limits and approvals are what block.
- Money out is capped per 24 hours and per week (INR 50,000 and 2,00,000 by default), checked
  inside the same database transaction that moves the money.
- Account numbers and TOTP secrets are encrypted in the database with AES-256-GCM, each value
  marked with the version of its key.
- Sign-ins, failures, payments and changes to settings are written to an audit log that the
  application can add to but not change. Each user can read their own.
- The assistant is read-only: it is given no tools, cannot prepare or make a payment, and
  is told only the signed-in user's balance. The key is sent in a header.
- The API and the web app both send a Content Security Policy. In production the API refuses
  plain HTTP, and the web host sends HSTS and the other headers in [vercel.json](vercel.json).
- No secrets are kept in the source; CI scans for them.

## Limitations

- All money is simulated: deposits and cash dispensing are pretend.
- No identity checks, card networks or bank connections.
- One hash chain covers the whole ledger, so money is written one payment at a time.
- The checkpoint file protects against changes to the database only. Someone who controls both
  the server and the database can rewrite both.
- Rate limits and pending passkey challenges are held in memory, so run one instance of the API.
- Someone who loses their only passkey can still sign in with the password, but cannot move
  money: nobody can remove the passkey for them yet. Adding an authenticator app too avoids this.
- Translations other than English have not been checked by native speakers.

## Tests

```bash
./mvnw verify                  # API; needs Docker, for a throwaway PostgreSQL
npm run lint --workspace=atm-global-frontend && npm run build

./mvnw package -DskipTests     # then the browser tests, which also need Docker:
cd atm-global-frontend && npx playwright install chromium && npm run test:e2e
```

The API tests run against a real PostgreSQL. Among other things they check that:

| Check | Tests |
| --- | --- |
| 100 withdrawals at once never overdraw an account | `ConcurrentRequestsTest`, `ConcurrentPaymentsTest` |
| A request sent many times is charged once | `ConcurrentRequestsTest`, `PaymentEndpointTest` |
| The daily and weekly limits hold (the daily one also under concurrency) | `PaymentEndpointTest`, `ConcurrentPaymentsTest` |
| One user cannot read or use another's account | `OtherAccountsTest`, `ScheduleEndpointTest`, `ExportTest` |
| Refresh tokens, approvals and codes work once | `SessionTest`, `ApprovalTest`, `TwoFactorTest` |
| An edited or removed ledger row fails verification | `LedgerChainTest` |

Load testing is separate, and only for a [staging copy](loadtest/README.md).

## Author

Vaishnav
