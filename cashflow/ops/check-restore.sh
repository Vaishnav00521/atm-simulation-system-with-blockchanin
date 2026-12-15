#!/bin/sh
# Proves a backup can be read back: restores it into a spare database, prints how many rows
# each table holds, then drops the spare. The live database is not touched.
# Usage: check-restore.sh [/backups/cashflow-....dump]   (newest when not given)
set -eu
file=${1:-$(ls -1 /backups/cashflow-*.dump | tail -n 1)}
spare=restore_check

dropdb --if-exists "$spare"
createdb "$spare"
trap 'dropdb --if-exists "$spare"' EXIT
pg_restore --exit-on-error -d "$spare" "$file"

echo "restored: $file"
tables=$(psql -d "$spare" -At -c "select tablename from pg_tables where schemaname = 'public' order by 1")
for table in $tables; do
    echo "$table $(psql -d "$spare" -At -c "select count(*) from $table")"
done
