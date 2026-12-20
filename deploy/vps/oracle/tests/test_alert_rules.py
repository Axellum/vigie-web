"""Checks on the vmalert rules and Gatus probes of the Oracle host that need no running vmalert."""

from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime, timezone
import importlib.util
from pathlib import Path
import re
import unittest

TESTS_DIR = Path(__file__).resolve().parent
ALERTS_FILE = TESTS_DIR.parent / "surveillance" / "vmalert" / "alerts.yml"
GATUS_FILE = TESTS_DIR.parent / "surveillance" / "config" / "config.yaml"
RELAY_FILE = TESTS_DIR.parent / "surveillance" / "ntfy-relay" / "relay.py"
BREAKERS_FILE = TESTS_DIR / "french_breakers_2026-12-12.txt"
MINUTES = {"m": 1, "h": 60}
# The replayed week: 12/12/2026 22:00 to 19/12/2026 22:00, Paris time (UTC+1).
WEEK_START, WEEK_END = 1797109200, 1797714000


def rule_blocks(name: str) -> list[str]:
    text = ALERTS_FILE.read_text(encoding="utf-8")
    return [part.split("- alert: ", 1)[0] for part in text.split(f"- alert: {name}\n")[1:]]


def rule_block(name: str) -> str:
    return rule_blocks(name)[0]


def alternatives(pattern: str) -> set[str]:
    return set(pattern.split("|"))


@dataclass(frozen=True)
class FamilyRule:
    family: str
    pattern: str
    window_s: int
    threshold: float
    hold_s: int

    @property
    def delay_min(self) -> float:
        # A source that goes down for good after a healthy spell: half the window to fill, then "for:".
        return (self.window_s * self.threshold + self.hold_s) / 60


def french_family_rules() -> list[FamilyRule]:
    rules = []
    for block in rule_blocks("VigieFrenchSourcesDown"):
        family = re.search(r"\n\s+family: (\w+)\n", block)
        expr = re.search(
            r'count\(avg_over_time\(\(vigie_api_provider_circuit_state\{provider=~"([^"]+)"\} > bool 0\)'
            r"\[(\d+)([mh]):30s\]\) >= ([0-9.]+)\) > 0\n",
            block,
        )
        hold = re.search(r"\n\s+for: (\d+)([mh])\n", block)
        assert family and expr and hold, block
        rules.append(
            FamilyRule(
                family=family.group(1),
                pattern=expr.group(1),
                window_s=int(expr.group(2)) * MINUTES[expr.group(3)] * 60,
                threshold=float(expr.group(4)),
                hold_s=int(hold.group(1)) * MINUTES[hold.group(2)] * 60,
            )
        )
    return rules


def recorded_breakers() -> tuple[int, int, dict[str, str]]:
    """The recorded breakers: first point, step, and per source one character per point (0, 1 or -)."""
    start = step = 0
    states: dict[str, str] = {}
    for line in BREAKERS_FILE.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        key, *rest = line.split(" ")
        if key == "start":
            start = int(rest[0])
        elif key == "step":
            step = int(rest[0])
        else:
            states[key] = "".join(state * int(count) for state, count in (run.split("*") for run in rest))
    return start, step, states


def load_relay():
    spec = importlib.util.spec_from_file_location("ntfy_relay", RELAY_FILE)
    assert spec and spec.loader
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


@dataclass
class Replay:
    fired: list[int]  # when each episode started to fire
    messages: list[tuple[int, str, str]]  # (time, FIRING or RESOLVED, ntfy priority)
    firing_at_end: bool
    onsets: list[int]  # for each episode, when the outage behind it began, or 0 if it is no single clean outage


def replay(rule: FamilyRule, relay) -> Replay:
    """Evaluate the rule every 30 s over the week as vmalert does, and pass its alerts through ntfy-relay.

    The expression is computed on the recorded points exactly as VictoriaMetrics computes the subquery (checked on
    20/12/2026: same 30 s instants for the four families over the week), then "for:" holds it pending.
    """
    start, step, states = recorded_breakers()
    sources = [name for name in states if re.fullmatch(rule.pattern, name)]
    points = rule.window_s // step
    sums: dict[str, tuple[list[int], list[int]]] = {}
    for name in sources:
        down, present = [0], [0]
        for state in states[name]:
            down.append(down[-1] + (state == "1"))
            present.append(present[-1] + (state != "-"))
        sums[name] = (down, present)

    def holds(i: int) -> bool:
        first = max(0, i - points + 1)
        for down, present in sums.values():
            count = present[i + 1] - present[first]
            if count and (down[i + 1] - down[first]) / count >= rule.threshold:
                return True
        return False

    def clean_onset(i: int) -> int:
        # A breaker not closed for the whole time since it opened, long enough to explain the alert alone.
        for name in sources:
            run = 0
            while i - run >= 0 and states[name][i - run] == "1":
                run += 1
            if run * step >= rule.window_s * rule.threshold and start + (i - run + 1) * step >= WEEK_START:
                return start + (i - run + 1) * step
        return 0

    dedup = relay.AlertDeduplicator()
    labels = {"alertname": "VigieFrenchSourcesDown", "family": rule.family, "severity": "warning"}
    result = Replay(fired=[], messages=[], firing_at_end=False, onsets=[])
    active_since: int | None = None
    firing = False
    for t in range(WEEK_START, WEEK_END + 1, 30):
        i = (t - start) // step
        now = datetime.fromtimestamp(t, timezone.utc)
        if holds(i):
            active_since = t if active_since is None else active_since
            if not firing and t - active_since >= rule.hold_s:
                firing = True
                result.fired.append(t)
                result.onsets.append(clean_onset(i))
            status = "firing" if firing else ""
        else:
            status = "resolved" if firing else ""
            active_since, firing = None, False
        if status:
            selected = dedup.filter_alerts([{"labels": labels, "status": status}], now=now)
            if selected:
                dedup.mark_sent(selected, now=now)
                _title, priority, _tags, _body = relay.format_ntfy_message(selected, now=now)
                result.messages.append((t, "RESOLVED" if status == "resolved" else "FIRING", priority))
    result.firing_at_end = firing
    return result


class AlertRulesTests(unittest.TestCase):
    def test_core_provider_alert_fires_within_an_hour(self) -> None:
        # After a healthy spell, a source that goes down for good has its breaker open all the time: the share of
        # the window reaches the threshold after window x threshold, then "for:" must hold.
        block = rule_block("VigieCoreProviderDown")
        window = re.search(r"\[(\d+)([mh]):30s\]\)\s*>=\s*([0-9.]+)", block)
        hold = re.search(r"\n\s+for: (\d+)([mh])", block)
        self.assertIsNotNone(window, block)
        self.assertIsNotNone(hold, block)
        assert window is not None and hold is not None
        window_min = int(window.group(1)) * MINUTES[window.group(2)]
        delay = window_min * float(window.group(3)) + int(hold.group(1)) * MINUTES[hold.group(2)]
        self.assertLess(delay, 60, f"fires {delay:.0f} min after the outage starts")

    def test_provider_rules_never_ring_at_night(self) -> None:
        # ntfy-relay sends "critical" as urgent even at night: the provider rules stay "warning".
        for name in (
            "VigieCoreProviderDown",
            "VigieProviderDown",
            "VigieFrenchSourcesDown",
            "VigieNoBreakerProviderFailing",
            "VigieProviderBudgetExhausted",
            "VigieProviderStaleHigh",
        ):
            for block in rule_blocks(name):
                with self.subTest(rule=name):
                    self.assertIn("severity: warning", block)

    def test_french_sources_alert_once_per_family(self) -> None:
        # Owner's choice of 20/12/2026: one alert per family of French sources, so that twenty Meteo-France
        # breakers opening together send one message. Each French source is in exactly one family, and in no
        # other provider rule.
        rules = french_family_rules()
        self.assertEqual([rule.family for rule in rules], ["meteofrance", "water", "sea", "other"])
        core = alternatives(re.search(r'provider=~"([^"]+)"', rule_block("VigieCoreProviderDown")).group(1))
        not_remaining = alternatives(re.search(r'provider!~"([^"]+)"', rule_block("VigieProviderDown")).group(1))
        families = [alternatives(rule.pattern) for rule in rules]
        self.assertEqual(sum(len(family) for family in families), len(set().union(*families)))
        self.assertEqual(set().union(*families), not_remaining - core)
        # The 33 French sources that published a breaker on the replayed week each fall in one family.
        _start, _step, states = recorded_breakers()
        self.assertEqual(len(states), 33)
        for name in states:
            with self.subTest(source=name):
                matches = [rule.family for rule in rules if re.fullmatch(rule.pattern, name)]
                self.assertEqual(len(matches), 1, matches)

    def test_meteo_france_alerts_within_an_hour_the_other_families_in_3h30(self) -> None:
        delays = {rule.family: rule.delay_min for rule in french_family_rules()}
        self.assertEqual(delays, {"meteofrance": 55, "water": 210, "sea": 210, "other": 210})

    def test_the_week_of_12_to_19_december_replayed(self) -> None:
        # The recorded breakers of the week, through the four rules and ntfy-relay's own code (warning: a repeat
        # every 6 h, low priority from 23:00 to 07:00 Paris time, one resolved message).
        relay = load_relay()
        replays = {rule.family: replay(rule, relay) for rule in french_family_rules()}

        def paris(t: int) -> str:
            return datetime.fromtimestamp(t + 3600, timezone.utc).strftime("%d/%m %H:%M")

        # Meteo-France: meteofrance_ensemble, already down when the week starts, then on 19/12 (still down at its
        # end), and the flapping of meteofrance_vigilance_overseas on 16/12. Water: vigicrues_flow, 17-18/12. Sea:
        # candhis_tr, the night of 15-16/12. Five episodes; with the five of the other rules, ten for the week.
        self.assertEqual(
            {family: [paris(t) for t in r.fired] for family, r in replays.items()},
            {
                "meteofrance": ["12/12 22:10", "16/12 09:57", "19/12 13:55"],
                "water": ["17/12 15:35"],
                "sea": ["16/12 00:09"],
                "other": [],
            },
        )
        messages = [message for r in replays.values() for message in r.messages]
        quiet = [m for m in messages if relay.is_quiet_hours(datetime.fromtimestamp(m[0], timezone.utc))]
        # 17 messages sent in the week, and the resolved one of meteofrance_ensemble still to come: 18.
        self.assertEqual(len(messages), 17)
        self.assertEqual([family for family, r in replays.items() if r.firing_at_end], ["meteofrance"])
        # 4 between 23:00 and 07:00, all at low priority: nothing rings at night.
        self.assertEqual(len(quiet), 4)
        self.assertEqual({priority for _t, _kind, priority in quiet}, {"low"})
        # The clean outages that began within the week: Meteo-France told in less than an hour, the others in 3 h 30.
        delays = {
            family: [round((fired - onset) / 60, 1) for fired, onset in zip(r.fired, r.onsets, strict=True) if onset]
            for family, r in replays.items()
        }
        self.assertEqual(delays, {"meteofrance": [54.5], "water": [209.5], "sea": [209.5], "other": []})

    def test_the_french_sources_probe_keeps_its_page_but_no_longer_alerts(self) -> None:
        # Without this, every French outage would send two messages, and the Gatus one would ring at night.
        text = GATUS_FILE.read_text(encoding="utf-8")
        probe = text.split("  - name: API · sources de France\n", 1)[1].split("\n\n", 1)[0]
        self.assertIn("len([BODY].providers_summary.france_circuits_open) == 0", probe)
        self.assertNotIn("alerts:", probe)

    def test_only_an_oom_kill_rings_at_night(self) -> None:
        # Owner's decision of 19/12/2026: of the rules sent as urgent at night ("critical"), only the OOM kill stays.
        text = ALERTS_FILE.read_text(encoding="utf-8")
        critical = [
            block.split("\n", 1)[0].strip()
            for block in text.split("- alert: ")[1:]
            if re.search(r"\n\s+severity: critical\n", block.split("- alert: ", 1)[0])
        ]
        self.assertEqual(critical, ["ContainerOomKill"])


if __name__ == "__main__":
    unittest.main()
