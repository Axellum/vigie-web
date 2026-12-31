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
READS_FILE = TESTS_DIR / "french_reads_2026-12-12.txt"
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


# A point of a provider rule counts only when the source was also asked shortly before (see alerts.yml).
ASKED = re.compile(
    r"\(\(vigie_api_provider_circuit_state\{provider([=!])~\"([^\"]+)\"\} > bool 0\) \* on \(provider\) group_left\(\) "
    r"\(\(sum by \(provider\) \(increase\(vigie_api_provider_cache_requests_total\[(\d+)m\]\)\) > bool 0\) "
    r"or on \(provider\) 0 \* max by \(provider\) \(vigie_api_provider_circuit_state\)\)\)\[(\d+)([mh]):30s\]\) >= ([0-9.]+)"
)
# The same rules before 20/12/2026: every point counted, asked or not.
ALWAYS = re.compile(
    r"\(vigie_api_provider_circuit_state\{provider([=!])~\"([^\"]+)\"\} > bool 0\)()\[(\d+)([mh]):30s\]\) >= ([0-9.]+)"
)
PROVIDER_RULES = ("VigieCoreProviderDown", "VigieProviderDown", "VigieFrenchSourcesDown")


@dataclass(frozen=True)
class FamilyRule:
    family: str
    pattern: str
    window_s: int
    threshold: float
    hold_s: int
    asked_s: int | None  # a point counts when the source was read in the asked_s before it; None: always

    @property
    def delay_min(self) -> float:
        # A source that goes down for good after a healthy spell: half the window to fill, then "for:".
        return (self.window_s * self.threshold + self.hold_s) / 60


def parse_rule(block: str, family: str = "") -> FamilyRule:
    expr = re.search(r"(?:^|\n)\s+expr: (.+)\n", block)
    hold = re.search(r"\n\s+for: (\d+)([mh])\n", block)
    assert expr and hold, block
    found = ASKED.search(expr.group(1)) or ALWAYS.search(expr.group(1))
    assert found, expr.group(1)
    _sign, pattern, asked_min, window, unit, threshold = found.groups()
    return FamilyRule(
        family=family,
        pattern=pattern,
        window_s=int(window) * MINUTES[unit] * 60,
        threshold=float(threshold),
        hold_s=int(hold.group(1)) * MINUTES[hold.group(2)] * 60,
        asked_s=int(asked_min) * 60 if asked_min else None,
    )


def french_family_rules() -> list[FamilyRule]:
    rules = []
    for block in rule_blocks("VigieFrenchSourcesDown"):
        family = re.search(r"\n\s+family: (\w+)\n", block)
        assert family and re.search(r"(?:^|\n)\s+expr: count\(.+\) > 0\n", block), block
        rules.append(parse_rule(block, family.group(1)))
    return rules


def provider_rules() -> dict[str, FamilyRule]:
    """Every rule on the breakers of the providers, by name (the French ones by family)."""
    rules = {name: parse_rule(rule_block(name)) for name in PROVIDER_RULES[:2]}
    rules.update({f"VigieFrenchSourcesDown {rule.family}": rule for rule in french_family_rules()})
    return rules


def fires_after(rule: FamilyRule, down: str, reads: list[int], step: int = 30) -> int | None:
    """When ``rule`` fires for one source whose breaker is ``down`` (one character a point: 1 not closed, 0 closed)
    and which is read at the seconds ``reads``, or None. The subquery and "for:" as vmalert evaluates them."""
    points = rule.window_s // step
    counted = [0]
    for i, state in enumerate(down):
        t = i * step
        asked = rule.asked_s is None or any(t - rule.asked_s < r <= t for r in reads)
        counted.append(counted[-1] + (state == "1" and asked))
    since = None
    for i in range(len(down)):
        first = max(0, i - points + 1)
        if (counted[i + 1] - counted[first]) / (i + 1 - first) >= rule.threshold:
            since = i if since is None else since
            if (i - since) * step >= rule.hold_s:
                return i * step
        else:
            since = None
    return None


def recorded(path: Path) -> tuple[int, int, dict[str, str]]:
    """A recording of the week: first point, step, and per source one character per point."""
    start = step = 0
    states: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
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


def recorded_breakers() -> tuple[int, int, dict[str, str]]:
    """The recorded breakers: per source and point, 1 not closed, 0 closed, - no sample."""
    return recorded(BREAKERS_FILE)


def recorded_reads() -> dict[str, str]:
    """The recorded reads, on the same points: 1 read in the 40 min before, 0 not read, - no series yet."""
    start, step, reads = recorded(READS_FILE)
    assert (start, step) == recorded_breakers()[:2]
    return reads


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
    20/12/2026: same 30 s instants for the four families over the week, with the reads and without), then "for:" holds
    it pending. A point counts when the breaker was not closed and, if the rule asks it, the source was read.
    """
    start, step, recorded_states = recorded_breakers()
    reads = recorded_reads()
    states: dict[str, str] = {}
    for name, breaker in recorded_states.items():
        if rule.asked_s is None:
            states[name] = breaker
        else:
            assert rule.asked_s == 40 * 60, "the recorded reads are those of 40 min"
            read = reads.get(name, "-" * len(breaker))
            states[name] = "".join(b if b != "1" else ("1" if r == "1" else "0") for b, r in zip(breaker, read, strict=True))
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
        # end), and the flapping of meteofrance_vigilance_overseas on 16/12. Water: vigicrues_flow, 17-18/12. Four
        # episodes; with the five of the other rules, nine for the week. The sea alert of 16/12 00:09 is gone: candhis_tr
        # failed during 30 reads in ten minutes at 20:40 on 15/12, then nobody asked it for 12 h (review of #359).
        self.assertEqual(
            {family: [paris(t) for t in r.fired] for family, r in replays.items()},
            {
                "meteofrance": ["12/12 22:10", "16/12 09:57", "19/12 13:55"],
                "water": ["17/12 15:35"],
                "sea": [],
                "other": [],
            },
        )
        messages = [message for r in replays.values() for message in r.messages]
        quiet = [m for m in messages if relay.is_quiet_hours(datetime.fromtimestamp(m[0], timezone.utc))]
        # 14 messages sent in the week, and the resolved one of meteofrance_ensemble still to come: 15.
        self.assertEqual(len(messages), 14)
        self.assertEqual([family for family, r in replays.items() if r.firing_at_end], ["meteofrance"])
        # 2 between 23:00 and 07:00, both at low priority: nothing rings at night.
        self.assertEqual(len(quiet), 2)
        self.assertEqual({priority for _t, _kind, priority in quiet}, {"low"})
        # The clean outages that began within the week: Meteo-France told in less than an hour, the others in 3 h 30.
        delays = {
            family: [round((fired - onset) / 60, 1) for fired, onset in zip(r.fired, r.onsets, strict=True) if onset]
            for family, r in replays.items()
        }
        self.assertEqual(delays, {"meteofrance": [54.5], "water": [209.5], "sea": [], "other": []})

    def test_every_provider_rule_counts_a_point_only_when_the_source_was_asked(self) -> None:
        # Review of vigie-api#359: a breaker moves only when its source is read. A source read on demand that failed and
        # was then left alone kept its breaker open for days, and its rule rang and repeated every 6 h. Every rule on the
        # breakers counts a point only when the source was read in the 40 min before it. 40 min is under half the
        # shortest window, so the reads that made a breaker open cannot fill it alone; and it is long enough for the
        # Meteo-France sources read about once an hour (the rain, wind and cloud fields: 72 % of the week read within
        # 40 min, 41 % within 20 min, read on Oracle on 20/12/2026).
        rules = provider_rules()
        self.assertEqual(len(rules), 6)
        for name, rule in rules.items():
            with self.subTest(rule=name):
                self.assertEqual(rule.asked_s, 40 * 60)
                self.assertLess(rule.asked_s, rule.window_s * rule.threshold)

    def test_a_source_left_alone_after_failing_never_alerts_and_one_down_while_asked_still_does(self) -> None:
        healthy, outage = 12 * 3600, 2 * 24 * 3600  # 12 h closed, then not closed for two days
        down = "0" * (healthy // 30) + "1" * (outage // 30)
        every_10_min = list(range(0, healthy + outage, 600))  # a source of the scheduler
        cases = {
            # 30 reads in the ten minutes before its breaker opens (they made it open), then nobody asks it.
            "a burst, then left alone": [healthy - 600 + 20 * k for k in range(30)],
            "never read since the start": [],
            "read by the scheduler": every_10_min,
            "read once an hour": [healthy + 3600 * k for k in range(48)],
            # The limit: read for ten more minutes after it opened. The 90 min rules tell it once (it resolves about
            # 45 min after the last read); the 6 h rules need 2 h 20 of reads while down.
            "read ten minutes after it opened, then left alone": [healthy - 600 + 20 * k for k in range(60)],
        }
        expected = {  # minutes after the breaker opened, or None
            90: {"a burst, then left alone": None, "never read since the start": None, "read by the scheduler": 54.5,
                 "read once an hour": 74.5, "read ten minutes after it opened, then left alone": 54.5},
            360: {"a burst, then left alone": None, "never read since the start": None, "read by the scheduler": 209.5,
                  "read once an hour": 289.5, "read ten minutes after it opened, then left alone": None},
        }  # fmt: skip
        for name, rule in provider_rules().items():
            for case, reads in cases.items():
                with self.subTest(rule=name, case=case):
                    fired = fires_after(rule, down, reads)
                    self.assertEqual(
                        None if fired is None else round((fired - healthy) / 60, 1), expected[rule.window_s // 60][case]
                    )

    def test_a_forecast_on_its_backup_is_said_without_waking_anyone(self) -> None:
        block = rule_block("VigieForecastOnBackup")
        self.assertIn('vigie_api_means_told_total{step!="full"}[1h]', block)
        self.assertIn(">= 10)) > 0.5)", block)
        self.assertIn("for: 15m", block)
        self.assertIn("severity: warning", block)

    def test_late_scenarios_are_said_before_the_api_goes_quiet(self) -> None:
        block = rule_block("VigieScenariosLate")
        hours = int(re.search(r"> (\d+) \* 3600", block).group(1))
        self.assertTrue(32 <= hours < 36)  # a run is replaced after 31 h 30 at most; the API stops telling it after 36 h
        self.assertIn("vigie_api_icon_certainty_run_timestamp_seconds > 0", block)  # 0: the setting is off
        self.assertIn("severity: warning", block)

    def test_the_api_probe_leaves_a_source_down_to_vmalert(self) -> None:
        self.assertIn("'[BODY].status == any(ok, degraded)'", GATUS_FILE.read_text(encoding="utf-8"))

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

    def test_the_host_rings_when_short_of_memory_not_for_a_half_full_swap(self) -> None:
        # 25/12/2026: the old rule rang at 60% of the swap, with 74% of the memory available and no program waiting.
        # Totals are 1 and each metric is a share, so the PromQL (numbers, and, or, comparisons) reads as Python.
        def rings(name: str, **shares: float) -> bool:
            block = rule_block(name)
            expr = " ".join(re.search(r"expr: \|?(.+?)\n\s+for: 2m\n\s+keep_firing_for: 10m\n", block, re.S).group(1).split())
            expr = expr.replace("rate(node_pressure_memory_waiting_seconds_total[5m])", "waiting")
            for metric, share in {"MemAvailable": "available", "SwapFree": "(1 - swap)", "MemTotal": "1", "SwapTotal": "1"}.items():
                expr = expr.replace(f"node_memory_{metric}_bytes", share)
            self.assertNotIn("node_", expr)
            return bool(eval(expr, {"__builtins__": {}}, shares))

        for available, swap, expected in (
            (0.74, 0.60, False),  # that day
            (0.74, 1.00, False),
            (0.16, 0.00, False),
            (0.14, 0.00, True),
            (0.29, 0.92, True),
            (0.29, 0.88, False),
            (0.31, 1.00, False),
        ):
            with self.subTest(available=available, swap=swap):
                self.assertEqual(rings("HostMemoryLow", available=available, swap=swap), expected)
        for waiting, expected in ((0.0, False), (0.14, False), (0.19, False), (0.21, True)):
            with self.subTest(waiting=waiting):
                self.assertEqual(rings("HostMemoryPressure", waiting=waiting), expected)
        self.assertEqual(rule_blocks("HostSwapHigh"), [])


if __name__ == "__main__":
    unittest.main()
