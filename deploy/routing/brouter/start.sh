#!/bin/sh
# Starts BRouter with its output going through log.sed. Java takes the place of this shell (exec), so that it receives the
# stop of the container; the filter reads a named pipe beside it. Should the filter stop, BRouter goes on without a log.
set -eu
home=/opt/brouter
pipe=/tmp/brouter-log

mkdir -p /profiles2 /segments4
cp -n "$home"/default_profiles/* /profiles2/ 2>/dev/null || true

rm -f "$pipe"
mkfifo -m 600 "$pipe"
sed -u -E -f "$home/log.sed" <"$pipe" &

# JAVA_OPTS holds several options: split on purpose.
# shellcheck disable=SC2086
exec java ${JAVA_OPTS:--Xmx1500m -Xms256m} -cp "$home/brouter-1.7.10-all.jar" btools.server.RouteServer \
	/segments4 /profiles2 /profiles2 "${BROUTER_PORT:-17777}" "${BROUTER_THREADS:-2}" 0.0.0.0 >"$pipe" 2>&1
