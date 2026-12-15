#!/bin/sh
# Replaces the live database with a backup. Stop the app first. All or nothing.
# Usage: CONFIRM=yes restore.sh /backups/cashflow-....dump
set -eu
file=${1:?which backup? for example /backups/cashflow-20260101-000000.dump}
if [ "${CONFIRM:-}" != yes ]; then
    echo "This replaces every record with what $file holds. Run again with CONFIRM=yes."
    exit 1
fi
pg_restore --clean --if-exists --single-transaction -d "$PGDATABASE" "$file"
echo "restored: $file"
