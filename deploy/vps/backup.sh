#!/bin/sh
# Dump of the accounts' database (vigie-backup.timer, every day). Dumps are removed after 5 days: with the host's
# own backups of the disk (kept 2 days at most), a deleted account is gone from every daily copy within 7 days, as
# the privacy page says. The limit is written 4 days and a half (6480 minutes): the timer starts up to 15 minutes late,
# at random, and a dump a few minutes short of 5 days would stay a sixth one.
#   Restore: podman exec -i vigie-db pg_restore -U vigie -d vigie --clean --if-exists < ~/vigie/backups/<file>
set -eu
umask 077
dir="$HOME/vigie/backups"
mkdir -p "$dir"
file="$dir/vigie-$(date -u +%Y%m%dT%H%MZ).dump"
podman exec vigie-db pg_dump -U vigie -d vigie --format=custom >"$file.part"
mv "$file.part" "$file"
find "$dir" -name 'vigie-*.dump' -mmin +6480 -delete
find "$dir" -name '*.part' -mtime +0 -delete
echo "dump: $file ($(du -h "$file" | cut -f1))"
