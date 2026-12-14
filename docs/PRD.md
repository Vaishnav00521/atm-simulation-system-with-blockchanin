# Product requirements: Global ATM

## 1. Summary

Global ATM is a demonstration bank with a cash-machine style web interface. A person registers,
receives simulated money, and can withdraw it, transfer it to another user, schedule payments,
download statements and ask a read-only assistant about their account.

**All money is simulated.** No real bank, card network or payment provider is involved. The
product is built the way a real system would be, so that its ledger, sign-in and protections can
be shown and examined, but it is not a bank and must not be presented as one.

Earlier versions kept balances partly on a blockchain. This version replaces that with a
PostgreSQL double-entry ledger protected by a hash chain.

## 2. Goals

| # | Goal | How it is judged |
| --- | --- | --- |
| G1 | Money can never be created, lost or spent twice | The concurrency, duplicate and ledger tests pass |
| G2 | A change to history is detected | Editing a ledger row makes verification fail |
| G3 | A stolen password alone cannot move money | Every payment out needs a passkey or authenticator approval |
| G4 | A person always knows what happened to a payment | Each attempt shows Processing, Success or Failed |
| G5 | The project can be run and checked by someone else | One command starts it; tests run from a clean checkout |

## 3. Not goals

- Handling real money, or meeting banking, payment or KYC regulation.
- Cryptocurrency, wallets or smart contracts.
- More than one currency in one database.
- Running several copies of the API at once.
- A native mobile app.

## 4. Users

| User | Needs |
| --- | --- |
| Account holder | Register, sign in, see the balance, move money safely, read their history and alerts |
| Administrator (one account) | Check that the ledger is intact, see every fraud alert |
| Developer or operator | Set up, test, deploy, back up and debug the system |

## 5. Functional requirements

All requirements below are built unless marked otherwise.

### Accounts and sign-in

| ID | Requirement |
| --- | --- |
| A1 | Register with a username (3 to 32 letters, digits, `.`, `_`, `-`) and a password of at least 10 characters that is not common and does not contain the username |
| A2 | Usernames are unique without regard to case |
| A3 | Each user has one account in the configured currency (default INR) |
| A4 | In demonstration mode a new account starts with play money (default 1,00,000) |
| A5 | Before the password, the sign-in page shows the user's own security phrase |
| A6 | Optional two-factor sign-in with an authenticator app, with 10 one-time recovery codes |
| A7 | Optional sign-in with a passkey, without a password |
| A8 | Stay signed in across reloads and tabs while active; sign out, and sign out everywhere |
| A9 | Change the password, which ends every session |

### Money

| ID | Requirement |
| --- | --- |
| M1 | Withdraw, and transfer to another user by username |
| M2 | Deposit play money, only when the server is in demonstration mode |
| M3 | A balance can never be negative |
| M4 | Sending the same request twice moves money once |
| M5 | Each withdrawal and transfer is approved for its exact amount and recipient, and the approval works once |
| M6 | Money out is capped per rolling 24 hours (default 50,000) and 7 days (default 2,00,000) |
| M7 | Schedule a payment every day, every Monday or monthly; approved when it is created; up to 20 active |
| M8 | History with filters, a list of refused payments, a PDF receipt, a PDF statement and a CSV export |
| M9 | A withdrawal shows a clearly labelled simulated cash dispensing step |

### Protection and oversight

| ID | Requirement |
| --- | --- |
| P1 | The screen is covered when the user leaves it, and the session ends within ten idle minutes, in the browser and on the server |
| P2 | Fraud alerts for large payments, a sign-in from a new browser and repeated refusals |
| P3 | A record of sign-ins, payments and security changes that each user can read and nobody can edit |
| P4 | Rate limits on sign-in, codes, payments, the assistant and exports; addresses that keep attacking are blocked from signing in for a while |
| P5 | The administrator can verify the ledger, read all alerts and list blocked addresses (API only; there is no admin screen) |

### Assistant

| ID | Requirement |
| --- | --- |
| L1 | Answers questions about the signed-in user's balance and recent transactions |
| L2 | Cannot move money, prepare a payment or change a setting |
| L3 | Works without a model key for balance and history; with a key, answers other questions |
| L4 | Accepts questions in English, Spanish, Chinese, Hindi, Marathi and Gujarati |

### Other

| ID | Requirement |
| --- | --- |
| O1 | Navigation and assistant in six languages; the rest of the interface is English only |
| O2 | Optional one-way link to a separate business app, set when the web app is built |
| O3 | Balance and history update on screen as soon as money moves |

## 6. Non-functional requirements

| Area | Requirement |
| --- | --- |
| Correctness | Amounts are exact decimals with two places, never floating point |
| Integrity | Double entry, hash chain, append-only tables, scheduled verification |
| Security | See [SECURITY.md](SECURITY.md) |
| Availability | One API instance. Data survives restarts when the database and checkpoint file are on lasting disks |
| Capacity | Not measured on this version. See [the load tests](../loadtest/README.md) |
| Recovery | Encrypted backups with a tested restore, run by hand or by the host's scheduler |
| Privacy | Account numbers and authenticator secrets are encrypted in the database. The assistant sends a question and the balance to Google only when it cannot answer itself and a key is set |

## 7. Acceptance criteria

The release is acceptable when all of these hold:

1. All tests pass.
2. 100 withdrawals sent at once never overdraw an account.
3. A duplicated request charges once.
4. Editing a ledger row makes verification fail.

Which test proves which is listed in [TESTING.md](TESTING.md).

## 8. Known limitations

- One hash chain covers the whole ledger, so money is written one payment at a time.
- The checkpoint file protects against changes to the database only, not against someone who
  controls both the server and the database.
- Rate limits and pending passkey challenges are held in memory, so only one API instance can run.
- A user who loses their only passkey and has no authenticator app can sign in but cannot move money.
- Translations other than English have not been checked by native speakers.

## 9. Open decisions

| Decision | Current position |
| --- | --- |
| Where to host the database and backups | A hosted PostgreSQL and object storage are intended; neither is set up |
| Which account is the administrator | Set by `ADMIN_USERNAME`; not chosen |
| A staging copy for load testing | Not created |
| Admin screens in the web app | Not planned yet |
