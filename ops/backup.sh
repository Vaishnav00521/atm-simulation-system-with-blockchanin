#!/bin/sh
# Writes one database dump a day into /backups and removes old ones.
# "backup.sh once" writes a single dump now.
set -eu
umask 077

dump() {
    name=/backups/cashflow-$(date -u +%Y%m%d-%H%M%S).dump
    pg_dump -Fc -f "$name.part" || { rm -f "$name.part"; return 1; }
    mv "$name.part" "$name"
    # Only after a good dump, so failures never eat the old copies
    find /backups -name 'cashflow-*.dump' -mtime +"${KEEP_DAYS:-14}" -delete
    echo "backup written: $name"
}

if [ "${1:-}" = once ]; then
    dump
    exit
fi
while true; do
    dump || echo "BACKUP FAILED" >&2
    sleep 86400
done
