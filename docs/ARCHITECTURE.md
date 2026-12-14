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

| Path | Contents |
| --- | --- |
| `src/main/java/com/global/atm_blockchain/` | The API |
| `src/main/resources/` | Settings per profile, assistant messages, migrations in `db/migration/` |
| `src/test/` | API tests |
| `atm-global-frontend/` | The web app; browser tests in `e2e/` |
| `db/init/` | Creates the application's database account |
| `scripts/` | Encrypted backup and restore |
| `loadtest/` | k6 staging test and an older generator |
| `docs/` | This documentation |

The Java package is still called `atm_blockchain`; there is no blockchain code left in it.

## Server packages

| Package | Responsibility |
| --- | --- |
| `controller` | HTTP endpoints. Read the user from the signed-in principal, validate, delegate |
| `dto` | Request and response shapes |
| `payment` | `PaymentService`, **the only code that changes balances**, and the limits |
| `ledger` | Writing the hash chain, verifying it, checkpoints, setup checks |
| `account` | Accounts, money rules, registration |
| `auth` | Sessions, tokens, passkeys, TOTP, approvals, rate limits, known devices |
| `security` | Audit log and column encryption |
| `fraud` | Alerts |
| `assistant` | Lisa and the model client |
| `realtime` | WebSocket configuration and balance change messages |
| `service` | Scheduled payments, PDF receipts, TOTP |
| `export` | CSV statement |
| `config` | Security filters, CORS, HTTPS, request size, typed settings |
| `common` | Error format, request ids, the visitor's address |
| `model`, `repository`, `exception` | Entities, data access, errors |

## Web app structure

| Path under `atm-global-frontend/src/` | Responsibility |
| --- | --- |
| `api/` | axios client, token refresh, queries, error text, downloads |
| `auth/` | Who is signed in |
| `pages/` | One file per route |
| `components/`, `components/security/` | Panels and dialogs |
| `hooks/` | Approval, passkeys, idle timeout, privacy shield, live updates |
| `locales/` | Translations |

Server data is held by TanStack Query. The access token is held in memory only.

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
