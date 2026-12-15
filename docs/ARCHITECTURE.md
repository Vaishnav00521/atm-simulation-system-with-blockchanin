# Architecture

## The system

```
                         Browser: React app (Vite)
                               │            ▲
               HTTPS  /api/*   │            │  STOMP over WebSocket  /ws
                               ▼            │
              web host (Vercel rewrite, nginx, or the Vite proxy)
                               │
                               ▼
                      Spring Boot API (one instance)
                        │           │            │
                        ▼           ▼            ▼
                   PostgreSQL   checkpoint    Gemini API
                                file          (optional)
```

The web host forwards `/api` to the API, so that to the browser they are one site and the
sign-in cookie is first-party. The WebSocket goes through the same proxy locally and in Docker;
on Vercel the browser connects to the API directly.

## Technology

| Layer | Choice |
| --- | --- |
| API | Java 21, Spring Boot 3.5, Spring Security, Spring Data JPA and JDBC |
| Database | PostgreSQL 17, schema owned by Flyway |
| Tokens and factors | jjwt, Yubico `webauthn-server-core`, `googleauth`, BCrypt |
| Limits and documents | bucket4j, PDFBox |
| Web app | React 19, Vite 7, Tailwind 3, TanStack Query, axios, i18next, STOMP.js |
| Tests | JUnit with Testcontainers, Playwright, k6 |

## Repository layout

```text
atm-blockchain/
├── backend/                 Spring Boot API
│   ├── src/main/java/…      code, one package per feature
│   ├── src/main/resources/  settings, assistant messages, migrations (db/migration/)
│   ├── src/test/            API tests, in the same feature packages
│   ├── db/init/             creates the application's database account
│   ├── Dockerfile
│   └── pom.xml, mvnw
├── frontend/                React web app
│   ├── src/                 api, components, context, hooks, i18n, lib, pages
│   ├── e2e/                 browser tests
│   └── Dockerfile, nginx.conf
├── docs/                    documentation
├── loadtest/                k6 test for a staging copy
├── scripts/                 encrypted backup and restore
├── docker-compose.yml       the whole application on one machine
└── .env.example             settings; copy to .env
```

The Java package is still called `atm_blockchain`; there is no blockchain code left in it.

## Server packages

Under `backend/src/main/java/com/global/atm_blockchain/`, one package per feature. Each holds its
endpoints, logic, entities and data access together.

| Package | Responsibility |
| --- | --- |
| `account` | Users, accounts, money rules, registration, limits, freezing payments, your own limits and dashboard figures |
| `auth` | Sessions, tokens, passkeys, TOTP, approvals, rate limits, known devices |
| `payment` | `PaymentService`, **the only code that changes balances**, and transaction history |
| `schedule` | Scheduled payments, the notice before a run, skipping a run, offers to make repeats a schedule |
| `notice` | Notices about what the account will do or did |
| `insights` | The monthly summary |
| `ledger` | Writing the hash chain, verifying it, checkpoints, setup checks |
| `fraud` | Alerts |
| `audit` | Audit log |
| `crypto` | Column encryption |
| `assistant` | Lisa and the model client |
| `realtime` | WebSocket configuration and balance change messages |
| `export` | CSV statement and PDF receipt |
| `admin` | Administrator endpoints |
| `config` | Security filters, CORS, HTTPS, request size, typed settings |
| `common` | Errors, paging, request ids, the visitor's address, health |

## Web app structure

| Path under `frontend/src/` | Responsibility |
| --- | --- |
| `api/` | axios client, token refresh, queries, error text, downloads |
| `context/` | Who is signed in, display preferences |
| `pages/` | One file per route |
| `components/` | Panels and dialogs: `assistant`, `layout`, `payments`, `security`, `session`; shared parts in `ui` |
| `design/` | Colour, type and motion tokens; focus trap |
| `scenes/` | The 3D scene on the sign-in page, its still poster, and the rule for which one shows |
| `hooks/` | Approval, passkeys, idle timeout, privacy shield, live updates |
| `i18n/` | Language setup and translations |
| `lib/` | Formatting amounts and times |

Server data is held by TanStack Query. The access token is held in memory only. `three` is in its
own chunk, fetched only when the sign-in page is allowed to draw in 3D; `npm run check:size
--workspace=frontend` fails the build if the first download, the fonts or that chunk grow past
their budgets. The look and the motion rules are in [DESIGN.md](DESIGN.md).

## How a request is handled

1. **Flood limit** by address, before anything else is done. Blocked addresses are turned away
   from signing in here, and failed sign-ins are counted.
2. **HTTPS check** (production), request size limit, request id.
3. **JWT filter**: signature, issuer, audience, expiry, a live session, the same address. The role
   is read from the database, not from the token.
4. **Spring Security**: public paths, `/api/admin/**` for administrators, everything else signed in.
5. **Rate limits** per address and per account for the endpoint group.
6. **Controller**, then a service.
7. Errors leave as `application/problem+json` with a request id.

## How money moves

`PaymentService.execute` does everything in one database transaction:

```
claim the Idempotency-Key      (a duplicate waits here, then receives the first result)
find the recipient
SELECT ... FOR UPDATE          (accounts in id order, so opposite transfers cannot deadlock)
check the 24h and 7d limits
check the balance
save the transaction
consume the approval           (one UPDATE that matches user, action, amount and recipient)
raise a large-amount alert
update balances
write the audit event
append two ledger entries      (locks the head of the chain; done last to hold it briefly)
commit
```

Anything that fails rolls all of it back. A refusal is then written to the audit log in its own
transaction. After the commit, both parties are told over the WebSocket.

## Integrity

- **Double entry.** Each movement has two rows that add to zero. A deferred constraint trigger
  refuses a commit where they do not.
- **Hash chain.** Each entry's SHA-256 covers its fields and the previous entry's hash.
- **Least privilege.** Migrations run as the owner; the API signs in as a user that cannot update,
  delete or truncate the ledger, transactions or audit log. Triggers refuse it too.
- **Verification.** A job (every 15 minutes, and 30 seconds after start) recomputes the chain,
  checks every balance, and appends the latest hash to a file outside the database.

Table details are in [DATABASE.md](DATABASE.md).

## Background work

| Job | When |
| --- | --- |
| Ledger verification and checkpoint | 30 s after start, then every `LEDGER_VERIFY_INTERVAL` |
| Due standing orders | Every 60 s |
| Expired sessions removed | Hourly |

## Decisions and their cost

| Decision | Why | Cost |
| --- | --- | --- |
| PostgreSQL ledger instead of a blockchain | One operator, so a chain of hashes and database rules give the integrity needed without fees or wallets | Integrity rests on the operator plus the outside checkpoint |
| One hash chain | Simple to verify, one order for everything | Payments are written one at a time |
| Row locks, not optimistic retries | Predictable under contention | Requests queue on a busy account |
| Refresh token in a cookie, access token in memory | Script cannot read the long-lived token | Needs the `/api` rewrite and a CSRF token |
| Rate limits and challenges in memory | No extra service to run | One API instance only |
| Assistant has no tools | A model can never move money | It can only answer |
