# API

Base address in development: `http://localhost:8081`. The web app calls `/api/...` on its own
address and the web host forwards it.

## Conventions

- JSON in and out. Request bodies are limited to 256 KiB.
- Every endpoint needs `Authorization: Bearer <access token>` unless marked **public**.
- The user is always taken from the token, never from the request.
- Every response has an `X-Request-Id` header.

### Headers

| Header | Used for |
| --- | --- |
| `Authorization` | Access token (10 minutes) |
| `Idempotency-Key` | Required on payments: 1 to 100 of `A-Z a-z 0-9 . _ : -`, new for each intended payment |
| `X-Approval` | The approval id for a payment out, a standing order or a security change |
| `X-CSRF-Token` | Required with the sign-in cookie; its value is the `atm_csrf` cookie |
| `Idempotent-Replayed` | Response: `true` when this is the earlier result |
| `X-RateLimit-Limit`, `X-RateLimit-Remaining`, `Retry-After` | Response: rate limits |

### Errors

Errors are `application/problem+json`:

```json
{
  "status": 422,
  "detail": "Insufficient INR balance.",
  "message": "Insufficient INR balance.",
  "requestId": "…",
  "code": "only on some errors"
}
```

| Status | Meaning |
| --- | --- |
| 400 | The request is not valid |
| 401 | Not signed in |
| 403 | Not allowed, a missing CSRF token, or an approval problem (`code` = `APPROVAL_REQUIRED`, `APPROVAL_SETUP_REQUIRED`, `APPROVAL_INVALID`) |
| 404 | Not found, including another user's item |
| 409 | Conflict: key reused for a different request, limit on items, account busy |
| 422 | Not enough money |
| 423 | Payments are frozen on the account (`PAYMENTS_FROZEN`) |
| 429 | Too many requests, or a withdrawal limit (`VELOCITY_LIMIT_EXCEEDED`) |
| 500 | Unexpected; quote the `requestId` |

## Status and configuration

| Method and path | Access | Returns |
| --- | --- | --- |
| `GET /` | public | `{status, message, environment}` |
| `GET /api/config` | public | `{currency, demoBalances, demoDeposits, controls: {freeze, ownLimits, notices, insights, integration}}`; `false` means the feature is switched off. `integration` is the link to the Cashflow Platform, off unless set up |

## Sign-up and sign-in

| Method and path | Access | Body | Returns |
| --- | --- | --- | --- |
| `POST /api/auth/register` | public | `{username, password, confirmPassword}` | Sign-in body and cookies |
| `POST /api/auth/precheck` | public | `{username}` | `{antiPhishingPhrase}` |
| `POST /api/auth/login` | public | `{username, password, totpCode?, recoveryCode?}` | Sign-in body; `202 {requiresTotp: true}` when a code is needed |
| `POST /api/auth/refresh` | public (cookie and CSRF) | | A new sign-in body |
| `POST /api/auth/keep-alive` | signed in | | `{active: true}`; restarts the idle time |
| `POST /api/auth/logout` | public (CSRF if the cookie is present) | | `{message}` |
| `POST /api/auth/logout-all` | signed in | | `{message, sessions}` |
| `POST /api/auth/step-up` | signed in | `{password}` or `{totpCode}` | `{confirmed: true}` |
| `PUT /api/auth/anti-phishing` | signed in | `{phrase, password}` | `{message}` |
| `POST /api/auth/password` | signed in | `{password, newPassword, code?}` | `{message}`; ends every session |

Sign-in body:

```json
{
  "token": "<access token>",
  "username": "asha",
  "status": "success",
  "antiPhishingPhrase": "…",
  "totpEnabled": false,
  "role": "USER"
}
```

A session ends 10 minutes after sign-in or the last `keep-alive`; `refresh` gives new tokens but
does not extend it. A client calls `keep-alive` while a person is using it.

Cookies set: `atm_refresh` (HttpOnly, path `/api/auth`), `atm_csrf` (readable), `atm_device`
(HttpOnly, path `/api/auth`).

## Passkeys

| Method and path | Access | Body | Returns |
| --- | --- | --- | --- |
| `POST /api/auth/webauthn/register/start` | signed in; `X-Approval` if a factor exists | `{password}` | Creation options and `ceremonyId` |
| `POST /api/auth/webauthn/register/finish` | signed in | `{ceremonyId, responseJson, label}` | `{id, label, createdAt, lastUsedAt}` |
| `POST /api/auth/webauthn/authenticate/start` | public | `{username}` | Request options and `ceremonyId` |
| `POST /api/auth/webauthn/authenticate/finish` | public | `{ceremonyId, responseJson}` | Sign-in body |
| `GET /api/auth/webauthn/credentials` | signed in | | List of passkeys |
| `POST /api/auth/webauthn/credentials/{id}/remove` | signed in, `X-Approval` | `{password}` | `{message}` |

At most 10 passkeys. A ceremony lasts 5 minutes.

## Authenticator app (TOTP)

| Method and path | Body | Returns |
| --- | --- | --- |
| `GET /api/totp/status` | | `{enabled, recoveryCodesLeft}` |
| `POST /api/totp/setup` | `{password}` (`X-Approval` if a passkey exists) | `{secret, qrUri}` |
| `POST /api/totp/verify-setup` | `{code}` | `{success, recoveryCodes}` |
| `POST /api/totp/disable` | `{password, code}` | `{success}` |
| `POST /api/totp/recovery-codes` | `{password, code}` | `{recoveryCodes}` |

## Approvals

An approval is for one action with exact terms, lasts 3 minutes and works once.

| Method and path | Body | Returns |
| --- | --- | --- |
| `GET /api/approvals/methods` | | `{passkey, totp}` |
| `POST /api/approvals/totp` | `{type, amount, recipient, cronExpression, code}` | `{approvalId, expiresInSeconds}` |
| `POST /api/approvals/passkey/start` | `{type, amount, recipient, cronExpression}` | Request options and `ceremonyId` |
| `POST /api/approvals/passkey/finish` | `{ceremonyId, responseJson}` | `{approvalId, expiresInSeconds}` |

`type` is `WITHDRAW`, `TRANSFER` or `CHANGE_SECURITY`. Send `cronExpression` when approving a
standing order.

## Payments

| Method and path | Body | Headers |
| --- | --- | --- |
| `POST /api/payments/deposit` | `{amount, currency?}` | `Idempotency-Key` |
| `POST /api/payments/withdraw` | `{amount, currency?}` | `Idempotency-Key`, `X-Approval` |
| `POST /api/payments/transfer` | `{amount, currency?, recipient}` | `Idempotency-Key`, `X-Approval` |

Amounts are above zero with at most two decimals. Deposits are refused unless the server is in
demonstration mode.

Response:

```json
{
  "id": 42,
  "reference": "TXN-…",
  "type": "TRANSFER",
  "direction": "OUT",
  "currency": "INR",
  "amount": 250.00,
  "status": "SUCCESS",
  "counterparty": "ravi",
  "timestamp": "2026-12-14T10:00:00Z",
  "balanceAfter": 99750.00
}
```

The same key with the same request returns the first result. The same key with a different
request is `409`.

A limit refusal also carries `dailyUsed`, `dailyLimit`, `weeklyUsed`, `weeklyLimit` and `currency`.

### Example

```bash
curl -X POST http://localhost:8081/api/payments/transfer \
  -H "Authorization: Bearer $TOKEN" \
  -H "Idempotency-Key: $(uuidgen)" \
  -H "X-Approval: $APPROVAL_ID" \
  -H "Content-Type: application/json" \
  -d '{"amount": "250.00", "recipient": "ravi"}'
```

## Reading your account

| Method and path | Query | Returns |
| --- | --- | --- |
| `GET /api/dashboard/metrics` | | `{balance, currency}` |
| `GET /api/limits` | | `{currency, dailyUsed, dailyLimit, weeklyUsed, weeklyLimit, bankDaily, bankWeekly, ownDaily, ownWeekly, pendingDaily, pendingWeekly, pendingAt}`; `dailyLimit` and `weeklyLimit` are the lower of the bank's and your own |
| `GET /api/notices` | `page`, `size` | `{notices: [{id, kind, detail, scheduleId, createdAt, readAt}], unseen}` |
| `POST /api/notices/{id}/read` | | `{read: true}`; another person's notice is 404 |
| `GET /api/insights/monthly` | `month` (`2026-12`, default this month) | `{month, currency, moneyIn, moneyOut, net, byType, topCounterparties, previous, inChange, outChange}`; 400 for a month that is not `YYYY-MM`, is before 2000 or is more than a month ahead |
| `GET /api/transactions` | `page`, `size` (1–100, default 20), `type` | `{items, page, size, totalElements, totalPages}` |
| `GET /api/transactions/failed` | `page`, `size` | Refused payments: `{id, type, status, request, reason, timestamp}` |
| `GET /api/audit/events` | `page`, `size` (default 20, max 100), `action` (contains) | `{events, totalPages, totalEvents, currentPage}` |
| `GET /api/alerts` | `page`, `size` (max 100) | `{alerts, unacknowledged}` |
| `POST /api/alerts/{id}/acknowledge` | | `{acknowledged: true}` |

## Standing orders

| Method and path | Body | Returns |
| --- | --- | --- |
| `GET /api/schedules` | | List |
| `POST /api/schedules` | `{type, currency?, amount, targetAddress, cronExpression}` with `X-Approval` for money out | `{id, type, currency, amount, targetAddress, cronExpression, nextExecutionTime, active}` |
| `DELETE /api/schedules/{id}` | | `{message}` |
| `POST /api/schedules/{id}/skip-next` | | The schedule, with `skipNext: true`: the next run is skipped and the one after happens |
| `GET /api/schedules/suggestions` | | Payments to the same person in three months in a row, as offers: `[{recipient, amount, dayOfMonth, months, cronExpression}]`. Nothing is created; the person makes it a schedule, with an approval, as usual |

`cronExpression` is Spring's six fields (`second minute hour day month weekday`), in the server's
time zone. `targetAddress` is the recipient's username. Up to 20 active orders.

## Freezing and your own limits

| Method and path | Body | Returns |
| --- | --- | --- |
| `GET /api/account/controls` | | `{frozen, frozenAt}` |
| `POST /api/account/freeze` | | `{frozen, frozenAt}`; no approval, so that it is quick |
| `POST /api/account/unfreeze` | `X-Approval` for a security change | `{frozen, frozenAt}` |
| `PUT /api/limits/own` | `{daily?, weekly?}`, `X-Approval` when either goes up | The same as `GET /api/limits` |

A frozen account refuses withdrawals, transfers and scheduled payments with 423 before anything is
checked or moved; money sent to it still arrives. A lower limit applies at once. A higher one needs
a security approval and waits 24 hours (`pendingAt`); a notice says so. The limit that counts is
the lower of the bank's and your own. These endpoints are 404 while their switch is off
(`freeze`, `ownLimits`), except unfreezing, which is always possible.

## Connection to the Cashflow Platform

Off unless `INTEGRATION_ENABLED=true`; while off every endpoint here answers 404 and nothing is queued.
The full contract is [openapi/integration-v1.yaml](openapi/integration-v1.yaml) and the design is
[INTEGRATION.md](INTEGRATION.md). Who the person is comes from the token only.

| Method and path | Body | Returns |
| --- | --- | --- |
| `GET /api/v1/integration/links` | | The person's links, with state, last sync and counts |
| `POST /api/v1/integration/links` | `{scopes, consentVersion}`, `X-Approval` for a security change | 201 `{linkId, code, expiresAt}`; the code is shown once |
| `GET /api/v1/integration/links/{id}` | | One link |
| `PATCH /api/v1/integration/links/{id}` | `{paused}` | The link. Paused links still record events and send them on resume |
| `DELETE /api/v1/integration/links/{id}` | | 204. Ends it, drops what was waiting, tells the other side |
| `GET /api/v1/integration/events` | `linkId`, `status` (`DELIVERED`, `RETRYING`, `FAILED`), `page`, `size` | The history, newest first |
| `POST /api/v1/integration/events/{id}/retry` | | 202. Only a failed event; its tries start again |
| `GET /api/v1/integration/summary` | `linkId`, `from`, `to`, `bucket` | Money in and out as the Cashflow Platform holds it |
| `GET /api/v1/health` | | `{status, database, integration}`; open to anyone |

`POST /api/v1/service/links/redeem` and `POST /api/v1/service/links/{id}/disconnect` are for the
Cashflow Platform only: a call with no valid signature gets 401 whatever its token (see
[SECURITY.md](SECURITY.md#connecting-to-the-cashflow-platform)). They are not reachable through the
gateway. Another person's link or event is 404, as a missing one is.

## Downloads

| Method and path | File |
| --- | --- |
| `GET /api/export/transactions/csv` | All transactions, `ID,Reference,Date,Type,Direction,Currency,Amount,Status,Counterparty` |
| `GET /api/export/receipt/pdf/{id}` | Receipt for one transaction |
| `GET /api/export/statement/pdf` | Statement |

PDF text supports Western European characters only; others print as `?`.

## Assistant

`POST /api/ai/chat` with `{message, language}`: message up to 1000 characters, language `en`,
`es`, `zh`, `hi`, `mr` or `gu`. Returns `{reply}`.

## Administrator

| Method and path | Returns |
| --- | --- |
| `GET /api/admin/alerts` | Everyone's alerts (`page`, `size`, default 50) |
| `GET /api/admin/ledger/verify` | `{entries, headHash, problems, intact}` |
| `GET /api/admin/security/blocked` | Addresses that may not sign in now: `[{address, reason, until}]` |

## Live updates (WebSocket)

STOMP over `/ws`.

1. `CONNECT` with the header `Authorization: Bearer <token>`.
2. Subscribe to `/user/queue/events`. No other destination is allowed, and clients cannot send.
3. Messages are `{type, status}`; read the new figures over the REST API. `type` is a transaction type,
   `NOTICE`, or `INTEGRATION` (a link or an event changed: `status` is `QUEUED`, `DELIVERED`, `RETRYING`,
   `FAILED`, `PAUSED`, `RESUMED`, `CONNECTED`, `DISCONNECTED`, `RECONCILED` or `MISMATCH`). No message
   ever carries an amount.

Heartbeats every 25 seconds; at most 10 connections per user.

## Rate limits

| Limit | Default | Setting |
| --- | --- | --- |
| Any request, per address | 300/min | `APP_RATELIMIT_ALLREQUESTSPERIP` |
| Sign-in and registration, per address | 5/min | `APP_RATELIMIT_CREDENTIALSPERIP` |
| Passkey sign-in, per address | 12/min | `APP_RATELIMIT_PASSKEYSPERIP` |
| Phrase lookup, per address | 10/min | `APP_RATELIMIT_PRECHECKPERIP` |
| Payments, schedules, assistant: per address / per account | 30 / 20 a minute | `APP_RATELIMIT_PAYMENTSPERIP`, `APP_RATELIMIT_PAYMENTSPERACCOUNT` |
| Other requests: per address / per account | 120 / 120 a minute | `APP_RATELIMIT_REQUESTSPERIP`, `APP_RATELIMIT_REQUESTSPERACCOUNT` |
| Codes and password checks: per address / per account | 20 / 10 a minute | `APP_RATELIMIT_OTPPERIP`, `APP_RATELIMIT_OTPPERACCOUNT` |
| The Cashflow Platform's signed calls, per address (a bucket of its own) | 600/min | `APP_RATELIMIT_SERVICEPERIP` |
| Failed sign-ins, per account | 10 in 15 min | |
| Code attempts, per account | 5 in 5 min | |
| Registrations: per address / total | 20 / 500 a day | `APP_RATELIMIT_REGISTRATIONSPERIPPERDAY`, `APP_RATELIMIT_REGISTRATIONSPERDAY` |
| Assistant: per account / total | 100 / 1000 a day | `APP_RATELIMIT_AIPERACCOUNTPERDAY`, `APP_RATELIMIT_AIPERDAY` |
| Downloads, per account | 10/min | `APP_RATELIMIT_EXPORTSPERACCOUNT` |

IPv6 addresses are counted by /64. Counts are kept in memory.

An address that keeps failing sign-ins or ignoring limits is blocked from `register`, `login`,
`precheck` and passkey sign-in (`429`, "Too many suspicious requests"). See
[SECURITY.md](SECURITY.md#blocking-attacking-addresses).
