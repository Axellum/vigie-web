"""``bin/archive-before-purge`` on made-up data folders, with the upload stubbed.

Checked here, without network or OCI:
  1. Everything that is about to be erased goes into one tar, once: a second run sends nothing, a new file goes alone.
  2. The maps are cut down to the stations: the values are those of the right node, a station outside the map is left out.
  3. A failed upload marks nothing and ends the run in failure; a dry run sends and writes nothing.
  4. Nothing under the data folders is changed.
"""

from __future__ import annotations

import importlib.machinery
import importlib.util
import json
import os
from pathlib import Path
import shutil
import struct
import tarfile
import tempfile
import time
from typing import Any
import unittest
from unittest import mock
from urllib.parse import parse_qs, urlsplit
import zipfile

SCRIPT = Path(__file__).resolve().parents[1] / "bin" / "archive-before-purge"
RUN = 1_798_200_000  # 2026-12-25 12:00 UTC


def load() -> Any:
    loader = importlib.machinery.SourceFileLoader("archive_before_purge", str(SCRIPT))
    spec = importlib.util.spec_from_loader("archive_before_purge", loader)
    assert spec is not None
    module = importlib.util.module_from_spec(spec)
    loader.exec_module(module)
    return module


def age(path: Path) -> None:
    """Written an hour ago: nothing is being added to it any more."""
    past = time.time() - 3600
    os.utime(path, (past, past))


def npy(descr: str, shape: tuple[int, ...], code: str, values: list[Any]) -> bytes:
    """A ``.npy`` as NumPy writes it (format 1.0), independent of the writer under test."""
    head = "{'descr': '%s', 'fortran_order': False, 'shape': %s, }" % (descr, shape)
    head += " " * (63 - (len(head) + 10) % 64) + "\n"
    return b"\x93NUMPY\x01\x00" + struct.pack("<H", len(head)) + head.encode() + struct.pack(f"<{len(values)}{code}", *values)


def read(data: bytes, code: str) -> tuple[tuple[int, ...], list[Any]]:
    length = struct.unpack_from("<H", data, 8)[0]
    head = data[10 : 10 + length].decode()
    shape = tuple(int(x) for x in head.split("'shape': (")[1].split(")")[0].split(",") if x.strip())
    body = data[10 + length :]
    return shape, list(struct.unpack(f"<{len(body) // struct.calcsize(code)}{code}", body))


def npz(path: Path, arrays: dict[str, bytes]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, data in arrays.items():
            archive.writestr(name + ".npy", data)


class ArchiveBeforePurge(unittest.TestCase):
    def setUp(self) -> None:
        self.module = load()
        self.tmp = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.tmp, ignore_errors=True)
        self.gateway, self.api, self.sent = self.tmp / "gateway", self.tmp / "api", self.tmp / "sent"
        self.state = self.tmp / "state" / "sent.txt"
        for folder in (self.gateway, self.api, self.sent, self.tmp / "work"):
            folder.mkdir()
        self.gauges = self.tmp / "rain-gauges.npz"
        # Three gauges: two on the AROME-PI map (nodes (1, 2) and (5, 6)), one outside.
        npz(self.gauges, {
            "station": npy("<i4", (3,), "i", [1, 2, 3]),
            "lat": npy("<f4", (3,), "f", [41.01, 41.05, 50.0]),
            "lon": npy("<f4", (3,), "f", [-5.98, -5.94, 9.0]),
        })
        self.overseas = self.tmp / "overseas.csv"
        self.overseas.write_text("# station,lat,lon\n97100001,14.325,-62.05  # inside the map\n97200002,0.0,0.0\n", encoding="utf-8")
        npz(self.gateway / "rain-shadow" / "2026-12-25" / f"{RUN}.npz", {"chances": npy("|u1", (2,), "B", [1, 2])})
        npz(self.gateway / "pearome" / f"{RUN}.npz", {"geometry": npy("<f8", (1,), "d", [1.0])})
        npz(self.gateway / "pearp" / f"{RUN}.npz", {"geometry": npy("<f8", (1,), "d", [2.0])})
        npz(self.api / "lightning-shadow" / "2026-12-25" / f"{RUN}.npz", {"strikes": npy("<i4", (1,), "i", [3])})
        (self.api / "rain-shadow" / "2026-12-25").mkdir(parents=True)
        (self.api / "daily-minimum-shadow").mkdir()
        (self.api / "rain-shadow" / "latest.npz").write_bytes(b"not a numbered file")
        # AROME-PI: 8 x 8 nodes at 0.01 degree from (41, -6), pooled by 4 x 4 into 2 x 2 blocks, 2 steps.
        cells = [k * 100 + j * 10 + i for k in range(2) for j in range(2) for i in range(2)]
        npz(self.gateway / "aromepi" / f"{RUN}.npz", {
            "geometry": npy("<f8", (6,), "d", [41.0, -6.0, 0.01, 0.01, 8, 8]),
            "hail": npy("<f2", (2, 2, 2), "e", cells),
            "visibility_m": npy("<u2", (2, 2, 2), "H", [v + 1000 for v in cells]),
            "ptype": npy("|u1", (2, 2, 2), "B", cells),
            "gust_kmh": npy("|u1", (2, 2, 2), "B", [v + 40 for v in cells]),
            "rain_mm": npy("<f2", (2, 2, 2), "e", [v / 4 for v in cells]),
        })
        # AROME overseas: one window of 3 x 3 nodes, 2 steps, 8 values each.
        run = self.gateway / "aromeom" / str(RUN)
        run.mkdir(parents=True)
        crop = {"j0": 0, "j1": 3, "i0": 0, "i1": 3, "lat0": 14.3, "lon0": -62.1, "dlat": 0.025, "dlon": 0.025}
        (run / "meta.json").write_text(json.dumps({"antilles": crop}), encoding="utf-8")
        values = [k * 1000 + j * 100 + i * 10 + v for k in range(2) for j in range(3) for i in range(3) for v in range(8)]
        (run / "antilles.npy").write_bytes(npy("<f2", (2, 3, 3, 8), "e", values))
        (self.gateway / "aromeom" / f"{RUN + 21600}.part").mkdir()
        for path in self.tmp.rglob("*"):
            if path.is_file():
                age(path)

    def run_archiver(self, extra: list[str] | None = None, fail: bool = False) -> tuple[int, list[dict[str, bytes]]]:
        """(exit code, content of each tar sent)."""
        sent: list[dict[str, bytes]] = []
        self.reports: list[Any] = []

        def upload(push: str, path: Path, key: str) -> None:
            if fail:
                raise RuntimeError("upload failed (code 1): HTTP 500")
            self.assertTrue(key.startswith("archives/before-purge/"), key)
            with tarfile.open(path) as tar:
                sent.append({m.name: tar.extractfile(m).read() for m in tar.getmembers()})  # type: ignore[union-attr]

        argv = ["--gateway", str(self.gateway), "--api", str(self.api), "--gauges", str(self.gauges), "--overseas", str(self.overseas),
                "--state", str(self.state), "--tmp", str(self.tmp / "work"), *(extra or [])]
        def urlopen(request: Any, timeout: float = 0) -> Any:
            self.reports.append(request)
            return mock.MagicMock()

        with mock.patch.object(self.module, "upload", upload), mock.patch.object(self.module.urllib.request, "urlopen", urlopen), \
                mock.patch.dict(os.environ, {"ORACLE_GATUS_PUSH_TOKEN": "test-token"}):
            return self.module.main(argv), sent

    def reported(self) -> list[str]:
        """The ``success`` of each report sent to Gatus by the last run."""
        return [parse_qs(urlsplit(r.full_url).query, keep_blank_values=True)["success"][0] for r in self.reports]

    def snapshot(self) -> list[tuple[str, int, float]]:
        return sorted((str(p), p.stat().st_size, p.stat().st_mtime) for root in (self.gateway, self.api) for p in root.rglob("*"))

    def test_sends_everything_once_and_changes_nothing(self) -> None:
        before = self.snapshot()
        code, tars = self.run_archiver()
        self.assertEqual(code, 0)
        self.assertEqual(sorted(name for tar in tars for name in tar), [
            "api/lightning-shadow/2026-12-25/1798200000.npz",
            "gateway/aromeom-stations/2026-12-25/1798200000.npz",
            "gateway/aromepi-stations/2026-12-25/1798200000.npz",
            "gateway/pearome/1798200000.npz",
            "gateway/pearp/1798200000.npz",
            "gateway/rain-shadow/2026-12-25/1798200000.npz",
        ])
        self.assertEqual(self.snapshot(), before)
        self.assertEqual(list((self.tmp / "work").iterdir()), [])
        self.assertEqual(self.run_archiver()[1], [])
        later = self.gateway / "rain-shadow" / "2026-12-25" / f"{RUN + 300}.npz"
        npz(later, {"chances": npy("|u1", (1,), "B", [9])})
        age(later)
        self.assertEqual([list(tar) for tar in self.run_archiver()[1]], [["gateway/rain-shadow/2026-12-25/1798200300.npz"]])

    def test_forgets_what_the_server_has_erased(self) -> None:
        self.run_archiver()
        (self.gateway / "pearp" / f"{RUN}.npz").unlink()
        self.run_archiver()
        self.assertNotIn(f"gateway/pearp/{RUN}.npz", self.state.read_text(encoding="utf-8").split())

    def test_cuts_the_maps_down_to_the_stations(self) -> None:
        tar = self.run_archiver()[1][0]
        pi_path = self.tmp / "pi.npz"
        pi_path.write_bytes(tar[f"gateway/aromepi-stations/2026-12-25/{RUN}.npz"])
        with zipfile.ZipFile(pi_path) as archive:
            self.assertEqual(read(archive.read("station.npy"), "i")[1], [1, 2])  # gauge 3 is off the map
            shape, hail = read(archive.read("hail.npy"), "e")
            self.assertEqual((shape, hail), ((2, 2), [0.0, 11.0, 100.0, 111.0]))  # block (0, 0) then (1, 1), at each step
            self.assertEqual(read(archive.read("visibility_m.npy"), "H")[1], [1000, 1011, 1100, 1111])
            self.assertEqual(read(archive.read("ptype.npy"), "B")[1], [0, 11, 100, 111])
            self.assertEqual(read(archive.read("gust_kmh.npy"), "B")[1], [40, 51, 140, 151])
            self.assertEqual(read(archive.read("rain_mm.npy"), "e")[1], [0.0, 2.75, 25.0, 27.75])
        om_path = self.tmp / "om.npz"
        om_path.write_bytes(tar[f"gateway/aromeom-stations/2026-12-25/{RUN}.npz"])
        with zipfile.ZipFile(om_path) as archive:
            self.assertEqual(read(archive.read("station.npy"), "i")[1], [97100001])  # the other one is in no window
            shape, values = read(archive.read("values.npy"), "e")
            self.assertEqual(shape, (2, 1, 8))
            # node j = 1, i = 2 (14.325, -62.05)
            self.assertEqual(values, [float(k * 1000 + 100 + 20 + v) for k in range(2) for v in range(8)])

    def test_a_run_without_a_rain_map_still_leaves(self) -> None:
        path = self.gateway / "aromepi" / f"{RUN}.npz"
        with zipfile.ZipFile(path) as archive:
            arrays = {name[:-4]: archive.read(name) for name in archive.namelist() if name != "rain_mm.npy"}
        npz(path, arrays)
        age(path)
        code, tars = self.run_archiver()
        self.assertEqual(code, 0)
        kept = self.tmp / "pi.npz"
        kept.write_bytes(tars[0][f"gateway/aromepi-stations/2026-12-25/{RUN}.npz"])
        with zipfile.ZipFile(kept) as archive:
            self.assertIn("gust_kmh.npy", archive.namelist())
            self.assertNotIn("rain_mm.npy", archive.namelist())

    def test_failed_upload_marks_nothing(self) -> None:
        code, tars = self.run_archiver(fail=True)
        self.assertEqual((code, tars), (1, []))
        self.assertFalse(self.state.exists())
        self.assertEqual(len(self.run_archiver()[1][0]), 6)

    def test_a_file_that_may_still_be_added_to_waits(self) -> None:
        name = f"api/rain-shadow/2026-12-25/{RUN}.npz"
        shadow = self.api / "rain-shadow" / "2026-12-25" / f"{RUN}.npz"
        npz(shadow, {"chances": npy("|u1", (1,), "B", [1])})  # written just now, one calculation more to come
        self.assertNotIn(name, self.run_archiver()[1][0])
        npz(shadow, {"chances": npy("|u1", (1,), "B", [1]), "chances_aloft": npy("|u1", (1,), "B", [2])})
        age(shadow)
        tars = self.run_archiver()[1]
        self.assertEqual([list(tar) for tar in tars], [[name]])
        self.assertEqual(tars[0][name], shadow.read_bytes())

    def test_each_run_is_reported_to_gatus(self) -> None:
        self.run_archiver()
        self.assertEqual(self.reported(), ["true"])
        request = self.reports[0]
        self.assertEqual((request.get_method(), request.get_header("Authorization")), ("POST", "Bearer test-token"))
        self.assertIn("/api/v1/endpoints/sauvegardes_archive-avant-purge/external?", request.full_url)
        self.state.unlink()
        self.run_archiver(fail=True)
        self.assertEqual(self.reported(), ["false"])
        self.run_archiver(["--dry-run"])
        self.assertEqual(self.reported(), [])

    def test_a_crash_is_reported_too(self) -> None:
        self.gauges.write_bytes(b"not a zip")
        with self.assertRaises(zipfile.BadZipFile):
            self.run_archiver()
        self.assertEqual(self.reported(), ["false"])

    def test_gatus_away_does_not_fail_the_run(self) -> None:
        argv = ["--gatus", "http://127.0.0.1:9/nothing"]
        with mock.patch.object(self.module.urllib.request, "urlopen", side_effect=ConnectionRefusedError("refused")), \
                mock.patch.dict(os.environ, {"ORACLE_GATUS_PUSH_TOKEN": "test-token"}), mock.patch.object(self.module, "log") as log:
            self.module.tell_gatus(argv[1], "")
        self.assertIn("Gatus not told", log.call_args.args[0])
        with mock.patch.dict(os.environ, clear=True), mock.patch.object(self.module, "log") as log:
            self.module.tell_gatus(argv[1], "")
        self.assertIn("no ORACLE_GATUS_PUSH_TOKEN", log.call_args.args[0])

    def test_the_gatus_probe_the_script_pushes_to_exists(self) -> None:
        config = (SCRIPT.parents[1] / "surveillance" / "config" / "config.yaml").read_text(encoding="utf-8")
        block = config.split("  - name: Archive avant purge\n", 1)[1]
        self.assertIn("group: Sauvegardes\n", block)
        self.assertIn("token: '${ORACLE_GATUS_PUSH_TOKEN}'", block)
        self.assertIn("sauvegardes_archive-avant-purge", self.module.GATUS_URL)

    def test_dry_run_sends_and_writes_nothing(self) -> None:
        code, tars = self.run_archiver(["--dry-run"])
        self.assertEqual((code, tars), (0, []))
        self.assertFalse(self.state.exists())

    def test_a_file_that_cannot_be_read_fails_the_run_after_the_others_have_left(self) -> None:
        source = self.gateway / "aromepi" / f"{RUN}.npz"
        name = f"gateway/aromepi-stations/2026-12-25/{RUN}.npz"
        flat = {"geometry": npy("<f8", (6,), "d", [41.0, -6.0, 0.0, 0.0, 8, 8])}  # a step of zero: a division by zero
        no_hail = {"geometry": npy("<f8", (6,), "d", [41.0, -6.0, 0.01, 0.01, 8, 8])}
        for damaged in (lambda: source.write_bytes(b"half a file"), lambda: npz(source, no_hail), lambda: npz(source, flat)):
            self.state.unlink(missing_ok=True)
            damaged()
            code, tars = self.run_archiver()
            self.assertEqual((code, len(tars[0])), (1, 5))
            self.assertNotIn(name, self.state.read_text(encoding="utf-8").split())
        self.assertEqual(self.run_archiver()[0], 1)  # and again at the next run, as long as the file is there

    def test_a_file_purged_while_reading_is_no_failure(self) -> None:
        def purged(path: Path, epoch: int, stations: Any) -> bytes:
            path.unlink()
            raise FileNotFoundError(path)

        with mock.patch.object(self.module, "aromepi_extract", side_effect=purged):
            code, tars = self.run_archiver()
        self.assertEqual((code, len(tars[0])), (0, 5))

    def test_a_missing_data_folder_fails_the_run_after_the_others_have_left(self) -> None:
        shutil.rmtree(self.gateway / "aromepi")
        shutil.rmtree(self.api / "rain-shadow")
        with mock.patch.object(self.module, "log") as log:
            code, tars = self.run_archiver()
        self.assertEqual((code, len(tars[0])), (1, 5))
        errors = [c.args[0] for c in log.call_args_list if c.args[0].startswith("ERROR")]
        self.assertEqual(errors, [f"ERROR: data folder not found: {path}"
                                  for path in (self.gateway / "aromepi", self.api / "rain-shadow")])
        self.assertEqual(self.run_archiver(["--dry-run"])[0], 1)

    def test_a_missing_folder_does_not_make_what_was_sent_forgotten(self) -> None:
        self.run_archiver()
        (self.gateway / "pearp").rename(self.tmp / "pearp-moved")
        self.assertEqual(self.run_archiver()[0], 1)
        self.assertIn(f"gateway/pearp/{RUN}.npz", self.state.read_text(encoding="utf-8").split())


if __name__ == "__main__":
    unittest.main()
