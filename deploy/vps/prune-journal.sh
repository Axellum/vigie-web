#!/usr/bin/env bash
# Deletes the archived journal files of one user that hold nothing younger than <days> days. On a host that is already
# managed the journal belongs to the host, which keeps its own settings: there setup.sh runs this every day for the user
# vigie, whose journal holds the logs of the containers, and the rest of the host keeps its history.
#   prune-journal.sh [user] [days] [journal directory]     as root; vigie, 14 and /var/log/journal by default
# A file goes once it was last written more than <days> days ago: journald writes an archived file no more, so its last
# write is at or after its last entry, and no entry younger than <days> days goes. Only the archived files of that user
# go (user-<uid>@...journal, and the ones journald set aside as damaged, ...journal~): never the file it writes
# (user-<uid>.journal), nor those of the system or of the other users. Each file holds a day at most (MaxFileSec=1day)
# and this runs every day, so an entry is kept <days> days at least and <days> + 2 at most.
set -euo pipefail

user=${1:-vigie}
days=${2:-14}
dir=${3:-/var/log/journal}

case $days in '' | *[!0-9]* | 0) echo "prune-journal: days must be a whole number above 0, not '$days'" >&2; exit 2 ;; esac
case $user in
'' | *[!0-9]*) uid=$(id -u -- "$user") ;;
*) uid=$user ;;
esac

# The files sit in one folder per machine (/var/log/journal/<machine id>/), never deeper.
find "$dir" -mindepth 2 -maxdepth 2 -type f \( -name "user-$uid@*.journal" -o -name "user-$uid@*.journal~" \) \
	-mmin "+$((days * 24 * 60))" -print -delete
