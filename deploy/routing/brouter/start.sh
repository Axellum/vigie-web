#!/bin/sh
# Starts BRouter with its output going through log.sed, which reads a named pipe. This shell stays the first process of the
# container: it hands its stop on to Java, then waits for the filter, so that the last lines, the ones that say why BRouter
# ended, are written. Should the filter stop, BRouter goes on without a log.
set -eu
home=/opt/brouter
pipe=/tmp/brouter-log

mkdir -p /profiles2 /segments4
cp -n "$home"/default_profiles/* /profiles2/ 2>/dev/null || true

rm -f "$pipe"
mkfifo -m 600 "$pipe"
sed -u -E -f "$home/log.sed" <"$pipe" &
filter=$!

# JAVA_OPTS holds several options: split on purpose.
# shellcheck disable=SC2086
java ${JAVA_OPTS:--Xmx1500m -Xms256m} -cp "$home/brouter-1.7.10-all.jar" btools.server.RouteServer \
	/segments4 /profiles2 /profiles2 "${BROUTER_PORT:-17777}" "${BROUTER_THREADS:-2}" 0.0.0.0 >"$pipe" 2>&1 &
java=$!
trap 'kill -TERM "$java" 2>/dev/null || true' TERM INT

code=0
wait "$java" || code=$?
# The stop ends the wait above while Java is still closing.
while kill -0 "$java" 2>/dev/null; do
	code=0
	wait "$java" || code=$?
done
wait "$filter" || true
exit "$code"
