"""Checks on the vmalert rules of the Oracle host that need no running vmalert."""

from __future__ import annotations

from pathlib import Path
import re
import unittest

ALERTS_FILE = Path(__file__).resolve().parent.parent / "surveillance" / "vmalert" / "alerts.yml"
MINUTES = {"m": 1, "h": 60}


def rule_block(name: str) -> str:
    text = ALERTS_FILE.read_text(encoding="utf-8")
    return text.split(f"- alert: {name}\n", 1)[1].split("- alert: ", 1)[0]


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
            "VigieNoBreakerProviderFailing",
            "VigieProviderBudgetExhausted",
            "VigieProviderStaleHigh",
        ):
            with self.subTest(rule=name):
                self.assertIn("severity: warning", rule_block(name))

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
