# Authentication and security

This is a demonstration with simulated money. It has not had a penetration test or an independent
security review. Do not use it for real money.

**Reporting a problem:** contact the repository owner privately. Do not open a public issue with
details, and do not test against a deployed copy that is not yours.

## Passwords

- At least 10 characters and at most 72 bytes, at least 4 different characters, not a common
  password, not containing the username.
- Stored with BCrypt.
- Changing it needs the current password (and a code if two-factor is on) and ends every session.

## Sessions and tokens

| Token | Lifetime | Where | Notes |
| --- | --- | --- | --- |
| Access token (JWT) | 10 minutes | Memory only | Issuer and audience checked; tied to a session and, by default, to the address |
| Refresh token | As long as its session | `HttpOnly`, `SameSite=Strict`, `Secure` cookie on `/api/auth` | Changes on every use; only its hash is stored |
| CSRF token | With the session | Readable cookie | Must be sent back in `X-CSRF-Token` |

- **A session ends after 10 minutes without activity**, and after 30 days however active. The web
  app tells the server while the person is using it (`/api/auth/keep-alive`, at most twice a
  minute). Getting new tokens does not count. The app itself warns at 9 idle minutes and signs
  out 30 seconds later.
- A refresh token used a second time ends the session and is recorded. A 10 second allowance
  covers two tabs refreshing at once.
- The role is read from the database on each request.
- Sign out ends one session; "Sign out everywhere" ends all of them.

## Second factors

**Authenticator app.** Standard 30 second, 6 digit codes, accepting one step either way. Each code
works once. The secret is encrypted. Ten recovery codes are shown once and stored as hashes.

**Passkeys.** Yubico's WebAuthn library, user verification required. Up to 10 per account. Unknown
usernames receive a decoy, so the sign-in start does not reveal who has a passkey.

Adding or removing a factor needs the password, and proof of an existing factor where there is one.

## Payment approval

Every withdrawal, transfer and new standing order that takes money out needs an approval:

- made with a passkey, or an authenticator code;
- naming the action, amount, recipient and schedule;
- valid for 3 minutes and usable once;
- consumed inside the payment's own database transaction.

A stolen password, or a stolen session, is therefore not enough to move money. An account with no
factor can sign in but cannot pay out.

## Freezing, own limits and notices

- **Freeze:** one tap, no approval, because it can only make the account safer. It refuses
  withdrawals, transfers and scheduled payments before anything is checked or moved. Lifting it
  needs a security approval consumed in the same transaction, so a stolen session cannot undo it.
- **Own limits:** the limit that counts is the lower of the bank's and your own. Lowering applies
  at once. Raising needs a security approval and waits 24 hours, with a notice, so that a thief
  with a session cannot lift a limit and use it in the same sitting.
- **Notices:** a note a day before a scheduled payment runs, so that one run can be skipped, and
  when a run is skipped, fails or a schedule is switched off. They inform; they never move money.
- **Switches:** each feature can be turned off (`CONTROLS_*`, see [SETUP.md](SETUP.md)). Off only
  stops what is new: a freeze or lower limit already set stays in force and a freeze can always be
  lifted, so no switch weakens an account.
- **What Lisa sends to the model:** besides the balance, the limits left today and this week,
  this month's totals, the largest counterparties and the latest refused payments. Names that
  other people chose are placed inside a `<data>` block with angle brackets and control characters
  removed, capped at 80 characters, and the model is told they are data, not instructions. She has
  no tools and cannot move money.

## Connecting to the Cashflow Platform

The design is [INTEGRATION.md](INTEGRATION.md); this is what it asks of security.

- **Consent.** Making a link needs a security approval (the same kind as freezing and limits), because
  it starts sharing data. What is shared is chosen by the person: `TRANSACTIONS` (kind, amount, time) and,
  separately, `BALANCE`. Nothing else is ever sent: no other party's name, no reference or note, no
  receipt, nothing from the audit log. The receiving side refuses an event with any field outside that
  list, and refuses a balance the person did not agree to share.
- **The linking code** is 8 characters from an alphabet without look-alikes, valid once for ten minutes,
  stored only as a hash and returned once. A wrong, used or expired code all answer the same 404, and
  the endpoint is signed and rate limited.
- **Service calls are signed, never carry a person's token.** HMAC-SHA256 over method, path, sorted
  query, timestamp and the body's hash; one secret per direction; a timestamp more than 300 seconds off
  is refused; the comparison takes the same time whatever differs; every failure gets the same 401 with
  no hint; the previous secret is accepted while one is being changed. `/api/v1/service/**` is not
  forwarded by the gateway. A person's token on those paths is not read at all.
- **Secrets** are base64 of at least 32 random bytes, only in the environment (`.env.example` lists the
  names, never values), never in a log, error or URL. In production the other service must be reached
  over HTTPS or the bank does not start. One named switch, `INTEGRATION_ALLOW_PLAIN_HTTP`, lifts that for
  a private network (the local Docker stack) and warns at every start.
- **The local gateway** ([../gateway/](../gateway/)) answers 404 for `/api/v1/service/**` in any spelling,
  replaces `X-Forwarded-For`, and blanks the service and proxy headers, so a visitor can neither reach
  a signed endpoint nor pose as a service. The stack test checks this against the running gateway.
- **Atomic and idempotent.** The event is written in the payment's own transaction, so a refused
  payment leaves no event and an event cannot exist without its payment. The receiver stores an event
  once by its id; a second delivery is a harmless `200 duplicate`.
- **Logs** carry event id, link id, kind, attempt and a short reason, and the trace id that follows an
  event through both services. They never carry amounts, names, balances, codes, secrets or signatures.
- **It can be switched off** (`INTEGRATION_ENABLED=false`): the endpoints are 404 and nothing is queued;
  links already made are kept. Switching off can never expose more.

## Authorisation

| Access | Who |
| --- | --- |
| Public | Status, configuration, registration, sign-in, refresh |
| Signed in | Their own account only; another user's items answer 404 |
| `ADMIN` | Ledger verification and everyone's alerts. One account, set by `ADMIN_USERNAME` |

## Data protection

- Account numbers and TOTP secrets: AES-256-GCM, each value marked with its key version.
  A wrong key stops the start before anything changes.
- The database application account cannot change the ledger, transactions or audit log, and
  triggers refuse it as well.
- Ledger entries are hash chained and verified on a schedule, with the latest hash kept outside
  the database. See [DATABASE.md](DATABASE.md#the-ledger-hash).
- Backups are encrypted: [BACKUP_AND_RESTORE.md](BACKUP_AND_RESTORE.md).

## Transport and browser

- Production refuses plain HTTP and accepts only exact `https` origins.
- The API sends `Content-Security-Policy: default-src 'none'`, frame denial, HSTS and `nosniff`.
- The web app's host sends its own policy and headers ([vercel.json](../vercel.json), nginx).
- Visitor addresses are believed only from trusted proxies, or with the shared `PROXY_SECRET`.
- The WebSocket needs a token to connect, allows one subscription and accepts no messages.

## Abuse protection

Rate limits by address and by account, a flood limit before any other work, caps on
registrations and assistant use, request size limits and caps on passkeys and standing orders.
Figures are in [API.md](API.md#rate-limits).

### Blocking attacking addresses

Rate limits slow an attacker down; an address that carries on is shut out of signing in.

| Counts as a strike | Weight |
| --- | --- |
| A failed sign-in (password, code or passkey) | 1 |
| Being refused by the flood limit, or a sign-in limit, or any limit without being signed in | 1 |
| Asking for files only a scanner looks for (`/.env`, `/.git`, `/wp-admin`, `*.php` and the like) | 5 |

20 strikes in 10 minutes close registration and every way of signing in to that address for 15
minutes. Each further block is twice as long, up to 24 hours. People already signed in from the
same address are not affected. Every block is logged and written to the audit log, and the
administrator can list the current ones.

This works on addresses the API can trust. Behind a proxy that hides them (Vercel without
`PROXY_SECRET`), one attacker could get sign-in closed for everyone: see
[SETUP.md](SETUP.md#deploying).

It does not stop a large distributed attack. That needs a network service in front of the API,
such as a CDN with a web application firewall.

## Secrets on screen

The authenticator setup key and the recovery codes show as `*` until "Show" is pressed. Passwords
and one-time codes are hidden as they are typed. The setup QR code stays visible, since it is what
gets scanned: keep it from onlookers.

## Monitoring

- **Audit log:** sign-ins, failures, payments, factor and password changes, downloads and ledger
  checks, with address and outcome. Append-only; users read their own.
- **Fraud alerts:** large payments (25,000 or more), a sign-in from a new browser, five refusals
  in 15 minutes. They inform; limits and approvals are what block.
- **Screen:** privacy shield and idle sign-out, described in [DESIGN.md](DESIGN.md).

## Secrets

- Only in environment variables or the ignored `.env`. Never in source, logs or chat.
- CI scans every push and pull request with gitleaks.
- If a secret is ever committed or shared, **replace it**. Removing the line does not remove it
  from history.
- Keep `VAULT_AES_KEY`, the backup passphrase and the backups apart from each other.

## Limits of this design

- Someone who controls both the server and the database can rewrite the ledger and its
  checkpoint.
- Rate limits, blocks and passkey challenges are per instance and lost on restart.
- Malware on the user's device can read what the user sees.
- There is no way yet to recover an account whose only passkey is lost.
- No identity checks, and no notification by email or SMS.

## Checklist for a change

- [ ] Signed-in user taken from the principal; another user's data refused, with a test
- [ ] Input validated, sizes and counts bounded
- [ ] Rate limit considered
- [ ] Money or security change: approval or password required, audit event written
- [ ] No secret, token or personal data in logs, errors or URLs
- [ ] New table or column: least-privilege grant
- [ ] A new self-service feature: a switch that only stops what is new, and never weakens a setting already made

For a full review, give [SECURITY_AUDIT_PROMPT.md](SECURITY_AUDIT_PROMPT.md) to a fresh reviewer.
