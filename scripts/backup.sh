#!/usr/bin/env bash
# Encrypted backup of the database. See docs/BACKUP_AND_RESTORE.md.
#
#   BACKUP_PASSPHRASE=... scripts/backup.sh [output-folder]
#
# By default it dumps the database of the local Docker Compose stack. Set DATABASE_URL (the
# owner's connection string) to dump a hosted database, which needs pg_dump installed.
# Nothing unencrypted is written to disk.
set -euo pipefail

: "${BACKUP_PASSPHRASE:?Set BACKUP_PASSPHRASE to a long passphrase that is kept apart from the backups}"
if [ "${#BACKUP_PASSPHRASE}" -lt 16 ]; then
    echo "BACKUP_PASSPHRASE must be at least 16 characters" >&2
    exit 1
fi

root=$(cd "$(dirname "$0")/.." && pwd)
folder=${1:-$root/backups}
umask 077
mkdir -p "$folder"
folder=$(cd "$folder" && pwd)
cd "$root"

name="atm-$(date -u +%Y%m%dT%H%M%SZ).dump.gpg"
partial="$folder/$name.partial"
trap 'rm -f "$partial"' EXIT

dump() {
    if [ -n "${DATABASE_URL:-}" ]; then
        pg_dump --format=custom "$DATABASE_URL"
    else
        docker compose exec -T db pg_dump --format=custom -U atm_owner -d atm
    fi
}

# The passphrase goes in on its own file descriptor, so that it is not in the process list
dump | gpg --batch --quiet --pinentry-mode loopback --passphrase-fd 3 \
    --symmetric --cipher-algo AES256 --s2k-digest-algo SHA512 --compress-algo none \
    --output "$partial" 3<<<"$BACKUP_PASSPHRASE"

mv "$partial" "$folder/$name"
(cd "$folder" && sha256sum "$name" > "$name.sha256")
echo "$folder/$name"
