# Backup and restore

## What a backup holds

[scripts/backup.sh](../scripts/backup.sh) dumps the whole database: accounts, the ledger, the
audit log and fraud alerts. It encrypts the dump with AES-256 (GnuPG) as it is read, so nothing
unencrypted reaches the disk, and writes a SHA-256 checksum beside it.

Three things are **not** in it, and a restore needs them:

| Keep separately | Without it |
| --- | --- |
| `BACKUP_PASSPHRASE` | The backup cannot be opened |
| `VAULT_AES_KEY` (and any key it replaced since the backup) | Account numbers and two-factor secrets cannot be read, and the API refuses to start |
| The ledger checkpoint file (`LEDGER_CHECKPOINT_FILE`) | Nothing outside the database vouches for the restored ledger |

Do not store the passphrase or the keys with the backups.

The scripts need `bash` and `gpg` (on Windows, Git Bash has both).

## Making a backup

From the Docker Compose stack, from the project folder:

```bash
export BACKUP_PASSPHRASE='<at least 16 characters>'
scripts/backup.sh                 # writes backups/atm-<time>.dump.gpg
```

From a hosted database, with `pg_dump` 17 installed, pass the owner's connection string without
the password in it, so that it does not show in the process list:

```bash
export DATABASE_URL='postgresql://<owner>@<host>/<database>?sslmode=verify-full'
export PGPASSWORD='<owner password>'
scripts/backup.sh /path/to/backups
```

Nothing schedules backups or copies them elsewhere. Run the script from cron (or your host's
scheduler), copy the files off the machine, and delete old ones according to how long you need
them. For example, nightly:

```
0 2 * * * cd /srv/atm && BACKUP_PASSPHRASE="$(cat /etc/atm/backup-passphrase)" scripts/backup.sh /srv/backups
```

## Restoring

A restore always goes into a new or empty database, so the current one stays as it is.

### Docker Compose

```bash
export BACKUP_PASSPHRASE='<the passphrase used for the backup>'
scripts/restore.sh backups/atm-<time>.dump.gpg atm_restored
```

The script reads the file through once before changing anything, restores it, and checks that
every transaction has two sides that cancel, every balance equals its ledger entries and the
hash chain links up. It ends with `ledger problems 0`.

To run the application on the restored copy, add `DB_NAME=atm_restored` to `.env` and run
`docker compose up -d backend`. Then:

1. Sign in with an account that has two-factor on. This shows the vault key is the right one.
2. As the administrator, call `GET /api/admin/ledger/verify`, which recomputes every hash.

Removing `DB_NAME` and running the same command goes back to the original database.

### A hosted database

Create an empty database, and the application's account if the server does not have it
([db/init/01-app-user.sql](../backend/db/init/01-app-user.sql)). Then, with `psql` and `pg_restore`
installed:

```bash
export RESTORE_URL='postgresql://<owner>@<host>/<empty database>?sslmode=verify-full'
export PGPASSWORD='<owner password>'
scripts/restore.sh /path/to/atm-<time>.dump.gpg
```

Point `DB_URL` at it and start the API.

### The checkpoint after restoring an older backup

The checkpoint file remembers the latest hash the running system saw. A backup taken before that
lacks the entries written since, and verification says so: *"The checkpoint kept outside names
entry N, which is not there"*. That is correct, and it tells you how much was lost. Once you have
recorded it, keep the old file and point `LEDGER_CHECKPOINT_FILE` at a new one.

## What has been tested

Restore drill, 14 December 2026, on a throwaway Docker Compose stack:

| Step | Result |
| --- | --- |
| Backup of a database with an account, two-factor, three transactions and an alert | Encrypted file and checksum written |
| Restore into a new database | 1 user, 3 transactions, 6 ledger entries, 0 ledger problems |
| Application started on the restored copy | Sign-in with a two-factor code worked; balance and alert as before; full verification found no problems |
| Wrong passphrase | Refused; no database created |
| Restore over an existing database | Refused |
| File changed by one bit | Refused |

Not tested: the hosted-database commands (`DATABASE_URL`, `RESTORE_URL`), scheduled runs and
copying to other storage. Repeat the drill after setting up hosting, and every few months after.
