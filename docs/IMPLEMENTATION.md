# Project implementation

How the blockchain layer was replaced by a PostgreSQL ledger, what each phase delivered, and what
is left. The work is on the `postgres-ledger` branch.

## Starting point and target

| Before | After |
| --- | --- |
| Web3j, a Solidity contract, ETH balances, Etherscan links | PostgreSQL double-entry ledger with a hash chain |
| MySQL | PostgreSQL 17 with Flyway |
| Sign-in without per-payment approval | Passkey or authenticator approval for every payment out |
| Assistant on a retired model | Read-only assistant, model named in a setting |

## Rules the work followed

- Report and plan before editing; approval between phases.
- A new branch; existing data never deleted or reset without asking.
- Tests run and a commit after each phase.
- No secrets in code or output; `.env.example` kept current.
- Ask when something is unclear.

## Phases

### Phase 1: database and ledger (commit `7a18c05`)
PostgreSQL schema with owner and application accounts, double entry, `SELECT … FOR UPDATE` in a
fixed order, idempotency keys, hash chain with a locked head, append-only triggers and grants,
verification job with an outside checkpoint. Web3 code removed from the server.

### Phase 2: sign-in (commit `ec4d3d7`)
BCrypt, 10 minute access tokens in memory, rotating refresh cookie with reuse detection, the
`/api` rewrite with CSRF protection, TOTP with encrypted secrets and recovery codes, passkeys,
approvals bound to amount and recipient, `USER` and `ADMIN` roles.

### Phase 3: protection (commit `4b2f69e`)
Daily and weekly limits inside the locked transaction, rate limits, fraud alerts, append-only
audit log, versioned AES-256-GCM keys, HTTPS and CORS checks, security headers, encrypted backups
with a tested restore.

### Phase 4: web app and assistant (commit `62f2f2e`)
Wallet and ETH screens removed; screens for factors, limits, history, failed payments and alerts;
Processing, Success and Failed states; privacy shield with touch and scroll; assistant made
read-only.

### Phase 5: tests and cleanup (commit `aef7232`)
Concurrency and cross-account tests, a k6 staging test, completed `.env.example`, unused code and
dependencies removed.

### After phase 5
The idle warning's "Logout Now" was fixed. Then: blocking of attacking addresses, a ten minute
idle timeout enforced by the server, and masking of setup keys, recovery codes and typed codes.

## Verification at the end of phase 5

| Check | Result |
| --- | --- |
| API tests | 175 of 175 passed |
| Web lint and build | Passed |
| Browser tests | 19 of 19 passed |
| Removing the row lock | The concurrency test failed, as it should (94 withdrawals got through instead of 10) |
| Secret scan of the staged changes | Nothing found |
| Docker Compose stack | Built and healthy |
| k6 staging test | Script accepted; **not run**, there is no staging copy |

## What "done" meant

| Condition | Proven by |
| --- | --- |
| All tests pass | The table above |
| 100 simultaneous withdrawals never overdraw | `ConcurrentRequestsTest` |
| A duplicate request charges once | `ConcurrentRequestsTest`, `PaymentEndpointTest` |
| Editing a ledger row fails verification | `LedgerChainTest` |

## What is left

| Item | Note |
| --- | --- |
| Merge and deploy | Not done. Follow [SETUP.md](SETUP.md#deploying) |
| Hosted database and backup storage | Accounts need to be created |
| Staging copy and the k6 run | Capacity is unmeasured until then |
| Choose the administrator | `ADMIN_USERNAME` |
| Translations | Review by native speakers; most screens are English only |
| Recovering a lost passkey | No way yet for someone to remove it for the user |
| Admin screens | API only |

## Adding to the project

See [FEATURE_DEVELOPMENT.md](FEATURE_DEVELOPMENT.md).
