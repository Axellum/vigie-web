"""Tests of the home watch of the public Vigie (deploy/home/deck/surveiller-vigie) and of the home heartbeats."""

from __future__ import annotations

import importlib.machinery
import importlib.util
from pathlib import Path
import re
import unittest
import urllib.error

HOME = Path(__file__).resolve().parent.parent
GATUS_CONFIG = HOME.parent / "vps" / "oracle" / "surveillance" / "config" / "config.yaml"
HA_PACKAGE = HOME / "ha" / "vigie_battement_gatus.yaml"
SECRET_TOPIC = "topic-secret-for-tests"
SECRET_TOKEN = "token-secret-for-tests"


def load_watch():
    loader = importlib.machinery.SourceFileLoader("surveiller_vigie", str(HOME / "deck" / "surveiller-vigie"))
    spec = importlib.util.spec_from_loader("surveiller_vigie", loader)
    assert spec is not None
    module = importlib.util.module_from_spec(spec)
    loader.exec_module(module)
    return module


watch = load_watch()
ENV = {"NTFY_TOPIC": SECRET_TOPIC, "ORACLE_GATUS_MAISON_TOKEN": SECRET_TOKEN, "GATUS_URL": "http://gatus.test:3001"}


class World:
    """A fake Internet: which URLs answer, and what was sent."""

    def __init__(self) -> None:
        self.down: set[str] = set()
        self.offline = False
        self.sent: list[tuple[str, str, int]] = []
        self.heartbeats = 0
        self.logs: list[str] = []

    def get(self, url: str, _timeout: float) -> tuple[int, bytes]:
        if self.offline:
            raise urllib.error.URLError("no route")
        if any(url.startswith(prefix) for prefix in self.down):
            raise urllib.error.URLError("timed out")
        if url.endswith("/v1/health") and "ntfy" not in url:
            return 200, b'{"status": "ok"}'
        return 200, b"<html></html>"

    def notify(self, title: str, message: str, priority: int, _tags: str) -> bool:
        self.sent.append((title, message, priority))
        return True

    def heartbeat(self, _env: dict[str, str]) -> bool:
        self.heartbeats += 1
        return not self.offline

    def run(self, state: dict, now: float) -> dict:
        return watch.run_once(
            ENV, state, now, get=self.get, notify=self.notify, heartbeat=self.heartbeat, log=self.logs.append
        )


class HomeWatchTests(unittest.TestCase):
    def test_oracle_down_sends_one_alert_then_one_resolved(self) -> None:
        world, state, t = World(), {}, 0.0
        world.run(state, t)
        world.down = {"https://vigie.auxfilsdesidees.fr", "https://auxfilsdesidees.fr", "http://gatus.test"}
        for _ in range(5):  # 5 failed runs: one alert at the third, nothing more within the hour
            t += 180
            state = world.run(state, t)
        self.assertEqual(len(world.sent), 1, world.sent)
        title, message, priority = world.sent[0]
        self.assertEqual(priority, 5)
        for name in ("API Vigie", "Site Vigie", "auxfilsdesidees.fr", "Gatus d'Oracle"):
            self.assertIn(name, message)
        world.down = set()
        for _ in range(3):
            t += 180
            state = world.run(state, t)
        self.assertEqual(len(world.sent), 2, world.sent)
        self.assertIn("nouveau joignable", world.sent[1][0])

    def test_two_failures_do_not_ring(self) -> None:
        world, state, t = World(), {}, 0.0
        world.down = {"https://vigie.auxfilsdesidees.fr/v1/health"}
        for _ in range(2):
            t += 180
            state = world.run(state, t)
        world.down = set()
        state = world.run(state, t + 180)
        self.assertEqual(world.sent, [])

    def test_unhealthy_api_counts_as_a_failure(self) -> None:
        self.assertFalse(watch.check_api(200, b'{"status": "down"}'))
        self.assertTrue(watch.check_api(200, b'{"status": "degraded"}'))
        self.assertFalse(watch.check_api(200, b"not json"))
        self.assertFalse(watch.check_api(502, b""))
        self.assertTrue(watch.check_api(200, b'{"status": "ok", "version": "x"}'))

    def test_reminder_after_six_hours_only(self) -> None:
        world, state, t = World(), {}, 0.0
        world.down = {"https://vigie.auxfilsdesidees.fr/v1/health"}
        for _ in range(3 + 6 * 20):  # just over 6 h of runs, 3 min apart
            t += 180
            state = world.run(state, t)
        self.assertEqual(len(world.sent), 2, world.sent)
        self.assertEqual(world.sent[1][0], "Toujours injoignable")

    def test_home_offline_counts_nothing_and_rings_nothing(self) -> None:
        world, state, t = World(), {}, 0.0
        world.offline = True
        for _ in range(10):
            t += 180
            state = world.run(state, t)
        self.assertEqual(world.sent, [])
        self.assertEqual(world.heartbeats, 0)
        world.offline = False
        state = world.run(state, t + 180)
        self.assertEqual(world.sent, [])
        self.assertTrue(all(c["fails"] == 0 for c in state["checks"].values()))

    def test_heartbeat_on_every_run_even_when_vigie_fails(self) -> None:
        world, state = World(), {}
        world.down = {"https://vigie.auxfilsdesidees.fr"}
        for i in range(4):
            state = world.run(state, 180.0 * i)
        self.assertEqual(world.heartbeats, 4)

    def test_failed_send_is_retried_next_run(self) -> None:
        world, state, t = World(), {}, 0.0
        world.down = {"https://vigie.auxfilsdesidees.fr/v1/health"}
        refused = []
        world.notify = lambda title, message, priority, tags: refused.append(title) and False  # type: ignore[method-assign]
        for _ in range(3):
            t += 180
            state = world.run(state, t)
        self.assertEqual(len(refused), 1)
        world.notify = World.notify.__get__(world)  # type: ignore[method-assign]
        state = world.run(state, t + 180)
        self.assertEqual(len(world.sent), 1)

    def test_no_secret_in_the_log(self) -> None:
        world, state, t = World(), {}, 0.0
        world.down = {"https://vigie.auxfilsdesidees.fr", "http://gatus.test"}
        for _ in range(4):
            t += 180
            state = world.run(state, t)
        text = "\n".join(world.logs)
        self.assertNotIn(SECRET_TOPIC, text)
        self.assertNotIn(SECRET_TOKEN, text)


def gatus_key(group: str, name: str) -> str:
    # Gatus builds an endpoint key from its group and name: lower case, these characters become "-".
    def clean(s: str) -> str:
        return re.sub(r"[ /_,.#+&]", "-", s.lower())

    return f"{clean(group)}_{clean(name)}"


def external_endpoint(name: str) -> str:
    text = GATUS_CONFIG.read_text(encoding="utf-8")
    part = text.split("\nexternal-endpoints:\n", 1)[1]
    return part.split(f"- name: {name}\n", 1)[1].split("\n  - name: ", 1)[0]


class HomeHeartbeatTests(unittest.TestCase):
    def test_deck_heartbeat_key_matches_gatus(self) -> None:
        block = external_endpoint("Veilleur du Deck")
        self.assertIn("group: Maison", block)
        self.assertEqual(gatus_key("Maison", "Veilleur du Deck"), watch.HEARTBEAT_KEY)
        self.assertIn("token: '${ORACLE_GATUS_MAISON_TOKEN}'", block)

    def test_ha_heartbeat_key_matches_gatus(self) -> None:
        block = external_endpoint("Battement de HA")
        self.assertIn("group: Maison", block)
        self.assertIn("token: '${ORACLE_GATUS_MAISON_TOKEN}'", block)
        self.assertIn(gatus_key("Maison", "Battement de HA"), HA_PACKAGE.read_text(encoding="utf-8"))

    def test_heartbeat_outlives_several_pushes(self) -> None:
        # Gatus rings after failure-threshold missed intervals: an interval must hold several pushes, so that one
        # late run never rings (Deck every 3 min, HA every 5 min).
        for name, period_min in (("Veilleur du Deck", 3), ("Battement de HA", 5)):
            block = external_endpoint(name)
            interval = int(re.search(r"interval: (\d+)m", block).group(1))  # type: ignore[union-attr]
            self.assertGreaterEqual(interval, 3 * period_min, name)
            self.assertIn("failure-threshold: 2", block)

    def test_ha_package_reads_its_secrets(self) -> None:
        text = HA_PACKAGE.read_text(encoding="utf-8")
        self.assertIn("url: !secret gatus_battement_ha_url", text)
        self.assertIn("authorization: !secret gatus_battement_bearer", text)
        self.assertIn("minutes: /5", text)


if __name__ == "__main__":
    unittest.main()
