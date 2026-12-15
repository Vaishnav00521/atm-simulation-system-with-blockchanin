# Integration: Demo Bank and Cashflow Platform

**Status: designed and agreed on 15 December 2026. The services' side (phase 3) and the gateway, the
one-command Compose file and the cross-service tests (phase 4) and the web screens (phase 5) are built.** Where this document and the code disagree, the code wins and this document is corrected.
Sections marked *built* describe what exists and is tested.

All money is simulated. Neither app holds anyone's real money, and nothing here connects to a real
bank, card or payment network.

The contract is [openapi/integration-v1.yaml](openapi/integration-v1.yaml). It is written first on
purpose: both services are built to it, and contract tests check each against it.

## 1. What is being connected

| | Demo Bank | Cashflow Platform (Dueflow) |
| --- | --- | --- |
| Is | A bank with simulated money and a hash-chained PostgreSQL ledger | A tool for small businesses to chase what buyers owe them |
| Folder | `backend/`, `frontend/` | `cashflow/` after the merge (`src/`, `web/` before it) |
| Sign-in | Username, password, passkey or authenticator code | Mobile number and a 6-digit code |
| Port | API 8081, web 5173 | API 8090, web 5180 |
| Today's link | A one-way link on the sign-in page (`VITE_CASHFLOW_URL`), nothing shared | None |

A person has an account in each and no shared identity. The connection is therefore something the
person **chooses and confirms on both sides**, not something either app infers.

### What the connection does

When a Demo Bank transaction completes, the Cashflow Platform learns of it, so that a business owner
sees money coming in and going out beside their invoices. It does **not**:

- move money, in either direction;
- record a payment against an invoice by itself. Matching an incoming amount to an invoice stays
  the owner's decision, and is not part of this build;
- send the Cashflow Platform anything the person did not agree to share.

## 2. Picture

```mermaid
flowchart LR
  subgraph Browser
    W[Demo Bank web app]
  end
  subgraph Edge["Gateway: Vercel rewrites (production), nginx (local)"]
    G{{"/bank/** and /cashflow/**"}}
  end
  subgraph Bank["Demo Bank (Render, one instance)"]
    BA[API]
    BD[(PostgreSQL<br/>ledger, outbox,<br/>dead letters)]
    BA --- BD
  end
  subgraph Cash["Cashflow Platform (Docker host)"]
    CA[API]
    CD[(PostgreSQL<br/>links, bank events)]
    CA --- CD
  end
  W -->|session| G
  G -->|/bank/api/v1/**| BA
  G -->|/cashflow/api/v1/**| CA
  BA == "signed webhook<br/>/api/v1/service/events" ==> CA
  CA -. "signed call<br/>/api/v1/service/links/redeem" .-> BA
  BA -. "signed call<br/>reconciliation, series" .-> CA
  BA -- "STOMP /ws: status changes" --> W
```

Plain version:

```
 browser ──session──▶ gateway ──/bank/api/v1/**────▶ Demo Bank API ──▶ PostgreSQL
                         │                                │  ▲            (ledger, outbox)
                         │                  signed webhook│  │signed call
                         │                  (events)      ▼  │(link code)
                         └─/cashflow/api/v1/**──▶ Cashflow Platform API ──▶ PostgreSQL
```

Solid lines carry a person's session. Dashed and double lines are service to service and are signed;
the gateway never forwards `/api/v1/service/**` (section 6), so only the two services can reach them
through it.

## 3. Data flow

### Events

One event type for now, `transaction.completed`, with a `kind`:

| Kind | Meaning for the linked account | Counts as |
| --- | --- | --- |
| `DEPOSIT` | Play money added | money in |
| `TRANSFER_IN` | Received from another account | money in |
| `WITHDRAWAL` | Taken out | money out |
| `TRANSFER_OUT` | Sent to another account | money out |

A balance change is never a separate event: it is a field, `balanceAfter`, on the transaction
event, and only when the person agreed to share the `BALANCE` scope. The envelope is `Event` in the
OpenAPI file: `eventId`, `linkId`, `type`, `occurredAt`, `sequence`, `data`.

**Shared:** kind, amount (a decimal string, never a floating-point number), currency, time, and with
consent the balance after. **Never shared:** the other party's username, the reference or note,
receipts, the person's name, anything from the audit log, or any credential.

### Linking, step by step

1. In the Demo Bank, the person opens **Connect**, reads the consent screen (what is shared, with
   whom, how to stop) and agrees. Creating the link needs a **security approval** (the existing
   `CHANGE_SECURITY` kind, the one used for freezing and limits), because it starts sharing data. The
   bank makes a `PENDING` link and shows an 8-character code **once**; it keeps only a hash. The code
   works once, for 10 minutes. A person has one link that is not disconnected at a time.
2. In the Cashflow Platform, the **owner** of a business enters the code under Settings.
3. The Cashflow Platform calls `POST /api/v1/service/links/redeem` on the bank, signed, with the code
   and its business id. The bank checks the code and marks the link `CONNECTED`; the Cashflow
   Platform stores the link. A wrong, used or expired code all answer `404`.
4. From then on each completed transaction becomes an event (section 5).
5. Either side can **disconnect** at any time. It tells the other (`.../disconnect`), the other stops
   sending or accepting, and events already delivered stay where they are.

A link belongs to one Demo Bank person and one Cashflow business. Another person's link is `404`.

### Link states

`PENDING` (code made, not entered) → `CONNECTED` ⇄ `SYNCING` (events waiting or being sent) ·
`PAUSED` (the person paused it; events are still recorded and go out on resume, so nothing is lost) ·
`ERROR` (events failed, the other side is not answering, or the daily comparison found a
difference) · `DISCONNECTED`.

## 4. Routing and networking

### Public paths

| Path | Goes to | Notes |
| --- | --- | --- |
| `/bank/api/v1/**` | Demo Bank `/api/v1/**` | The person's session |
| `/cashflow/api/v1/**` | Cashflow Platform `/api/v1/**` | The person's session |
| `/api/**` | Demo Bank `/api/**` | **Unchanged.** The current web app keeps working; `/bank/api/**` is an alias for the same API |
| `/` | The Demo Bank web app | |
| `/cashflow/` | The Cashflow web app | |
| `/api/v1/service/**` in either | **Not routed** | Service to service only |

### The gateway

The simplest option that fits this hosting: **Vercel rewrites** in production, and a small **nginx**
container locally. Vercel already proxies `/api` to Render for this app, so one more rule is not a
new service. A separate gateway service would add a host, a bill and a single point of failure for
no gain at this size.

Two limits to know:

- A Vercel route's destination cannot read an environment variable, so the Cashflow Platform's public
  address is written into `vercel.json` once, like the bank's already is. It is a public address, not
  a secret. The services themselves read every address from the environment (below).
- The Demo Bank adds its own `x-proxy-secret` header on proxied calls, as today, so each service knows
  the request came through the gateway and rate limits count the visitor, not Vercel.

### Service to service

The services call each other **directly** (`CASHFLOW_SERVICE_URL`, `BANK_SERVICE_URL`), not through the
gateway, and only on `/api/v1/service/**`. In production that is HTTPS to the other's public address,
protected by the signature; in production the bank refuses to start with an `http://` Cashflow address.
The one exception is `INTEGRATION_ALLOW_PLAIN_HTTP=true`, a named switch for a private network such as the
local Docker network (the signature still protects the calls, but they could be read on the way); it logs a
warning at every start, and `docker-compose.integration.yml` is its only user.

### Settings (all new; also go into `.env.example` and `docs/SETUP.md` when built)

| Variable | Service | Meaning |
| --- | --- | --- |
| `INTEGRATION_ENABLED` | both | The switch. Default `false`; off, the endpoints answer `404` and nothing is queued |
| `CASHFLOW_SERVICE_URL` | bank | Address of the Cashflow API |
| `BANK_SERVICE_URL` | cashflow | Address of the Demo Bank API |
| `BANK_TO_CASHFLOW_SECRET` | both | The bank signs with it, the Cashflow Platform checks with it. Base64 of at least 32 random bytes |
| `CASHFLOW_TO_BANK_SECRET` | both | The Cashflow Platform signs with it, the bank checks with it |
| `BANK_TO_CASHFLOW_SECRET_PREVIOUS` | cashflow | Optional; the old value, while changing it (the side that checks is the one that keeps it) |
| `CASHFLOW_TO_BANK_SECRET_PREVIOUS` | bank | The same, for the other direction |
| `INTEGRATION_MAX_ATTEMPTS` | bank | Default 8 |
| `INTEGRATION_RECONCILE_CRON` | bank | Default daily at 02:00, India time |
| `INTEGRATION_ALLOW_PLAIN_HTTP` | bank | Default `false`. Lets production call an `http://` Cashflow address; for a private network only |

Two secrets, one per direction. Each service needs both values, but a leak of one direction does not
let the leaker sign in the other. No secret is ever in the repository, a log, an error or a URL.
On and not fully set up (no address, or a missing or too short secret), a service **stays idle**: the
integration endpoints answer `503`, nothing is sent, and `/api/v1/health` says `MISCONFIGURED`; it does
not stop the service from starting. Where secrets are required (production), the bank refuses to
start with an `http://` Cashflow address.

### Running together locally *(built)*

```bash
node scripts/integration-env.mjs                                  # adds the missing values to .env, prints none
docker compose -f docker-compose.integration.yml up --build
```

It starts, on one Docker network and under its own project name (`global-atm-integrated`, so the two
apps' own Compose files and their data are left alone): a database and API for each app, both web
servers, and the nginx gateway ([../gateway/](../gateway/)).

| Address | What |
| --- | --- |
| <http://localhost:8000> | The Demo Bank, through the gateway (`/api`, `/ws`, `/bank/api/v1`, `/cashflow/api/v1`) |
| <http://127.0.0.1:8001> | Dueflow's web app. `http://localhost:8000/cashflow/` redirects here |
| `127.0.0.1:8181`, `127.0.0.1:8191` | The two APIs directly, for the tests that sign service calls. The gateway never routes those |

**One change from the design above:** the Cashflow web app has its own address instead of `/cashflow/`
on the bank's. It is built for the root of a site (it calls `/api/...` and keeps its sign-in cookie
on `/api/auth`), and mounting it under a prefix would touch every request it makes and its payment
links. A different host name also keeps the two apps' cookies apart. Its address is `127.0.0.1` and not
`localhost` because Dueflow shows sign-in codes on screen only for those two names, and that rule stays.
In production they are two sites and Vercel rewrites carry the `/bank/api/v1` and `/cashflow/api/v1` paths.

The gateway:

- replaces what a visitor wrote in `X-Forwarded-For`, and blanks `X-Service-Id`, `X-Key-Id`,
  `X-Timestamp`, `X-Signature` and `X-Proxy-Secret`, so a visitor cannot pose as a service or as a web
  host's proxy;
- blanks `X-Forwarded-Proto`: the bank, run as in production, refuses a request a proxy says came over
  plain `http`, and everything here stays on this machine;
- answers `404` for `/api/v1/service/**` in any spelling it was tried in (case, `%73`, `//`, with or
  without the `/bank` or `/cashflow` prefix).

- restarts with the four containers it forwards to (`depends_on` with `restart: true`). nginx looks an
  address up once, when it starts, and a rebuilt container gets a new one: without this, rebuilding the
  web images left the gateway sending the bank's address to Dueflow and the reverse.

Not for a public server: sign-in codes are shown on screen and cookies are not marked `Secure`.

## 5. Automation

### Why a webhook, with an outbox, and not a queue

A message queue (Redis, RabbitMQ, a cloud queue) is a new service to host, secure and pay for. Both
services run as one instance and both already have PostgreSQL. A **transactional outbox in the
bank's database** gives the guarantee a queue is wanted for (an event is never lost, even if the
other side is down for a day) with nothing new to run. The delivery is a plain signed HTTP webhook.
If traffic ever needs a real queue, the dispatcher is the only part that changes.

### Outbox

When a payment commits, a row is written to `integration_outbox` **in the same database
transaction**: a listener on the payment event, before commit. So there is no transaction without
its event and no event without its transaction. `PaymentService` is not changed in what it does with
balances; it only announces what it did. If there is no active, unpaused link, nothing is written.

An event is unique per `(link, source transaction, kind)`, so the same transaction cannot be queued
twice, and it carries a new `eventId` that the receiver uses to ignore duplicates.

### Delivery

- A scheduled dispatcher claims due rows with `FOR UPDATE SKIP LOCKED`, sends them, and records the
  outcome. Per link, events carry a `sequence`; the receiver does not depend on order (it sums), but
  the sequence lets the daily comparison find a gap.
- **Success:** `2xx`. A `200` with `duplicate: true` also counts as delivered.
- **Retry with backoff** on timeouts, connection errors, `5xx`, `429` (honouring `Retry-After`, up to
  6 hours), `408`, `425` and `401`/`403` (a wrong or rotating key can be fixed): after the first
  failure 30 s, then 2 min, 10 min, 1 h, and 6 h each time after, each with up to 20 % random jitter.
  **Maximum 8 attempts** (so seven waits, about 19 hours in all).
- **No retry** on `400`/`422` (the receiver says the event itself is wrong) or `404` (the other side
  does not know the link): straight to the dead letters, with the reason in words.
- A row is **claimed** with a 60-second lease (`FOR UPDATE SKIP LOCKED`), its attempt counted before
  it is sent, so a crash mid-send leaves it to be tried again; the receiver ignores the duplicate.
- After the last attempt the event moves to `integration_dead_letter`, with the reason in words. In
  the web app it shows as **Failed**, with a **Retry** button that queues it again with its attempts
  reset.

| Status in the web app | Meaning |
| --- | --- |
| Delivered | The receiver confirmed it |
| Retrying | Waiting for its first try, or for the next one (attempt n of 8) |
| Failed | In the dead letters; needs **Retry** |

### Receiver

`POST /api/v1/service/events` checks the signature, the shape of the event, and the link, then
inserts into `bank_events` with `event_id` **unique**. A repeat hits the constraint and is answered
`200 duplicate`; nothing changes, and a duplicate never counts twice (tested with eight deliveries of
one event at the same moment: stored once). The events table is append-only **by the code**: no
statement in the Cashflow Platform updates or deletes one. (Its test database cannot hold the triggers
the bank's ledger has, so unlike the ledger the database itself does not stop an administrator.)

The receiver is strict on purpose. Amounts must be JSON *strings* with two decimals (a number is
refused), the kind and currency must be known, a `balanceAfter` the person did not agree to share is
refused (`422`), and **any field outside the agreed list is refused** (`400`), so that a change on the
bank's side that would leak a name or a note fails loudly instead of being stored or silently dropped.

### Daily reconciliation

At 02:00 India time the bank compares yesterday, per active link: its own completed transactions
(count, money in, money out, last sequence) against what the Cashflow Platform returns from
`/api/v1/service/links/{id}/summary`. A difference is recorded in `integration_reconciliation`,
written to the audit log, and puts the link in `ERROR` with a plain-words reason. **It reports and does
not repair.** The usual repair is **Retry** on the event that failed, or the receiver was down past the
last attempt and the event is in the dead letters.

### Health

`GET /api/v1/health` on both services (the bank's `GET /` and Cashflow's `GET /api/health` stay).
It reports whether the database answers and whether the integration is `ON`, `OFF` or
`MISCONFIGURED`. It tells a stranger nothing else. The dispatcher also checks the other service's
health before a batch, and the link goes to `ERROR` if it stays down.

### Logging and the trace id

Each journey has one **`X-Trace-Id`**: the bank takes the request id of the payment (the same value it
already puts in error responses) when it queues the event, sends it on every attempt, and the
Cashflow Platform puts it in its log lines. Searching one id in both logs follows an event from
payment to storage. Log lines carry event id, link id, kind, status, attempt and a short reason.
**They never carry amounts, usernames, balances, codes, secrets or signatures.**

### Live updates to the web app

The web app already receives live updates from the bank over STOMP at `/ws`, a small
`{type, status}` message per signed-in person that makes the screen refetch. Integration uses the same
pattern: a message of type `INTEGRATION` when an event is queued, delivered, retried, failed or a
link changes state. **The message carries no amounts.** The screen then asks the API, with the
person's session, for what it shows. That keeps the stream secured exactly like the others and
means nothing sensitive crosses it. If the connection drops, the screen refetches every 60 seconds.

## 6. Service-to-service authentication

Never a user's token. Each call from one service to the other carries:

| Header | Meaning |
| --- | --- |
| `X-Service-Id` | `bank` or `cashflow` |
| `X-Key-Id` | Which secret was used (`1`, `2`, ...), so that a key can be changed without a gap |
| `X-Timestamp` | Unix seconds |
| `X-Signature` | `v1=` and the hex HMAC-SHA256 below |
| `X-Trace-Id` | The trace id (not signed; it is only for logs) |

```
canonical = METHOD + "\n" + path + "\n" + query (sorted by name) + "\n" + timestamp + "\n" + hex(SHA-256(body))
signature = HMAC-SHA256(secret for this direction, canonical)
```

The receiver:

1. refuses a timestamp more than **300 seconds** from its own clock, which limits replay;
2. rebuilds the canonical string from what it received, **not** from the headers' claims;
3. compares in **constant time**, trying the current key and then the previous one;
4. answers every failure, whatever the reason, with the same `401` and no hint;
5. reads the body size-limited before checking, and never logs it.

A replayed signed request inside the five minutes does no harm: events are idempotent by `eventId`,
`disconnect` is idempotent, and a linking code works once. Rate limits apply on `/api/v1/service/**`
separately from the ones for people (a bucket of 600 a minute per address in each service, so a burst of
events is not counted as a visitor).

**One example, tested in both services** so that they cannot read the rules differently. Secret
(base64) `MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=`, `POST`, path `/api/v1/service/events`, query
`b=2&a=1` (sorted to `a=1&b=2`), timestamp `1700000000`, body `{"hello":"world"}`:

```
canonical = "POST\n/api/v1/service/events\na=1&b=2\n1700000000\n93a23971a914e5eacbf0a8d25154cda309c3c1c72fbb9914d47c60f3cb681588"
X-Signature: v1=f883dddc84af48727268e2b1efa277f51135475d10595a4af6ebda82d3d12560
```

(This secret is for the example only and is public. It must never be used outside the tests.)

**Changing a secret:** put the new value in the secret variable and the old one in `_PREVIOUS` on
both services, restart, then remove `_PREVIOUS`. Nothing is dropped meanwhile.

## 7. Data model

New migrations (**bank `V5`, Cashflow `V4`**), each with grants as narrow as the existing tables
(no deletes on events; updates only to the status columns).

**Demo Bank**

| Table | Holds |
| --- | --- |
| `integration_links` | `id` (uuid), `user_id`, `state`, `scopes`, `consent_version`, `consented_at`, `code_hash`, `code_expires_at`, `cashflow_business_id`, `connected_at`, `paused_at`, `last_sync_at`, `problem`, `next_sequence`. "Syncing" is worked out from the queue and is not stored. A unique index allows one link per person that is not disconnected |
| `integration_outbox` | `event_id` (uuid, key), `link_id`, `sequence`, `source_transaction_id`, `kind`, `amount`, `currency`, `balance_after` (only if shared), `occurred_at`, `trace_id`, `status` (`PENDING`, `DELIVERED`, `DEAD`, `DROPPED`), `attempts`, `next_attempt_at`, `last_error`, `created_at`, `delivered_at`. Unique on `(link_id, source_transaction_id, kind)` and `(link_id, sequence)`. Typed columns rather than a JSON payload, so nothing can ride along unseen |
| `integration_dead_letter` | `event_id`, `reason`, `attempts`, `died_at`, `retried_at` |
| `integration_reconciliation` | `link_id`, `day`, `bank_count`, `bank_in`, `bank_out`, `their_count`, `their_in`, `their_out`, `ok`, `note`, `checked_at` |

**Cashflow Platform**

| Table | Holds |
| --- | --- |
| `bank_links` | `id` (the bank's link id), `business_id`, `state`, `scopes`, `connected_at`, `disconnected_at` |
| `bank_events` | `event_id` (**unique**), `link_id`, `sequence`, `kind`, `amount`, `currency`, `balance_after`, `occurred_at`, `received_at`, `trace_id`. Append-only by the code |

Amounts are `numeric(19,2)` (the bank's own width) and `BigDecimal`. Never `float` or `double`; on the
wire they are strings. A business has at most one connected link, enforced by the code (the test database
cannot hold a partial unique index).

## 8. The web app

*(built)* All five screens are in the Demo Bank's web app, which already has Tailwind, Framer Motion,
the design tokens and the privacy shield, and which already talks to one origin. They sit under
`/connection` (`connect`, `status`, `live`, `cashflow`, `history`) behind a menu place called
"Dueflow link", which is there only when the deployment has the connection switched on
(`controls.integration` in `GET /api/config`, so a bank without it shows nothing and the path
goes back to the dashboard). The Cashflow Platform's own web app gets only a small **Settings** panel,
"Demo Bank link", where the owner types the code and can disconnect.
| Screen | Shows |
| --- | --- |
| Connect | What will be shared, with whom, for how long, how to stop; the consent step; then the code |
| Status | Connected, Syncing, Paused or Error, in words and not by colour alone; last sync; Pause, Resume, Disconnect |
| Live flow | An animated link from the bank to the Cashflow node; each real event travels along it, and its end state (delivered or failed) shows in text |
| Cashflow dashboard | Money in, money out, net over time, from the Cashflow Platform's own copy |
| Event history | Table with Delivered, Retrying, Failed; a Retry button on failed ones |

The privacy shield masks every amount here too (the chart gives way to a line saying amounts are
hidden). Animation never delays or hides an error or a balance: state is in text first.

**Direction "The Pipeline"** (chosen from two previews in [design/integration-directions.html](design/integration-directions.html)):
the bank and Dueflow are two rings joined by a pipe; each real event is a coin that waits at the
bank while it is being retried, runs along the pipe on delivery, and goes dark if it failed. What
the screen says in words (`Connected`, `Withdrawal arrived in Dueflow.`) is a polite live region, so
the motion adds nothing a reader of the text does not get. With reduced motion there are no coins at
all, only the words and the ring. Under 640 px the pipe runs top to bottom.

Choices that follow from the rules of this repository:

- Consent needs a `CHANGE_SECURITY` approval (the same authenticator-code dialog as other security
  changes); the code is shown once, is never stored by the screen after it is gone, and "Start again"
  ends the pending link.
- Plain SVG draws the chart, with focusable bars, a table view for anyone who wants figures, and
  colours checked on the dark surface. No charting or animation library was added; Framer Motion was
  already a dependency.
- The live feed (`useLiveUpdates`) refreshes only the connection's data when a message says
  `type: INTEGRATION`; those messages carry no amount.
- The text of these screens is English; the menu place is in all six languages. The five
  non-English words for the menu place were written by the assistant and want a native speaker's check.

## 9. What can go wrong

| Failure | What happens |
| --- | --- |
| Cashflow Platform down for hours | Events wait in the outbox, retry with backoff, then go to the dead letters after 8 attempts; **Retry** sends them. The link shows Error. Nothing is lost |
| Same event delivered twice | The receiver's unique key answers `200 duplicate`; counted once |
| Bad or missing signature | `401`, nothing stored, logged without the signature. The sender retries a few times (a key may be changing), then Failed |
| Event is malformed | `400`/`422`; not retried; Failed at once, with the reason |
| Clock off by more than 5 minutes | `401`; fix the clock. The health check does not hide it |
| Bank restarts mid-delivery | The row is unclaimed after a lease and tried again; the receiver ignores a duplicate |
| Person disconnects | Both sides stop; queued events for that link are dropped and recorded as such |
| Another person's link, event or code | `404`, as if missing |
| Integration switched off | Endpoints `404`, nothing queued; links already made are kept |
| The other side is down when a link is ended | The link ends at once on the side that ended it, and a warning is logged. **The notice is sent once and not retried**, so the other side keeps showing the link as connected until its next call to the ended link is refused with `404`, or its owner disconnects. Known limit; a retried notice is a candidate for later |

### How it is tested *(built)*

| Layer | Where | What it proves |
| --- | --- | --- |
| Unit | `ServiceSignatureTest`, `RetryPolicyTest`, `IntegrationStartupCheckTest` | The signature (one fixed example in both services), the waits, and the https rule |
| Service | `IntegrationFlowTest`, `BankLinkTest` and their switch and misconfigured tests | Each side against a stand-in for the other: consent, codes, delivery, retries, dead letters, duplicates, refusals, another person's data |
| Contract | `IntegrationContractTest` (bank), `BankContractTest` (Cashflow) | The OpenAPI file and the code name the same endpoints; what is sent is what the file calls an event; every answer, refusals included, is one the file documents, in its shape. Both read the file, so a change to either side that the other does not follow fails |
| Stack | `scripts/integration-test/stack.test.mjs` | The real services behind the real gateway: a person links, pays and the payment arrives; the same trace id is in both logs; a duplicate, a bad signature (six kinds) and a stopped receiver; ending the link |

The contract tests found three mismatches while they were being written, which is what they are for:
unquoted `ON`/`OFF` in the file that a YAML 1.1 reader takes for booleans, a `null` state the file did not
allow, and a Cashflow 401 with no `title`. The first two were the file's fault, the third the code's.

| Screens | `frontend/e2e/connection/` (`npm run test:connection`) | A pretend bank in a real browser, on a laptop, a phone and with reduced motion: consent then approval then a code shown once; every state of the link; coins wait, arrive and die; history filter, paging and retry of only what failed; chart, table and privacy shield; a reload shows each screen (not an invisible one); keyboard-only; no serious accessibility problems and no sideways scroll on any screen |
| Dueflow panel | `cashflow/web/e2e/bankLink.spec.js` | The code is sent clean and in capitals, a refused code is said plainly, disconnect works |
| Tour | `node scripts/integration-test/tour.mjs` | The whole thing in two real browsers on the running stack, as two people would do it: sign in, consent, approve, type the code in Dueflow, pay, watch the payment arrive, open each screen; saves the screenshots in [screenshots/integration/](screenshots/integration/) |

Run the stack test with the stack up: `node --test scripts/integration-test/stack.test.mjs` (about two
minutes; most of it is the first retry, after 30 seconds, and a second approval waiting for a new code).
The tour takes about three minutes for the same reason (each sign-in and approval needs a new authenticator
code) and needs Playwright's Chromium (`cd frontend && npx playwright install chromium`).

## 10. Not in this build

- Matching an incoming amount to an invoice. The owner records payments by hand, as now.
- Sending anything from the Cashflow Platform to the bank other than the linking code redeem and
  `disconnect`.
- Several bank accounts per business, or several businesses per bank account.
- Real money, real banks, real card or UPI networks.

## 11. Order of work

| Phase | Builds |
| --- | --- |
| 3 | **Built.** Migrations, outbox, dispatcher, receiver, signing, reconciliation, health, trace id, live messages; the `cashflow/` folder merged in |
| 4 | **Built.** Contract tests against the OpenAPI file in both services; `docker-compose.integration.yml` and the gateway; `scripts/integration-test/stack.test.mjs` for the success, receiver-down, duplicate and bad-signature flows |
| 5 | **Built.** Two visual directions (you chose "The Pipeline"), the five screens and their motion, the Dueflow settings panel, browser tests, the tour |
| 6 | The merge, one pull request, no merge by me |

## 12. Decisions made, and open

| Decision | State |
| --- | --- |
| Webhook with an outbox, not a queue | Decided |
| Vercel rewrites in production, nginx locally | Decided |
| Two HMAC secrets, one per direction | Decided |
| All five screens in the Demo Bank web app | Decided |
| Where the Cashflow Platform runs in production | **Open.** The design needs only its HTTPS address and the same two secrets |
| Dev dependencies for tests (Vitest, React Testing Library) | **Declined.** Plain Playwright tests only; a plain SVG chart, so no charts library either |
| Visual direction for the screens | **Decided:** "The Pipeline" |
| `gh` for opening the pull request | **Open.** Not installed; a prepared link is the fallback |
