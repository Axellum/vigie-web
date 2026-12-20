"""The observations part of the weather archive (``bin/archiver-meteo-gdrive obs``), with the gateway and the upload stubbed.

The forecasts of the reference stations are archived every day (``lot11``); ``obs`` keeps, beside them, what the French stations
of the same list measured, read on the vigie-meteo gateway. Checked here, without network, zstd or OCI:
  1. One row per French station of lot11, with the days as the gateway gave them, uploaded under
     ``observations-stations/YYYY-MM/``; nothing is left in the temporary folder.
  2. A station that does not answer, or answers for another station, is a row with its error, and the others are kept.
  3. No station with a measured day is an error of the run (the service then ends in failure).
"""

from __future__ import annotations

import importlib.machinery
import importlib.util
import json
from pathlib import Path
import shutil
import tempfile
from typing import Any
import unittest
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "bin" / "archiver-meteo-gdrive"


def load_archiver() -> Any:
    loader = importlib.machinery.SourceFileLoader("archiver_meteo", str(SCRIPT))
    spec = importlib.util.spec_from_loader("archiver_meteo", loader)
    assert spec is not None
    module = importlib.util.module_from_spec(spec)
    loader.exec_module(module)
    return module


def gateway_answer(station: str, last_day: str = "2026-12-18") -> dict[str, Any]:
    return {
        "source_model": "meteofrance-dpclim",
        "attribution": "Source : Météo-France, données climatologiques de base, Licence Ouverte 2.0",
        "station": station,
        "last_day": last_day,
        "fetched_at": "2026-12-19T14:18:35Z",
        "days": [
            {"date": "2026-12-17", "rain_mm": 0.8, "tmin_c": 6.6, "tmax_c": 11.0, "tmean_c": 9.9, "wind_mean_ms": 2.9, "gust_ms": 11.1, "doubtful": []},
            {"date": "2026-12-18", "rain_mm": 9.1, "tmin_c": 9.2, "tmax_c": 11.4, "tmean_c": 9.7, "wind_mean_ms": 4.2, "gust_ms": 14.1, "doubtful": []},
        ],
    }


class ObservationsArchive(unittest.TestCase):
    def setUp(self) -> None:
        self.archiver = load_archiver()
        self.work = Path(tempfile.mkdtemp(prefix="test-archiver-"))
        self.addCleanup(shutil.rmtree, self.work, True)
        self.uploads: list[tuple[str, list[dict[str, Any]]]] = []
        self.made: list[Path] = []
        real_mkdtemp = tempfile.mkdtemp

        def mkdtemp(prefix: str = "", dir: str | None = None) -> str:
            path = real_mkdtemp(prefix=prefix, dir=str(self.work))
            self.made.append(Path(path))
            return path

        def compress(src: Path, dst: Path) -> None:
            shutil.copyfile(src, dst)

        def upload(local_file: Path, remote_dir: str) -> None:
            rows = [json.loads(line) for line in local_file.read_text(encoding="utf-8").splitlines()]
            self.uploads.append((remote_dir, rows))

        for name, value in (("compress_zst", compress), ("upload_archive", upload), ("log", lambda msg: None)):
            patcher = mock.patch.object(self.archiver, name, value)
            patcher.start()
            self.addCleanup(patcher.stop)
        patcher = mock.patch.object(self.archiver.tempfile, "mkdtemp", mkdtemp)
        patcher.start()
        self.addCleanup(patcher.stop)

    def run_with(self, answer: Any) -> None:
        def get(url: str, timeout: int = 60) -> Any:
            self.assertTrue(url.startswith(self.archiver.GATEWAY_BASE + "/v1/station-daily?"), url)
            station = url.split("station=", 1)[1].split("&", 1)[0]
            self.assertIn("days=7", url)
            return answer(station)

        with mock.patch.object(self.archiver, "http_get_json", get):
            self.archiver.run_obs(pause_s=0)

    def test_one_row_per_french_station_of_lot11(self) -> None:
        self.run_with(gateway_answer)
        french = [s["id"] for s in self.archiver.LOT11_STATIONS if s["group"] == "FR"]
        self.assertEqual(len(french), 12)
        self.assertEqual(len(self.uploads), 1)
        remote_dir, rows = self.uploads[0]
        self.assertRegex(remote_dir, r"^observations-stations/\d{4}-\d{2}$")
        self.assertEqual([r["station_id"] for r in rows], french)
        first = rows[0]
        self.assertEqual(first["schema"], "vigie-station-observations/v1")
        self.assertEqual(first["days"][1]["rain_mm"], 9.1)
        self.assertEqual(first["source_model"], "meteofrance-dpclim")
        self.assertIsNone(first["error"])
        # Nothing stays on the disk of the host.
        self.assertTrue(self.made)
        self.assertFalse(any(p.exists() for p in self.made))

    def test_a_station_without_answer_is_a_row_with_its_error(self) -> None:
        def answer(station: str) -> Any:
            if station == "75114001":
                raise TimeoutError("timed out")
            if station == "69029001":
                return gateway_answer("13054001")
            return gateway_answer(station)

        self.run_with(answer)
        rows = {r["station_id"]: r for r in self.uploads[0][1]}
        self.assertEqual(len(rows), 12)
        self.assertIn("timed out", rows["75114001"]["error"])
        self.assertEqual(rows["75114001"]["days"], [])
        self.assertIn("13054001", rows["69029001"]["error"])
        self.assertEqual(rows["69029001"]["days"], [])
        self.assertEqual(len(rows["29075001"]["days"]), 2)

    def test_no_measured_day_at_all_fails_the_run(self) -> None:
        with self.assertRaises(RuntimeError):
            self.run_with(lambda station: dict(gateway_answer(station), days=[]))
        self.assertEqual(self.uploads, [])

    def test_the_daily_run_includes_the_observations(self) -> None:
        calls: list[str] = []
        for name in ("run_mfwam", "run_lot11", "run_obs", "run_radar"):
            patcher = mock.patch.object(self.archiver, name, lambda name=name: calls.append(name))
            patcher.start()
            self.addCleanup(patcher.stop)
        with mock.patch("sys.argv", ["archiver-meteo-gdrive", "daily"]):
            self.assertEqual(self.archiver.main(), 0)
        self.assertEqual(calls, ["run_mfwam", "run_lot11", "run_obs", "run_radar"])


if __name__ == "__main__":
    unittest.main()
