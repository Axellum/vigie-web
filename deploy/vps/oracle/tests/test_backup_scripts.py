"""Automated simulated-failure tests for Oracle backup scripts.

Runs the real bash scripts (tirer-sauvegarde-vigie and copier-comptes-drive)
against a real local HTTP server acting as Gatus and stubbed CLI binaries at
the front of PATH. The rclone stub keeps a real directory as "Drive", and the
date stub freezes "now" (a Wednesday mid-month unless a test says otherwise),
so no test depends on the day it runs. Verifies:
  1. Failure reporting (success=false + reason) to Gatus on any off-site,
     validation or setup error, including a missing OCI uploader, a failing
     mktemp or stat.
  2. Local copy retention in tirer-sauvegarde-vigie when off-site upload fails.
  3. UpdateHostKeys=no passed to ssh in tirer-sauvegarde-vigie.
  4. Retention purges: the 30-day Drive purge of tirer-sauvegarde-vigie runs
     only after a successful copy and only when VIGIE_DRIVE_PURGE says so (an
     empty value is an error, not "on"); copier-comptes-drive counts the age of
     a copy from the dump date in its name, deletes copies 142 h old first,
     whatever happens next, and copies 120 h old only after an upload whose MD5
     was read back and matched (a failing md5sum never allows it); a copy with
     no date, or a future one, goes by its age on Drive.
  5. A copy of the same dump already on Drive is replaced only after the new
     one is verified.
  6. A Gatus outage never fails a backup.
"""

from __future__ import annotations

import calendar
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import tempfile
import threading
import time
from typing import Any
import unittest
import urllib.parse

ORACLE_DIR = Path(__file__).resolve().parent.parent
TIRER_SCRIPT = ORACLE_DIR / "bin" / "tirer-sauvegarde-vigie"
COPIER_SCRIPT = ORACLE_DIR / "bin" / "copier-comptes-drive"
DUMP_SCRIPT = ORACLE_DIR.parent / "backup.sh"

# Wednesday 16 December 2026, 06:45 UTC: neither a Sunday nor the first of a month.
WEDNESDAY = calendar.timegm((2026, 12, 16, 6, 45, 0))
SUNDAY = calendar.timegm((2026, 12, 20, 6, 45, 0))
FIRST_OF_MONTH = calendar.timegm((2027, 1, 1, 6, 45, 0))


def find_bash() -> str:
    if os.name == "nt":
        git_bash = Path(r"C:\Program Files\Git\bin\bash.exe")
        if git_bash.is_file():
            return str(git_bash)
    found = shutil.which("bash")
    if found:
        return found
    raise RuntimeError("bash executable not found")


def to_bash_path(path: Path) -> str:
    text = str(path)
    if os.name == "nt" and len(text) >= 2 and text[1] == ":":
        drive = text[0].lower()
        rest = text[2:].replace("\\", "/")
        return f"/{drive}{rest}"
    return text


class GatusRecorder:
    def __init__(self) -> None:
        self.calls: list[dict[str, Any]] = []
        recorder = self

        class Handler(BaseHTTPRequestHandler):
            def do_POST(self) -> None:  # noqa: N802
                parsed = urllib.parse.urlparse(self.path)
                params = urllib.parse.parse_qs(parsed.query, keep_blank_values=True)
                recorder.calls.append(
                    {
                        "path": parsed.path,
                        "query": {k: v[0] if v else "" for k, v in params.items()},
                        "auth": self.headers.get("Authorization", ""),
                    }
                )
                self.send_response(200)
                self.end_headers()

            def log_message(self, format: str, *args: object) -> None:
                return

        self._server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.port = self._server.server_address[1]
        self._thread = threading.Thread(target=self._server.serve_forever, daemon=True)
        self._thread.start()

    @property
    def base_url(self) -> str:
        return f"http://127.0.0.1:{self.port}"

    def close(self) -> None:
        self._server.shutdown()
        self._server.server_close()


def write_stub(stub_dir: Path, name: str, body: str) -> Path:
    path = stub_dir / name
    path.write_text("#!/bin/bash\nset -euo pipefail\n" + body, encoding="utf-8", newline="\n")
    path.chmod(path.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)
    return path


def create_stubs(stub_dir: Path, log_file: Path, state_dir: Path) -> None:
    log_bash = to_bash_path(log_file)
    state_bash = to_bash_path(state_dir)

    # "now" is MOCK_NOW (seconds since the epoch); a date given with -d is left alone.
    write_stub(
        stub_dir,
        "date",
        """
if [ -n "${MOCK_NOW:-}" ]; then
  for a in "$@"; do
    case "$a" in -d | -d* | --date | --date=*) exec /usr/bin/date "$@" ;; esac
  done
  exec /usr/bin/date -d "@${MOCK_NOW}" "$@"
fi
exec /usr/bin/date "$@"
""",
    )
    write_stub(
        stub_dir,
        "ssh",
        f"""
printf 'ssh %s\\n' "$*" >> "{log_bash}"
printf 'MOCK_ZSTD_ARCHIVE'
""",
    )
    write_stub(
        stub_dir,
        "zstd",
        f"""
printf 'zstd %s\\n' "$*" >> "{log_bash}"
out=""
while [ "$#" -gt 0 ]; do
  if [ "$1" = "-o" ]; then
    out="$2"
    shift 2
    continue
  fi
  shift
done
if [ -n "$out" ]; then
  printf 'MOCK_SQLITE_DB' > "$out"
fi
""",
    )
    write_stub(
        stub_dir,
        "sqlite3",
        f"""
printf 'sqlite3 %s\\n' "$*" >> "{log_bash}"
case "$*" in
  *"PRAGMA integrity_check"*) echo "ok" ;;
  *"vigilance_archive"*) echo "42" ;;
  *) echo "" ;;
esac
""",
    )
    write_stub(
        stub_dir,
        "pousser-archive-oci",
        f"""
printf 'oci %s\\n' "$*" >> "{log_bash}"
if [ "${{MOCK_OCI_FAIL:-0}}" = "1" ]; then
  echo "simulated OCI failure" >&2
  exit 1
fi
""",
    )
    # "Drive" is the directory {state}/remote: gdrive:<path> is {state}/remote/<path>; any other remote is unknown.
    write_stub(
        stub_dir,
        "rclone",
        f"""
printf 'rclone %s\\n' "$*" >> "{log_bash}"
root="{state_bash}/remote"
cmd="${{1:-}}"
shift || true
pos=()
include=""
min_age=""
dry=0
while [ "$#" -gt 0 ]; do
  case "$1" in
    --include) include="$2"; shift 2 ;;
    --min-age) min_age="$2"; shift 2 ;;
    --dry-run) dry=1; shift ;;
    --tpslimit) shift 2 ;;
    -*) shift ;;
    *) pos+=("$1"); shift ;;
  esac
done
rp() {{
  case "$1" in
    gdrive:*) printf '%s/%s' "$root" "${{1#gdrive:}}" ;;
    *) echo "didn't find section in config file" >&2; return 1 ;;
  esac
}}
matches() {{
  [ -z "$include" ] && return 0
  [[ "$1" == $include ]]
}}
case "$cmd" in
  listremotes)
    if [ "${{MOCK_RCLONE_NO_REMOTE:-0}}" = "1" ]; then
      exit 0
    fi
    echo "gdrive:"
    # Emit many additional remotes so grep -q under pipefail would trigger SIGPIPE.
    for i in $(seq 1 2000); do
      echo "other_remote_${{i}}:"
    done
    ;;
  mkdir)
    [ "${{MOCK_RCLONE_MKDIR_FAIL:-0}}" != "1" ] || exit 1
    d=$(rp "${{pos[0]}}")
    mkdir -p "$d"
    ;;
  copy)
    [ "${{MOCK_RCLONE_COPY_FAIL:-0}}" != "1" ] || exit 1
    d=$(rp "${{pos[1]}}")
    mkdir -p "$d"
    cp "${{pos[0]}}" "$d/"
    ;;
  copyto)
    [ "${{MOCK_RCLONE_COPYTO_FAIL:-0}}" != "1" ] || exit 1
    d=$(rp "${{pos[1]}}")
    mkdir -p "$(dirname "$d")"
    cp "${{pos[0]}}" "$d"
    ;;
  md5sum)
    d=$(rp "${{pos[0]}}")
    for f in "$d"/*; do
      [ -f "$f" ] || continue
      b=$(basename "$f")
      matches "$b" || continue
      if [ "${{MOCK_RCLONE_MD5_MISMATCH:-0}}" = "1" ]; then
        echo "00000000000000000000000000000000  $b"
      else
        printf '%s  %s\\n' "$(md5sum < "$f" | cut -d' ' -f1)" "$b"
      fi
    done
    exit "${{MOCK_RCLONE_MD5_EXIT:-0}}"
    ;;
  lsf)
    [ "${{MOCK_RCLONE_LSF_FAIL:-0}}" != "1" ] || exit 1
    if [ "${{MOCK_RCLONE_LSF_FAIL_ONCE:-0}}" = "1" ] && [ ! -f "{state_bash}/lsf-failed" ]; then
      touch "{state_bash}/lsf-failed"
      exit 1
    fi
    d=$(rp "${{pos[0]}}")
    for f in "$d"/*; do
      [ -f "$f" ] || continue
      b=$(basename "$f")
      if matches "$b"; then echo "$b"; fi
    done
    ;;
  deletefile)
    f=$(rp "${{pos[0]}}")
    if [ -n "${{MOCK_RCLONE_DELETEFILE_FAIL:-}}" ] && [[ "$(basename "$f")" == ${{MOCK_RCLONE_DELETEFILE_FAIL}} ]]; then
      exit 1
    fi
    if [ ! -f "$f" ]; then
      echo "object not found" >&2
      exit 1
    fi
    rm -f "$f"
    ;;
  moveto)
    [ "${{MOCK_RCLONE_MOVETO_FAIL:-0}}" != "1" ] || exit 1
    a=$(rp "${{pos[0]}}")
    b=$(rp "${{pos[1]}}")
    mv "$a" "$b"
    ;;
  delete)
    # The age of a file on Drive is its date (mtime) against MOCK_NOW.
    [ "${{MOCK_RCLONE_DELETE_FAIL:-0}}" != "1" ] || exit 1
    [ "$dry" = "0" ] || exit 0
    case "$min_age" in
      *h) secs=$(( ${{min_age%h}} * 3600 )) ;;
      *d) secs=$(( ${{min_age%d}} * 86400 )) ;;
      *) exit 0 ;;
    esac
    now="${{MOCK_NOW:-$(/usr/bin/date +%s)}}"
    d=$(rp "${{pos[0]}}")
    for f in "$d"/*; do
      [ -f "$f" ] || continue
      matches "$(basename "$f")" || continue
      if [ $((now - $(/usr/bin/stat -c %Y "$f"))) -ge "$secs" ]; then
        rm -f "$f"
      fi
    done
    ;;
esac
""",
    )
    write_stub(
        stub_dir,
        "gpg",
        f"""
printf 'gpg %s\\n' "$*" >> "{log_bash}"
case "$*" in
  *"--list-keys"*)
    if [ "${{MOCK_GPG_NO_KEY:-0}}" = "1" ]; then
      exit 0
    fi
    echo "fpr:::::::::ABCDEF1234567890:"
    ;;
  *)
    if [ "${{MOCK_GPG_FAIL:-0}}" = "1" ]; then
      exit 1
    fi
    out=""
    prev=""
    for arg in "$@"; do
      if [ "$prev" = "-o" ]; then
        out="$arg"
      fi
      prev="$arg"
    done
    if [ -n "$out" ]; then
      printf 'ENCRYPTED_PGDMP_PAYLOAD' > "$out"
    fi
    ;;
esac
""",
    )
    write_stub(
        stub_dir,
        "pg_restore",
        f"""
printf 'pg_restore %s\\n' "$*" >> "{log_bash}"
if [ "${{MOCK_PG_RESTORE_FAIL:-0}}" = "1" ]; then
  exit 1
fi
echo "; Archive created at test"
for i in $(seq 1 25); do
  echo "$i; 1259 1000 TABLE public table_$i vigie"
done
""",
    )
    if shutil.which("flock") is None:
        write_stub(stub_dir, "flock", "exit 0\n")


def stamp(now: int, hours_ago: float) -> str:
    """Name stamp of a dump started `hours_ago` hours before `now` (UTC, as deploy/vps/backup.sh writes it)."""
    return time.strftime("%Y%m%dT%H%MZ", time.gmtime(now - hours_ago * 3600))


def make_valid_dump(path: Path, *, now: int, age_hours: float = 1) -> None:
    payload = b"PGDMP" + b"\x00" * 12000
    path.write_bytes(payload)
    ts = now - age_hours * 3600
    os.utime(path, (ts, ts))


class BackupScriptsTests(unittest.TestCase):
    def setUp(self) -> None:
        self.bash = find_bash()
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.stub_dir = self.root / "stubs"
        self.state_dir = self.root / "state"
        self.log_file = self.root / "calls.log"
        self.backup_dir = self.root / "backups"
        self.src_dir = self.root / "pg_backups"
        self.tmp_work = self.root / "work_tmp"
        self.gnupg_dir = self.root / "gnupg"
        self.comptes_dir = self.state_dir / "remote" / "Vigie-Archives" / "comptes"
        for d in (
            self.stub_dir,
            self.state_dir,
            self.backup_dir,
            self.src_dir,
            self.tmp_work,
            self.gnupg_dir,
        ):
            d.mkdir(parents=True, exist_ok=True)
        create_stubs(self.stub_dir, self.log_file, self.state_dir)
        self.gatus = GatusRecorder()
        self.now = WEDNESDAY

    def tearDown(self) -> None:
        self.gatus.close()
        self.tmp.cleanup()

    def _run_script(
        self, script: Path, extra_env: dict[str, str], gatus_url: str | None = None
    ) -> subprocess.CompletedProcess[str]:
        env = os.environ.copy()
        stub_posix = to_bash_path(self.stub_dir)
        env["GATUS_URL"] = gatus_url or self.gatus.base_url
        env["ORACLE_GATUS_PUSH_TOKEN"] = "test-token"
        env["MOCK_NOW"] = str(self.now)
        env["TZ"] = "UTC"
        env.update(extra_env)
        script_posix = to_bash_path(script)
        # Prepend stub_dir inside bash so PATH resolution works identically on Windows/Linux.
        return subprocess.run(
            [self.bash, "-c", f'export PATH="{stub_posix}:$PATH"; exec "{script_posix}"'],
            env=env,
            capture_output=True,
            text=True,
            check=False,
        )

    def _calls(self) -> list[str]:
        if not self.log_file.exists():
            return []
        return self.log_file.read_text(encoding="utf-8").splitlines()

    def _tirer_env(self, **overrides: str) -> dict[str, str]:
        env = {
            "VIGIE_BACKUP_DIR": to_bash_path(self.backup_dir),
            "VIGIE_TMP_DIR": to_bash_path(self.tmp_work),
            "OCI_UPLOAD_BIN": to_bash_path(self.stub_dir / "pousser-archive-oci"),
            "VIGIE_DRIVE_REMOTE": "gdrive:Vigie-Archives/vigie-db",
            "VIGIE_DRIVE_RETENTION": "30d",
        }
        env.update(overrides)
        return env

    def _copier_env(self, **overrides: str) -> dict[str, str]:
        env = {
            "COMPTES_SRC_DIR": to_bash_path(self.src_dir),
            "COMPTES_TMP_DIR": to_bash_path(self.tmp_work),
            "COMPTES_GNUPGHOME": to_bash_path(self.gnupg_dir),
            "COMPTES_LOCK_FILE": to_bash_path(self.root / "copier.lock"),
            "COMPTES_PG_RESTORE_BIN": to_bash_path(self.stub_dir / "pg_restore"),
            "COMPTES_DRIVE_REMOTE": "gdrive:Vigie-Archives/comptes",
        }
        env.update(overrides)
        return env

    # ---- tirer-sauvegarde-vigie ----

    def test_tirer_success_pushes_true_and_purges_after_copy(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env())
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        self.assertEqual(len(list(self.backup_dir.glob("vigie-api-*.db.zst"))), 1)

        calls = self._calls()
        ssh_calls = [c for c in calls if c.startswith("ssh ")]
        self.assertTrue(any("-o UpdateHostKeys=no" in c for c in ssh_calls), calls)

        copy_idx = next(i for i, c in enumerate(calls) if c.startswith("rclone copy "))
        del_idx = next(i for i, c in enumerate(calls) if c.startswith("rclone delete ") and "--min-age 30d" in c)
        self.assertLess(copy_idx, del_idx)

        self.assertEqual(len(self.gatus.calls), 1)
        self.assertEqual(self.gatus.calls[0]["path"], "/api/v1/endpoints/sauvegardes_vigie-api/external")
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "true")
        self.assertEqual(self.gatus.calls[0]["auth"], "Bearer test-token")

    def test_tirer_drive_failure_keeps_local_skips_purge_and_pushes_false(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(MOCK_RCLONE_COPY_FAIL="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(len(list(self.backup_dir.glob("vigie-api-*.db.zst"))), 1)

        calls = self._calls()
        self.assertFalse(any(c.startswith("rclone delete ") for c in calls), calls)

        self.assertEqual(len(self.gatus.calls), 1)
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[0]["query"]["error"], "echec-drive")

    def test_tirer_oci_failure_keeps_local_and_pushes_false(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(MOCK_OCI_FAIL="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(len(list(self.backup_dir.glob("vigie-api-*.db.zst"))), 1)

        self.assertEqual(len(self.gatus.calls), 1)
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "false")
        self.assertIn("echec-oci-latest", str(self.gatus.calls[0]["query"]["error"]))

    def test_tirer_missing_oci_uploader_pushes_false(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(OCI_UPLOAD_BIN="/nonexistent/pousser-archive-oci"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(len(list(self.backup_dir.glob("vigie-api-*.db.zst"))), 1)
        self.assertTrue(any(c.startswith("rclone copy ") for c in self._calls()))
        self.assertEqual(self.gatus.calls[-1]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-oci-absent")

    def test_tirer_tmp_dir_failure_pushes_false(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(VIGIE_TMP_DIR=to_bash_path(self.root / "missing")))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(len(self.gatus.calls), 1, res.stderr)
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "false")
        self.assertTrue(self.gatus.calls[0]["query"]["error"].startswith("echec-"))

    def test_tirer_purge_dry_run_only_logs(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(VIGIE_DRIVE_PURGE="dry-run"))
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        deletes = [c for c in self._calls() if c.startswith("rclone delete ")]
        self.assertEqual(len(deletes), 1, deletes)
        self.assertIn("--dry-run", deletes[0])
        self.assertIn("--min-age 30d", deletes[0])
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "true")

    def test_tirer_purge_on_is_real_and_off_skips(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env())
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        deletes = [c for c in self._calls() if c.startswith("rclone delete ")]
        self.assertEqual(len(deletes), 1, deletes)
        self.assertNotIn("--dry-run", deletes[0])
        self.assertIn("gdrive:Vigie-Archives/vigie-db/ ", deletes[0])
        self.assertIn("--include vigie-api-*.db.zst", deletes[0])

        self.log_file.unlink()
        res_off = self._run_script(TIRER_SCRIPT, self._tirer_env(VIGIE_DRIVE_PURGE="off"))
        self.assertEqual(res_off.returncode, 0, msg=res_off.stderr)
        self.assertFalse(any(c.startswith("rclone delete ") for c in self._calls()))

    def test_tirer_bad_purge_setting_pushes_false(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(VIGIE_DRIVE_PURGE="yes"))
        self.assertNotEqual(res.returncode, 0)
        self.assertFalse(any(c.startswith("rclone delete ") for c in self._calls()))
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-purge-reglage")

    def test_tirer_empty_purge_setting_never_deletes(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(VIGIE_DRIVE_PURGE=""))
        self.assertNotEqual(res.returncode, 0)
        self.assertFalse(any(c.startswith("rclone delete ") for c in self._calls()))
        self.assertEqual(self.gatus.calls[-1]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-purge-reglage")

    def test_tirer_purge_failure_pushes_false(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(MOCK_RCLONE_DELETE_FAIL="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(len(list(self.backup_dir.glob("vigie-api-*.db.zst"))), 1)
        self.assertEqual(self.gatus.calls[-1]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-purge-drive")

    def test_tirer_missing_drive_remote_pushes_false(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(MOCK_RCLONE_NO_REMOTE="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertFalse(any(c.startswith("rclone copy ") for c in self._calls()))
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-drive-config")

    def test_tirer_oci_and_drive_failures_are_both_reported(self) -> None:
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(MOCK_OCI_FAIL="1", MOCK_RCLONE_COPY_FAIL="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(len(list(self.backup_dir.glob("vigie-api-*.db.zst"))), 1)
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-oci-latest,echec-drive")

    def test_tirer_weekly_oci_copy_on_sundays_and_the_first(self) -> None:
        def oci_keys(now: int) -> list[str]:
            self.now = now
            if self.log_file.exists():
                self.log_file.unlink()
            res = self._run_script(TIRER_SCRIPT, self._tirer_env())
            self.assertEqual(res.returncode, 0, msg=res.stderr)
            return [c.split()[-1] for c in self._calls() if c.startswith("oci ")]

        self.assertEqual(oci_keys(WEDNESDAY), ["vigie-db/vigie-api-latest.db.zst"])
        self.assertEqual(
            oci_keys(SUNDAY), ["vigie-db/vigie-api-latest.db.zst", "vigie-db/vigie-api-20261220T0645.db.zst"]
        )
        self.assertEqual(
            oci_keys(FIRST_OF_MONTH), ["vigie-db/vigie-api-latest.db.zst", "vigie-db/vigie-api-20270101T0645.db.zst"]
        )

        self.now = SUNDAY
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(MOCK_OCI_FAIL="1", MOCK_RCLONE_COPY_FAIL="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-oci-latest,echec-oci-hebdo,echec-drive")

    def test_gatus_outage_never_fails_a_backup(self) -> None:
        closed_port = "http://127.0.0.1:1"
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(), gatus_url=closed_port)
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        self.assertEqual(len(list(self.backup_dir.glob("vigie-api-*.db.zst"))), 1)

        make_valid_dump(self.src_dir / f"vigie-{stamp(self.now, 3)}.dump", now=self.now, age_hours=3)
        res = self._run_script(COPIER_SCRIPT, self._copier_env(), gatus_url=closed_port)
        self.assertEqual(res.returncode, 0, msg=res.stderr)

    # ---- copier-comptes-drive ----

    def _seed_drive(self, *hours_ago: float) -> dict[float, str]:
        """Copies already on Drive, by the age of their dump (hours before now); on Drive they are all new."""
        names = {}
        for h in hours_ago:
            name = f"comptes-{stamp(self.now, h)}.dump.gpg"
            self._put_on_drive(name, drive_age_hours=0)
            names[h] = name
        return names

    def _put_on_drive(self, name: str, *, drive_age_hours: float) -> None:
        self.comptes_dir.mkdir(parents=True, exist_ok=True)
        path = self.comptes_dir / name
        path.write_bytes(b"OLD")
        ts = self.now - drive_age_hours * 3600
        os.utime(path, (ts, ts))

    def _on_drive(self) -> set[str]:
        if not self.comptes_dir.is_dir():
            return set()
        return {p.name for p in self.comptes_dir.iterdir()}

    def _index(self, prefix: str, contains: str = "") -> list[int]:
        return [i for i, c in enumerate(self._calls()) if c.startswith(prefix) and contains in c]

    def _todays_dump(self, age_hours: float = 3) -> str:
        name = stamp(self.now, age_hours)
        make_valid_dump(self.src_dir / f"vigie-{name}.dump", now=self.now, age_hours=age_hours)
        return f"comptes-{name}.dump.gpg"

    def test_copier_success_ceiling_first_then_120h_after_verified_upload(self) -> None:
        seeded = self._seed_drive(150, 130, 10)
        new = self._todays_dump()
        res = self._run_script(COPIER_SCRIPT, self._copier_env())
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        self.assertEqual(self._on_drive(), {seeded[10], new})
        self.assertEqual((self.comptes_dir / new).read_bytes(), b"ENCRYPTED_PGDMP_PAYLOAD")

        copyto = self._index("rclone copyto ")
        md5 = self._index("rclone md5sum ")
        ceiling = self._index("rclone deletefile ", seeded[150])
        after = self._index("rclone deletefile ", seeded[130])
        self.assertEqual((len(copyto), len(ceiling), len(after)), (1, 1, 1), self._calls())
        self.assertLess(ceiling[0], copyto[0])
        self.assertLess(copyto[0], md5[-1])
        self.assertLess(md5[-1], after[0])
        for i in ceiling + after:
            self.assertIn("--drive-use-trash=false", self._calls()[i])

        self.assertEqual(len(self.gatus.calls), 1)
        self.assertEqual(self.gatus.calls[0]["path"], "/api/v1/endpoints/sauvegardes_comptes-vigie/external")
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "true")

    def test_copier_ceiling_counts_from_the_dump_date_whatever_happens_next(self) -> None:
        # The files are new on Drive (just written), but their dumps are 150, 130 and 10 hours old.
        seeded = self._seed_drive(150, 130, 10)
        self._todays_dump()
        res = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_GPG_NO_KEY="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(self._on_drive(), {seeded[130], seeded[10]})
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-gpg-cle")

    def test_copier_stale_dump_keeps_ceiling_skips_120h_and_pushes_false(self) -> None:
        seeded = self._seed_drive(150, 130)
        make_valid_dump(self.src_dir / f"vigie-{stamp(self.now, 40)}.dump", now=self.now, age_hours=40)
        res = self._run_script(COPIER_SCRIPT, self._copier_env())
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(self._on_drive(), {seeded[130]})
        self.assertEqual(len(self.gatus.calls), 1)
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[0]["query"]["error"], "echec-dump-ancien")

    def test_copier_rejects_a_dump_with_an_invalid_date(self) -> None:
        make_valid_dump(self.src_dir / "vigie-20261399T9999Z.dump", now=self.now, age_hours=1)
        res = self._run_script(COPIER_SCRIPT, self._copier_env())
        self.assertNotEqual(res.returncode, 0)
        self.assertFalse(any(c.startswith("rclone copyto ") for c in self._calls()))
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-dump-nom")

    def test_copier_rejects_a_dump_dated_in_the_future(self) -> None:
        make_valid_dump(self.src_dir / f"vigie-{stamp(self.now, -5)}.dump", now=self.now, age_hours=0)
        res = self._run_script(COPIER_SCRIPT, self._copier_env())
        self.assertNotEqual(res.returncode, 0)
        self.assertFalse(any(c.startswith("rclone copyto ") for c in self._calls()))
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-dump-nom")

    def test_copier_dump_age_comes_from_its_name(self) -> None:
        # A dump copied or restored later has a new file date, but its name (read by the purges) is old.
        make_valid_dump(self.src_dir / f"vigie-{stamp(self.now, 130)}.dump", now=self.now, age_hours=1)
        res = self._run_script(COPIER_SCRIPT, self._copier_env())
        self.assertNotEqual(res.returncode, 0)
        self.assertFalse(any(c.startswith("rclone copyto ") for c in self._calls()))
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-dump-ancien")

    def test_copier_ignores_other_files_in_the_dump_folder(self) -> None:
        new = self._todays_dump()
        make_valid_dump(self.src_dir / "vigie-test.dump", now=self.now, age_hours=0)
        res = self._run_script(COPIER_SCRIPT, self._copier_env())
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        self.assertEqual(self._on_drive(), {new})

    def test_copier_copies_without_a_date_or_with_a_future_one_go_by_their_age_on_drive(self) -> None:
        old_new = f"comptes-{stamp(self.now, 130)}.dump.gpg.new"
        self._put_on_drive(old_new, drive_age_hours=0)
        for name in ("comptes-manual.dump.gpg", "comptes-29991231T0000Z.dump.gpg"):
            self._put_on_drive(name, drive_age_hours=150)
        for name in ("comptes-manual-2.dump.gpg", "comptes-29991231T0001Z.dump.gpg"):
            self._put_on_drive(name, drive_age_hours=1)
        new = self._todays_dump()
        res = self._run_script(COPIER_SCRIPT, self._copier_env())
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        self.assertEqual(self._on_drive(), {new, "comptes-manual-2.dump.gpg", "comptes-29991231T0001Z.dump.gpg"})

    def test_copier_settings_are_whole_hours_within_bounds(self) -> None:
        seeded = self._seed_drive(100, 10)
        new = self._todays_dump()
        res = self._run_script(COPIER_SCRIPT, self._copier_env(COMPTES_RETENTION_HOURS="096"))
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        self.assertEqual(self._on_drive(), {seeded[10], new})

        for bad in (
            {"COMPTES_RETENTION_HOURS": "0"},
            {"COMPTES_RETENTION_HOURS": "59"},
            {"COMPTES_CEILING_HOURS": "143"},
            {"COMPTES_RETENTION_HOURS": "150"},
            {"COMPTES_CEILING_HOURS": "x"},
            {"COMPTES_DUMP_MAX_AGE_H": "-1"},
        ):
            with self.subTest(**bad):
                if self.log_file.exists():
                    self.log_file.unlink()
                res = self._run_script(COPIER_SCRIPT, self._copier_env(**bad))
                self.assertNotEqual(res.returncode, 0)
                self.assertFalse(any(c.startswith("rclone ") for c in self._calls()))
                self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-reglage")
        self.assertEqual(self._on_drive(), {seeded[10], new})

    def test_copier_ceiling_keeps_7_days_when_the_clocks_go_back(self) -> None:
        # The timer runs at 06:45 Paris time plus up to 5 min (and systemd's 1 min accuracy): the night the clocks
        # go back, two runs are 25 h 06 apart. A copy must still be gone within 168 h of its dump.
        text = COPIER_SCRIPT.read_text(encoding="utf-8")
        match = re.search(r"COMPTES_CEILING_HOURS:-(\d+)", text)
        self.assertIsNotNone(match)
        assert match is not None
        self.assertLess(int(match.group(1)) * 60 + 25 * 60 + 6, 168 * 60)

    def test_copier_upload_failure_keeps_ceiling_skips_120h(self) -> None:
        seeded = self._seed_drive(150, 130)
        self._todays_dump()
        res = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_RCLONE_COPYTO_FAIL="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(self._on_drive(), {seeded[130]})
        self.assertEqual(len(self.gatus.calls), 1)
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[0]["query"]["error"], "echec-drive-envoi")

    def test_copier_md5_mismatch_skips_120h(self) -> None:
        seeded = self._seed_drive(130)
        self._todays_dump()
        res = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_RCLONE_MD5_MISMATCH="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertIn(seeded[130], self._on_drive())
        self.assertEqual(len(self.gatus.calls), 1)
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[0]["query"]["error"], "echec-drive-md5")

    def test_copier_failing_md5sum_never_allows_the_purge(self) -> None:
        # rclone md5sum prints the right sum, then fails: the purge must not trust it.
        seeded = self._seed_drive(130)
        self._todays_dump()
        res = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_RCLONE_MD5_EXIT="9"))
        self.assertNotEqual(res.returncode, 0)
        self.assertIn(seeded[130], self._on_drive())
        self.assertEqual(self.gatus.calls[-1]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-drive-md5")

    def test_copier_replacement_keeps_the_older_copy_until_the_new_one_is_verified(self) -> None:
        new = self._todays_dump()
        self.comptes_dir.mkdir(parents=True, exist_ok=True)
        (self.comptes_dir / new).write_bytes(b"EARLIER_COPY")

        for failure in ({"MOCK_RCLONE_COPYTO_FAIL": "1"}, {"MOCK_RCLONE_MD5_MISMATCH": "1"}):
            res = self._run_script(COPIER_SCRIPT, self._copier_env(**failure))
            self.assertNotEqual(res.returncode, 0, failure)
            self.assertEqual(self._on_drive(), {new}, failure)
            self.assertEqual((self.comptes_dir / new).read_bytes(), b"EARLIER_COPY", failure)

        res = self._run_script(COPIER_SCRIPT, self._copier_env())
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        self.assertEqual(self._on_drive(), {new})
        self.assertEqual((self.comptes_dir / new).read_bytes(), b"ENCRYPTED_PGDMP_PAYLOAD")
        self.assertEqual(self.gatus.calls[-1]["query"]["success"], "true")

    def test_copier_failed_ceiling_still_uploads_and_120h_purge_covers_it(self) -> None:
        seeded = self._seed_drive(150, 10)
        new = self._todays_dump()
        res = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_RCLONE_LSF_FAIL_ONCE="1"))
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        self.assertEqual(self._on_drive(), {seeded[10], new})
        self.assertIn("ceiling purge failed", res.stdout)
        self.assertEqual(self.gatus.calls[-1]["query"]["success"], "true")

    def test_copier_failed_120h_purge_pushes_false(self) -> None:
        seeded = self._seed_drive(130)
        self._todays_dump()
        res = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_RCLONE_DELETEFILE_FAIL=seeded[130]))
        self.assertNotEqual(res.returncode, 0)
        self.assertIn(seeded[130], self._on_drive())
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-drive-purge")

    def test_copier_stat_failure_pushes_false(self) -> None:
        write_stub(self.stub_dir, "stat", "exit 1\n")
        self._todays_dump()
        res = self._run_script(COPIER_SCRIPT, self._copier_env())
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(len(self.gatus.calls), 1, res.stderr)
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[0]["query"]["error"], "echec-dump-stat")

    def test_copier_pg_restore_and_gpg_failures_push_false(self) -> None:
        self._todays_dump()
        res_pg = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_PG_RESTORE_FAIL="1"))
        self.assertNotEqual(res_pg.returncode, 0)
        self.assertEqual(self.gatus.calls[-1]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-pg-restore")

        res_gpg = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_GPG_FAIL="1"))
        self.assertNotEqual(res_gpg.returncode, 0)
        self.assertEqual(self.gatus.calls[-1]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-gpg-chiffrement")

    # ---- backup.sh (the dump itself) ----

    def test_dump_goes_on_the_fifth_day_even_a_few_minutes_short(self) -> None:
        write_stub(self.stub_dir, "podman", "printf 'PGDMP'\n")
        dumps = self.root / "vigie" / "backups"
        dumps.mkdir(parents=True)
        now = time.time()
        day, quarter = 86400, 900  # the timer starts up to 15 minutes late, at random (RandomizedDelaySec)
        ages = {
            "vigie-day4-late.dump": 4 * day + quarter,
            "vigie-day5-early.dump": 5 * day - quarter,
            "vigie-day5-late.dump": 5 * day + quarter,
        }
        for name, age in ages.items():
            (dumps / name).write_bytes(b"PGDMP")
            os.utime(dumps / name, (now - age, now - age))
        res = self._run_script(DUMP_SCRIPT, {"HOME": to_bash_path(self.root)})
        self.assertEqual(res.returncode, 0, res.stderr)
        left = {p.name for p in dumps.iterdir()}
        self.assertEqual(left & set(ages), {"vigie-day4-late.dump"})
        self.assertEqual(len(left), 2, "the four-day dump and the one just made")


if __name__ == "__main__":
    unittest.main()
