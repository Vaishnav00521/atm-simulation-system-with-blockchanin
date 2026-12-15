# Database

PostgreSQL 17. Flyway owns the schema; Hibernate only checks that the entities match it
(`ddl-auto=validate`).

## Accounts

| Database account | Used by | May |
| --- | --- | --- |
| Owner (`atm_owner`) | Flyway migrations, backups | Everything |
| Application (`atm_app`) | The running API | Only what the grants below allow |

[db/init/01-app-user.sql](../backend/db/init/01-app-user.sql) creates the application account. In
production the API refuses to start if its account can change the ledger, transactions or audit log.

## Migrations

| File in [db/migration](../backend/src/main/resources/db/migration/) | Adds |
| --- | --- |
| `V1__ledger_schema.sql` | Users, accounts, transactions, ledger, idempotency keys, audit log, sessions, passkeys, recovery codes, standing orders, fraud alerts, triggers, grants |
| `V2__payment_approvals.sql` | `payment_approvals`, and `scheduled_transactions.approval_id` |
| `V3__fraud_and_devices.sql` | `known_devices`, and narrower rights on `fraud_alerts` |
| `V4__account_controls.sql` | `account_controls`, `notices`, and `scheduled_transactions.skip_next` and `notified_for` |

**Never edit a migration that has been applied.** Add the next number. A new table needs its own
`grant` to `${appUser}`, or the API cannot use it.

## Relationships

```
roles ──< users ──< accounts ──< ledger_entries >── transactions
            │                                          ▲
            ├──< idempotency_keys ─────────────────────┤
            ├──< payment_approvals ────────────────────┤
            ├──< fraud_alerts ─────────────────────────┘
            ├──< refresh_tokens
            ├──< passkeys
            ├──< totp_recovery_codes
            ├──< known_devices
            └──< scheduled_transactions ──> payment_approvals

audit_log     (keyed by username, not by id)
ledger_head   (one row: the end of the hash chain)
```

## Tables

### `roles`
`name` varchar(16), primary key. Holds `USER` and `ADMIN`.

### `users`

| Column | Type | Notes |
| --- | --- | --- |
| `id` | bigint | identity |
| `username` | varchar(255) | unique on `lower(username)` |
| `password` | varchar(255) | BCrypt hash |
| `role` | varchar(16) | references `roles`, default `USER` |
| `account_number` | varchar(500) | encrypted |
| `kyc_verified` | boolean | set at registration; no real check |
| `anti_phishing_phrase` | varchar(255) | shown before the password |
| `totp_secret` | varchar(500) | encrypted |
| `totp_enabled` | boolean | |
| `totp_last_step` | bigint | so that each code works once |
| `webauthn_user_handle` | bytea | unique |

### `accounts`
`id`, `user_id` (references `users`), `code` varchar(32), `currency` varchar(3),
`balance` numeric(19,2).

A row is either a **customer account** (`user_id` and `balance` set, balance never negative) or a
**bank account** (`code` set, no balance). The bank accounts are `CASH` (the other side of deposits
and withdrawals) and `OPENING` (the source of starting balances). One account per user.

### `transactions` (append-only)

| Column | Type | Notes |
| --- | --- | --- |
| `id` | bigint | identity |
| `reference_id` | varchar(64) | unique, `TXN-` and 32 hex characters |
| `type` | varchar(16) | `OPENING`, `DEPOSIT`, `WITHDRAW`, `TRANSFER` |
| `currency` | varchar(3) | |
| `amount` | numeric(19,2) | above zero |
| `status` | varchar(16) | always `SUCCESS`; refused attempts are only in the audit log |
| `payer_id` | bigint | null for money from the bank |
| `payee_id` | bigint | null for money to the bank |
| `created_at` | timestamptz(6) | |

A check keeps the parties consistent with the type, and a transfer to oneself is impossible.

### `ledger_entries` (append-only)

| Column | Type | Notes |
| --- | --- | --- |
| `seq` | bigint | primary key, position in the chain |
| `transaction_id` | bigint | references `transactions` |
| `account_id` | bigint | references `accounts` |
| `amount` | numeric(19,2) | signed, never zero |
| `balance_after` | numeric(19,2) | customer side only, never negative |
| `created_at` | timestamptz(6) | |
| `prev_hash` | varchar(64) | hash of entry `seq - 1` |
| `hash` | varchar(64) | unique |

At most one row per transaction and account. The deferred trigger `ledger_entries_balance`
refuses a commit where a transaction's rows do not add to zero.

### `ledger_head`
One row (`id` = 1): `last_seq`, `last_hash`. Starts at 0 and 64 zeros. Locked while appending.

### `idempotency_keys`
Primary key `(user_id, idempotency_key)`; `request_hash`, `transaction_id`, `created_at`.

### `payment_approvals`

| Column | Notes |
| --- | --- |
| `id` | uuid |
| `user_id` | |
| `action` | `WITHDRAW`, `TRANSFER`, `SCHEDULE_WITHDRAW`, `SCHEDULE_TRANSFER`, `CHANGE_SECURITY` |
| `amount` | required except for `CHANGE_SECURITY` |
| `recipient`, `cron_expression` | part of what was approved |
| `method` | `PASSKEY` or `TOTP` |
| `created_at`, `expires_at` | |
| `used_at`, `transaction_id` | the only columns the application may update |

### `audit_log` (append-only)
`id`, `username`, `action`, `detail` varchar(255), `ip_address`, `outcome`, `created_at`.
Index on `(username, created_at)`. Events that belong to no account use `(system)` or `(network)`,
which nobody can register.

### `refresh_tokens`
One row per signed-in browser: `id` (session id), `user_id`, `token_hash`, `previous_hash`,
`rotated_at`, `created_at`, `last_used_at`, `expires_at`, `revoked_at`, `ip_address`, `user_agent`.
Only hashes of tokens are stored. `expires_at` is the end of the idle time.

### `passkeys`
`id`, `user_id`, `credential_id` (unique), `public_key`, `sign_count`, `label`, `created_at`,
`last_used_at`.

### `totp_recovery_codes`
`id`, `user_id`, `code_hash`, `used_at`. Unique on `(user_id, code_hash)`.

### `scheduled_transactions`
`id`, `user_id`, `type`, `currency`, `amount`, `target_address` (recipient's username),
`cron_expression`, `next_execution_time`, `active`, `approval_id`, `skip_next` (the next run is
skipped once), `notified_for` (the run a notice was already written for, so each run is announced once).

### `account_controls`
One row per user who has ever frozen or set a limit. `user_id` (key), `frozen_at` (set while
frozen), `own_daily_limit`, `own_weekly_limit`, `pending_daily_limit`, `pending_weekly_limit`,
`limit_raise_at` (when a waiting raise takes effect, 24 hours after it was asked for),
`updated_at`. A freeze is read under the account's row lock, like a payment.

### `notices`
What the account will do or did, for the person: `id`, `user_id`, `kind` (`UPCOMING_RUN`,
`RUN_SKIPPED`, `RUN_FAILED`, `SCHEDULE_OFF`, `LIMIT_CHANGED`), `detail`, `schedule_id`,
`created_at`, `read_at`. Written by the application, never edited: only `read_at` can change.

### `integration_links`
A person's link to a business in the Cashflow Platform (migration `V5`). `id` (uuid), `user_id`,
`state` (`PENDING`, `CONNECTED`, `PAUSED`, `ERROR`, `DISCONNECTED`; "syncing" is worked out from the
queue, not stored), `scopes` (`TRANSACTIONS`, optionally `BALANCE`), `consent_version`, `consented_at`,
`code_hash` and `code_expires_at` (only the hash of the one-time code, cleared once it is used),
`cashflow_business_id`, `connected_at`, `paused_at`, `last_sync_at`, `problem` (in words),
`next_sequence`. One link per person that is not disconnected (a unique index).

### `integration_outbox` (events are never changed)
A completed transaction waiting to be sent: `event_id` (uuid), `link_id`, `sequence`,
`source_transaction_id`, `kind` (`DEPOSIT`, `WITHDRAWAL`, `TRANSFER_OUT`, `TRANSFER_IN`), `amount`,
`currency`, `balance_after` (only if the person shared it), `occurred_at`, `trace_id`, and how delivery
is going: `status` (`PENDING`, `DELIVERED`, `DEAD`, `DROPPED`), `attempts`, `next_attempt_at`,
`last_error`, `delivered_at`. Written in the same transaction as the payment. Unique on
`(link_id, source_transaction_id, kind)` and on `(link_id, sequence)`. It holds no name, note or
counterparty.

### `integration_dead_letter`
An event that could not be delivered: `event_id`, `reason` (in words, no amounts), `attempts`,
`died_at`, `retried_at`.

### `integration_reconciliation`
The daily comparison, one row per link and day checked: `link_id`, `day`, what the bank holds
(`bank_count`, `bank_in`, `bank_out`) and what the Cashflow Platform reports (`their_*`, empty if it
did not answer), `ok`, `note`, `checked_at`.

### `known_devices`
`id`, `user_id`, `device_hash`, `user_agent`, `first_seen_at`, `last_seen_at`.
Unique on `(user_id, device_hash)`.

### `fraud_alerts`
`id`, `user_id`, `kind` (`LARGE_AMOUNT`, `NEW_DEVICE`, `REPEATED_FAILURES`), `detail`,
`transaction_id`, `created_at`, `acknowledged_at`.

## What the application account may do

| Tables | Select | Insert | Update | Delete |
| --- | :---: | :---: | :---: | :---: |
| `roles` | yes | | | |
| `users`, `idempotency_keys`, `scheduled_transactions` | yes | yes | yes | |
| `accounts` | yes | yes | `balance` only | |
| `transactions`, `ledger_entries`, `audit_log` | yes | yes | | |
| `ledger_head` | yes | | yes | |
| `payment_approvals` | yes | yes | `used_at`, `transaction_id` | yes |
| `fraud_alerts` | yes | yes | `acknowledged_at` | |
| `account_controls` | yes | yes | yes | |
| `notices` | yes | yes | `read_at` | |
| `integration_links` | yes | yes | yes | |
| `integration_outbox` | yes | yes | `status`, `attempts`, `next_attempt_at`, `last_error`, `delivered_at` | |
| `integration_dead_letter` | yes | yes | `retried_at` | |
| `integration_reconciliation` | yes | yes | | |
| `refresh_tokens`, `passkeys`, `totp_recovery_codes`, `known_devices` | yes | yes | yes | yes |

## The ledger hash

The hash of an entry is SHA-256 over these lines, in this order:

```
v1
seq
transaction id
reference
type
payer id, or -
payee id, or -
account id
currency
amount, 2 decimal places
balance after, or -
created at, UTC, yyyy-MM-ddTHH:mm:ss.SSSSSSZ
previous hash
```

Verification reads everything in one consistent snapshot and reports missing or changed entries,
breaks in the chain, a mismatch with the checkpoint file, a head that does not match, unbalanced
transactions and balances that differ from their entries. Run it with
`GET /api/admin/ledger/verify`.

## Encrypted columns

`account_number` and `totp_secret` are stored as `v<key version>:` followed by the Base64 of the
IV, ciphertext and tag (AES-256-GCM). Changing the key is described in
[SETUP.md](SETUP.md#changing-the-encryption-key).

## Working with the database

```bash
docker compose exec db psql -U atm_owner -d atm        # as the owner
```

```sql
select version, description, success from flyway_schema_history;
select a.user_id, a.balance from accounts a where a.user_id is not null;
select * from ledger_head;
```

Connections: the pool size is `DB_POOL_SIZE` (10; Compose uses 40). Compose runs PostgreSQL with
`max_connections=200`. Backups are covered in [BACKUP_AND_RESTORE.md](BACKUP_AND_RESTORE.md).
