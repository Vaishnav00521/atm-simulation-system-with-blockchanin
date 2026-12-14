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
| Refresh token | 7 days idle, 30 days at most | `HttpOnly`, `SameSite=Strict`, `Secure` cookie on `/api/auth` | Changes on every use; only its hash is stored |
| CSRF token | With the session | Readable cookie | Must be sent back in `X-CSRF-Token` |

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
- Rate limits and passkey challenges are per instance and lost on restart.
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

For a full review, give [SECURITY_AUDIT_PROMPT.md](SECURITY_AUDIT_PROMPT.md) to a fresh reviewer.
