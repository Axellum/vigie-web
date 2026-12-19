#!/usr/bin/env python3
"""Alertmanager v2 webhook relay forwarding vmalert notifications to ntfy.sh.

Adds per-alert deduplication / repeat cooldown and quiet hours so vmalert's
periodic re-notifications (every evaluationInterval) never spam ntfy.sh.
"""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
import sys
import threading
from typing import Any, Callable
import urllib.error
import urllib.request

try:
    from zoneinfo import ZoneInfo
except ImportError:  # pragma: no cover
    ZoneInfo = None  # type: ignore[assignment]


DEFAULT_WARNING_REPEAT_S = 21600  # 6 hours
DEFAULT_CRITICAL_REPEAT_S = 3600  # 1 hour
DEFAULT_QUIET_START_HOUR = 23
DEFAULT_QUIET_END_HOUR = 7
RESOLVED_RETENTION_S = 86400


def _parse_iso_utc(raw: str | None) -> datetime | None:
    """Parse an RFC3339/ISO-8601 timestamp into an aware UTC datetime."""
    if not raw or not isinstance(raw, str):
        return None
    text = raw.strip()
    if not text or text.startswith("0001-"):
        return None
    if text.endswith("Z"):
        text = text[:-1] + "+00:00"
    try:
        dt = datetime.fromisoformat(text)
    except ValueError:
        return None
    if dt.tzinfo is None:
        return dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone.utc)


def _last_sunday_utc(year: int, month: int) -> datetime:
    """Return the last Sunday of ``month`` in ``year`` at 01:00 UTC (EU DST switch)."""
    if month == 12:
        next_month = datetime(year + 1, 1, 1, tzinfo=timezone.utc)
    else:
        next_month = datetime(year, month + 1, 1, tzinfo=timezone.utc)
    last_day = next_month - timedelta(days=1)
    days_since_sunday = (last_day.weekday() + 1) % 7
    sunday = last_day - timedelta(days=days_since_sunday)
    return sunday.replace(hour=1, minute=0, second=0, microsecond=0)


def _paris_hour(dt_utc: datetime) -> int:
    """Return the local hour (0..23) in Europe/Paris, without requiring tzdata."""
    utc = dt_utc.astimezone(timezone.utc)
    if ZoneInfo is not None:
        try:
            return utc.astimezone(ZoneInfo("Europe/Paris")).hour
        except Exception:
            pass
    dst_start = _last_sunday_utc(utc.year, 3)
    dst_end = _last_sunday_utc(utc.year, 10)
    offset_hours = 2 if dst_start <= utc < dst_end else 1
    return (utc + timedelta(hours=offset_hours)).hour


def is_quiet_hours(
    now: datetime,
    *,
    start_hour: int = DEFAULT_QUIET_START_HOUR,
    end_hour: int = DEFAULT_QUIET_END_HOUR,
) -> bool:
    """Return True if ``now`` falls within the Europe/Paris quiet window."""
    if start_hour == end_hour:
        return False
    hour = _paris_hour(now)
    if start_hour > end_hour:
        return hour >= start_hour or hour < end_hour
    return start_hour <= hour < end_hour


def is_alert_resolved(
    alert: dict[str, Any], *, now: datetime | None = None
) -> bool:
    """Return True if an Alertmanager v2 alert object represents a resolved alert."""
    status = str(alert.get("status", "")).strip().lower()
    if status == "resolved":
        return True
    if status == "firing":
        return False
    ends_at = _parse_iso_utc(alert.get("endsAt"))
    if ends_at is None:
        return False
    ref_now = now or datetime.now(timezone.utc)
    return ends_at <= ref_now


def alert_fingerprint(alert: dict[str, Any]) -> tuple[tuple[str, str], ...]:
    """Stable key identifying an alert instance from its labels."""
    labels = alert.get("labels") if isinstance(alert.get("labels"), dict) else {}
    return tuple(sorted((str(k), str(v)) for k, v in labels.items()))


class AlertDeduplicator:
    """Filter Alertmanager v2 re-notifications by state transitions and cooldowns."""

    def __init__(
        self,
        *,
        warning_repeat_s: int = DEFAULT_WARNING_REPEAT_S,
        critical_repeat_s: int = DEFAULT_CRITICAL_REPEAT_S,
    ) -> None:
        self.warning_repeat_s = max(0, int(warning_repeat_s))
        self.critical_repeat_s = max(0, int(critical_repeat_s))
        self._lock = threading.Lock()
        # fingerprint -> (last_state: "firing"|"resolved", last_notified_ts: float)
        self._state: dict[tuple[tuple[str, str], ...], tuple[str, float]] = {}

    def _repeat_interval(self, alert: dict[str, Any]) -> int:
        labels = alert.get("labels") if isinstance(alert.get("labels"), dict) else {}
        severity = str(labels.get("severity", "warning")).lower()
        return self.critical_repeat_s if severity == "critical" else self.warning_repeat_s

    def filter_alerts(
        self, alerts: list[dict[str, Any]], *, now: datetime
    ) -> list[dict[str, Any]]:
        """Return only alerts that should be forwarded right now (does not commit state)."""
        now_ts = now.timestamp()
        selected: list[dict[str, Any]] = []
        with self._lock:
            self._prune_locked(now_ts)
            for alert in alerts:
                fp = alert_fingerprint(alert)
                resolved = is_alert_resolved(alert, now=now)
                prev = self._state.get(fp)
                if resolved:
                    # Only send RESOLVED once, and only if we had previously notified FIRING.
                    if prev is not None and prev[0] == "firing":
                        selected.append(alert)
                else:
                    repeat_s = self._repeat_interval(alert)
                    if (
                        prev is None
                        or prev[0] != "firing"
                        or (now_ts - prev[1]) >= repeat_s
                    ):
                        selected.append(alert)
        return selected

    def mark_sent(self, alerts: list[dict[str, Any]], *, now: datetime) -> None:
        """Record that ``alerts`` were successfully delivered at ``now``."""
        now_ts = now.timestamp()
        with self._lock:
            for alert in alerts:
                fp = alert_fingerprint(alert)
                state = "resolved" if is_alert_resolved(alert, now=now) else "firing"
                self._state[fp] = (state, now_ts)
            self._prune_locked(now_ts)

    def _prune_locked(self, now_ts: float) -> None:
        cutoff = now_ts - RESOLVED_RETENTION_S
        stale = [
            fp
            for fp, (state, ts) in self._state.items()
            if state == "resolved" and ts < cutoff
        ]
        for fp in stale:
            del self._state[fp]


def format_ntfy_message(
    alerts: list[dict[str, Any]],
    *,
    now: datetime | None = None,
    quiet_start_hour: int = DEFAULT_QUIET_START_HOUR,
    quiet_end_hour: int = DEFAULT_QUIET_END_HOUR,
) -> tuple[str, str, str, str]:
    """Build ``(title, priority, tags, body)`` for an Alertmanager v2 payload."""
    ref_now = now or datetime.now(timezone.utc)
    firing_count = 0
    resolved_count = 0
    has_critical_firing = False
    lines: list[str] = []

    first_name = "Vigie Alert"
    for idx, alert in enumerate(alerts):
        labels = alert.get("labels") if isinstance(alert.get("labels"), dict) else {}
        annotations = (
            alert.get("annotations")
            if isinstance(alert.get("annotations"), dict)
            else {}
        )
        alertname = str(labels.get("alertname", "Alert"))
        severity = str(labels.get("severity", "warning")).lower()
        resolved = is_alert_resolved(alert, now=ref_now)

        if idx == 0:
            first_name = alertname
        if resolved:
            resolved_count += 1
            state = "RESOLVED"
        else:
            firing_count += 1
            state = "FIRING"
            if severity == "critical":
                has_critical_firing = True

        context_keys = (
            "service",
            "provider",
            "name",
            "runtime",
            "loop",
            "job",
            "budget",
            "mountpoint",
            "api",
        )
        context_parts = [
            f"{k}={labels[k]}" for k in context_keys if k in labels and labels[k] != ""
        ]
        context = f" ({', '.join(context_parts)})" if context_parts else ""
        summary = str(
            annotations.get("summary") or annotations.get("description") or ""
        ).strip()
        line = f"[{state}] {alertname} [{severity}]{context}"
        if summary:
            line += f": {summary}"
        lines.append(line)

    quiet = is_quiet_hours(
        ref_now, start_hour=quiet_start_hour, end_hour=quiet_end_hour
    )

    if firing_count > 0 and resolved_count == 0:
        prefix = f"FIRING ({firing_count})" if firing_count > 1 else "FIRING"
        if has_critical_firing:
            priority = "urgent"
            tags = "rotating_light"
        else:
            priority = "low" if quiet else "high"
            tags = "warning"
    elif resolved_count > 0 and firing_count == 0:
        prefix = f"RESOLVED ({resolved_count})" if resolved_count > 1 else "RESOLVED"
        priority = "low"
        tags = "white_check_mark"
    else:
        prefix = f"FIRING {firing_count} / RESOLVED {resolved_count}"
        if has_critical_firing:
            priority = "urgent"
        else:
            priority = "low" if quiet else "default"
        tags = "warning"

    extra = f" (+{len(alerts) - 1})" if len(alerts) > 1 else ""
    title = f"[{prefix}] {first_name}{extra}"
    return title, priority, tags, "\n".join(lines)


def _sanitize_header_value(value: str) -> str:
    """Strip CR/LF control chars and coerce to latin-1 safe HTTP header text."""
    cleaned = (
        value.replace("\r", " ")
        .replace("\n", " ")
        .replace("\x00", "")
        .replace("\u2014", "-")
        .replace("\u2013", "-")
    )
    cleaned = " ".join(cleaned.split())
    return cleaned.encode("latin-1", errors="replace").decode("latin-1")


def send_to_ntfy(
    *,
    topic: str,
    base_url: str,
    title: str,
    priority: str,
    tags: str,
    body: str,
    timeout: float = 10.0,
) -> int:
    """POST a notification message to ntfy and return the HTTP status code."""
    clean_base = base_url.rstrip("/")
    clean_topic = topic.strip().lstrip("/")
    url = f"{clean_base}/{clean_topic}"
    req = urllib.request.Request(
        url,
        data=body.encode("utf-8"),
        method="POST",
        headers={
            "Title": _sanitize_header_value(title),
            "Priority": _sanitize_header_value(priority),
            "Tags": _sanitize_header_value(tags),
            "Content-Type": "text/plain; charset=utf-8",
        },
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return int(resp.status)


SenderFn = Callable[[str, str, str, str], int]


def make_handler(
    *,
    topic_getter: Callable[[], str],
    base_url: str = "https://ntfy.sh",
    sender: SenderFn | None = None,
    now_fn: Callable[[], datetime] = lambda: datetime.now(timezone.utc),
    warning_repeat_s: int = DEFAULT_WARNING_REPEAT_S,
    critical_repeat_s: int = DEFAULT_CRITICAL_REPEAT_S,
    quiet_start_hour: int = DEFAULT_QUIET_START_HOUR,
    quiet_end_hour: int = DEFAULT_QUIET_END_HOUR,
) -> type[BaseHTTPRequestHandler]:
    """Create an HTTP handler accepting Alertmanager v2 webhooks on ``/api/v2/alerts``."""

    dedup = AlertDeduplicator(
        warning_repeat_s=warning_repeat_s,
        critical_repeat_s=critical_repeat_s,
    )

    def _default_sender(title: str, priority: str, tags: str, body: str) -> int:
        return send_to_ntfy(
            topic=topic_getter(),
            base_url=base_url,
            title=title,
            priority=priority,
            tags=tags,
            body=body,
        )

    dispatch = sender or _default_sender

    class RelayHandler(BaseHTTPRequestHandler):
        def do_GET(self) -> None:
            path = self.path.split("?", 1)[0]
            if path in ("/healthz", "/"):
                body = b"ok\n"
                self.send_response(200)
                self.send_header("Content-Type", "text/plain; charset=utf-8")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
                return
            self._send_json(404, {"error": "not found"})

        def do_POST(self) -> None:
            path = self.path.split("?", 1)[0]
            if path != "/api/v2/alerts":
                self._send_json(404, {"error": "not found"})
                return

            topic = topic_getter().strip()
            if not topic:
                self._send_json(500, {"error": "ntfy topic not configured"})
                return

            try:
                length = int(self.headers.get("Content-Length", "0"))
            except ValueError:
                self._send_json(400, {"error": "invalid content-length"})
                return
            if length <= 0 or length > 1_048_576:
                self._send_json(400, {"error": "invalid payload size"})
                return

            raw = self.rfile.read(length)
            try:
                payload = json.loads(raw.decode("utf-8"))
            except (UnicodeDecodeError, ValueError):
                self._send_json(400, {"error": "invalid json"})
                return

            if not isinstance(payload, list):
                self._send_json(400, {"error": "expected json array"})
                return

            alerts = [item for item in payload if isinstance(item, dict)]
            if not alerts:
                self._send_json(200, {"status": "empty"})
                return

            now = now_fn()
            to_send = dedup.filter_alerts(alerts, now=now)
            suppressed = len(alerts) - len(to_send)
            if not to_send:
                self._send_json(
                    200,
                    {"status": "suppressed", "forwarded": 0, "suppressed": suppressed},
                )
                return

            title, priority, tags, body = format_ntfy_message(
                to_send,
                now=now,
                quiet_start_hour=quiet_start_hour,
                quiet_end_hour=quiet_end_hour,
            )
            try:
                upstream_status = dispatch(title, priority, tags, body)
            except (
                urllib.error.URLError,
                http.client.HTTPException,
                ValueError,
                UnicodeError,
                TimeoutError,
                OSError,
            ) as exc:
                detail = (
                    f"{type(exc).__name__} HTTP {exc.code}"
                    if isinstance(exc, urllib.error.HTTPError)
                    else type(exc).__name__
                )
                print(
                    f"ntfy-relay upstream error: {detail}",
                    file=sys.stderr,
                    flush=True,
                )
                self._send_json(502, {"error": "upstream delivery failed"})
                return

            dedup.mark_sent(to_send, now=now)
            print(
                f"ntfy-relay forwarded {len(to_send)} alert(s) "
                f"(suppressed {suppressed}, priority={priority}) -> HTTP {upstream_status}",
                flush=True,
            )
            self._send_json(
                200,
                {
                    "status": "ok",
                    "forwarded": len(to_send),
                    "suppressed": suppressed,
                },
            )

        def _send_json(self, code: int, obj: dict[str, Any]) -> None:
            body = (json.dumps(obj) + "\n").encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, format: str, *args: object) -> None:
            return

    return RelayHandler


def main() -> None:
    host = os.environ.get("NTFY_RELAY_HOST", "0.0.0.0")
    port = int(os.environ.get("NTFY_RELAY_PORT", "9095"))
    base_url = os.environ.get("NTFY_BASE_URL", "https://ntfy.sh")
    warning_repeat_s = int(
        os.environ.get("NTFY_WARNING_REPEAT_SECONDS", str(DEFAULT_WARNING_REPEAT_S))
    )
    critical_repeat_s = int(
        os.environ.get("NTFY_CRITICAL_REPEAT_SECONDS", str(DEFAULT_CRITICAL_REPEAT_S))
    )
    quiet_start = int(
        os.environ.get("NTFY_QUIET_START_HOUR", str(DEFAULT_QUIET_START_HOUR))
    )
    quiet_end = int(
        os.environ.get("NTFY_QUIET_END_HOUR", str(DEFAULT_QUIET_END_HOUR))
    )
    handler = make_handler(
        topic_getter=lambda: os.environ.get("NTFY_TOPIC", ""),
        base_url=base_url,
        warning_repeat_s=warning_repeat_s,
        critical_repeat_s=critical_repeat_s,
        quiet_start_hour=quiet_start,
        quiet_end_hour=quiet_end,
    )
    server = ThreadingHTTPServer((host, port), handler)
    print(
        f"ntfy-relay listening on {host}:{port} "
        f"(repeat warning={warning_repeat_s}s critical={critical_repeat_s}s "
        f"quiet={quiet_start:02d}h-{quiet_end:02d}h Europe/Paris)",
        flush=True,
    )
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()

