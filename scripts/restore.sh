#!/usr/bin/env bash
# Restores an encrypted backup into a NEW or empty database; it never writes over one that
# holds tables. See docs/BACKUP_AND_RESTORE.md.
#
#   BACKUP_PASSPHRASE=... scripts/restore.sh <backup.dump.gpg> <new-database-name>
#       into the database server of the local Docker Compose stack
#
#   BACKUP_PASSPHRASE=... RESTORE_URL=<owner connection string> scripts/restore.sh <backup.dump.gpg>
#       into an existing, empty hosted database (needs psql and pg_restore)
set -euo pipefail

: "${BACKUP_PASSPHRASE:?Set BACKUP_PASSPHRASE to the passphrase the backup was made with}"
file=${1:?usage: restore.sh <backup.dump.gpg> [new-database-name]}
file=$(cd "$(dirname "$file")" && pwd)/$(basename "$file")
cd "$(dirname "$0")/.."

decrypt() {
    gpg --batch --quiet --pinentry-mode loopback --passphrase-fd 3 --decrypt "$file" 3<<<"$BACKUP_PASSPHRASE"
}

# Read it through once first: a wrong passphrase or an altered file must stop before any change
if [ -f "$file.sha256" ]; then
    (cd "$(dirname "$file")" && sha256sum --check --quiet "$(basename "$file").sha256")
fi
decrypt >/dev/null

if [ -n "${RESTORE_URL:-}" ]; then
    query() { psql "$RESTORE_URL" --no-psqlrc -v ON_ERROR_STOP=1 -tA -c "$1"; }
    load() { pg_restore --exit-on-error --single-transaction --no-owner --dbname="$RESTORE_URL"; }
    if [ "$(query "select count(*) from pg_tables where schemaname = 'public'")" != 0 ]; then
        echo "The target database is not empty; nothing was changed" >&2
        exit 1
    fi
else
    database=${2:?name the database to create, such as atm_restored}
    if ! [[ $database =~ ^[a-z_][a-z0-9_]{0,62}$ ]]; then
        echo "A database name is lower-case letters, digits and underscores" >&2
        exit 1
    fi
    # Fails if the database already exists
    docker compose exec -T db createdb -U atm_owner "$database"
    query() { docker compose exec -T db psql -U atm_owner -d "$database" --no-psqlrc -v ON_ERROR_STOP=1 -tA -c "$1"; }
    load() { docker compose exec -T db pg_restore --exit-on-error --single-transaction -U atm_owner -d "$database"; }
fi

decrypt | load

# What the database can check by itself. The hashes are recomputed by the application's
# verification: see the document.
problems=$(query "
    select (select count(*) from (select transaction_id from ledger_entries group by transaction_id
                                  having sum(amount) <> 0 or count(*) <> 2) unbalanced)
         + (select count(*) from accounts a where a.user_id is not null and a.balance <>
              coalesce((select sum(l.amount) from ledger_entries l where l.account_id = a.id), 0))
         + (select count(*) from (select prev_hash, lag(hash, 1, repeat('0', 64)) over (order by seq) as before
                                  from ledger_entries) chain where prev_hash <> before)
         + (select count(*) from ledger_head where last_hash <>
              coalesce((select hash from ledger_entries order by seq desc limit 1), repeat('0', 64)))")

query "select 'users ' || count(*) from users"
query "select 'transactions ' || count(*) from transactions"
query "select 'ledger entries ' || count(*) from ledger_entries"
query "select 'schema version ' || max(version) from flyway_schema_history where success"
echo "ledger problems $problems"
[ "$problems" = 0 ]
