"""Automated simulated-failure tests for Oracle backup scripts.

Runs the real bash scripts (tirer-sauvegarde-vigie and copier-comptes-drive)
against a real local HTTP server acting as Gatus and stubbed CLI binaries at
the front of PATH. Verifies:
  1. Failure reporting (success=false + reason) to Gatus on any off-site or
     validation error.
  2. Local copy retention in tirer-sauvegarde-vigie when off-site upload fails.
  3. UpdateHostKeys=no passed to ssh in tirer-sauvegarde-vigie.
  4. Retention purges: the 30-day Drive purge of tirer-sauvegarde-vigie and the
     5-day purge of copier-comptes-drive run ONLY AFTER the upload (and the Drive
     MD5 check) succeeds; the 7-day privacy ceiling of copier-comptes-drive runs
     first, whatever happens next.
  5. A Gatus outage never fails a backup.
"""

from __future__ import annotations

from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import shutil
import stat
import subprocess
import sys
import tempfile
import threading
import time
from typing import Any
import unittest
import urllib.parse

ORACLE_DIR = Path(__file__).resolve().parent.parent
TIRER_SCRIPT = ORACLE_DIR / "bin" / "tirer-sauvegarde-vigie"
COPIER_SCRIPT = ORACLE_DIR / "bin" / "copier-comptes-drive"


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
    write_stub(
        stub_dir,
        "rclone",
        f"""
printf 'rclone %s\\n' "$*" >> "{log_bash}"
cmd="${{1:-}}"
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
    [ "${{MOCK_RCLONE_MKDIR_FAIL:-0}}" != "1" ]
    ;;
  copy)
    [ "${{MOCK_RCLONE_COPY_FAIL:-0}}" != "1" ]
    ;;
  copyto)
    [ "${{MOCK_RCLONE_COPYTO_FAIL:-0}}" != "1" ]
    src="${{2:-}}"
    md5sum "$src" | cut -d' ' -f1 > "{state_bash}/uploaded.md5"
    ;;
  md5sum)
    if [ -f "{state_bash}/uploaded.md5" ]; then
      if [ "${{MOCK_RCLONE_MD5_MISMATCH:-0}}" = "1" ]; then
        echo "00000000000000000000000000000000  uploaded"
      else
        printf '%s  uploaded\\n' "$(cat "{state_bash}/uploaded.md5")"
      fi
    fi
    ;;
  delete)
    [ "${{MOCK_RCLONE_DELETE_FAIL:-0}}" != "1" ]
    # Fail only the purge of one age (e.g. 7d) when asked.
    if [ -n "${{MOCK_RCLONE_DELETE_FAIL_AGE:-}}" ]; then
      case " $* " in
        *" --min-age ${{MOCK_RCLONE_DELETE_FAIL_AGE}} "*) exit 1 ;;
      esac
    fi
    ;;
  deletefile)
    exit 0
    ;;
  lsf)
    echo "comptes-20261219T0233Z.dump.gpg"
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


def make_valid_dump(path: Path, *, age_hours: int = 1) -> None:
    payload = b"PGDMP" + b"\x00" * 12000
    path.write_bytes(payload)
    ts = time.time() - age_hours * 3600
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
            "COMPTES_RETENTION": "5d",
        }
        env.update(overrides)
        return env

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

    def test_gatus_outage_never_fails_a_backup(self) -> None:
        closed_port = "http://127.0.0.1:1"
        res = self._run_script(TIRER_SCRIPT, self._tirer_env(), gatus_url=closed_port)
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        self.assertEqual(len(list(self.backup_dir.glob("vigie-api-*.db.zst"))), 1)

        make_valid_dump(self.src_dir / "vigie-20261219T0233Z.dump", age_hours=1)
        res = self._run_script(COPIER_SCRIPT, self._copier_env(), gatus_url=closed_port)
        self.assertEqual(res.returncode, 0, msg=res.stderr)

    def _deletes(self, age: str) -> list[int]:
        return [
            i for i, c in enumerate(self._calls()) if c.startswith("rclone delete ") and f"--min-age {age}" in c
        ]

    def test_copier_success_7d_ceiling_first_then_5d_after_upload_and_md5(self) -> None:
        make_valid_dump(self.src_dir / "vigie-20261219T0233Z.dump", age_hours=1)
        res = self._run_script(COPIER_SCRIPT, self._copier_env())
        self.assertEqual(res.returncode, 0, msg=res.stderr)

        calls = self._calls()
        copyto_idx = next(i for i, c in enumerate(calls) if c.startswith("rclone copyto "))
        md5_indices = [i for i, c in enumerate(calls) if c.startswith("rclone md5sum ")]
        ceiling, after = self._deletes("7d"), self._deletes("5d")
        self.assertEqual(len(ceiling), 1, calls)
        self.assertEqual(len(after), 1, calls)
        self.assertLess(ceiling[0], copyto_idx)
        self.assertLess(copyto_idx, md5_indices[-1])
        self.assertLess(md5_indices[-1], after[0])
        for i in ceiling + after:
            self.assertIn("gdrive:Vigie-Archives/comptes ", calls[i])
            self.assertIn("--include comptes-*.dump.gpg", calls[i])
            self.assertIn("--drive-use-trash=false", calls[i])

        self.assertEqual(len(self.gatus.calls), 1)
        self.assertEqual(self.gatus.calls[0]["path"], "/api/v1/endpoints/sauvegardes_comptes-vigie/external")
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "true")

    def test_copier_stale_dump_keeps_7d_ceiling_skips_5d_and_pushes_false(self) -> None:
        make_valid_dump(self.src_dir / "vigie-20261217T0233Z.dump", age_hours=40)
        res = self._run_script(COPIER_SCRIPT, self._copier_env())
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(len(self._deletes("7d")), 1)
        self.assertEqual(self._deletes("5d"), [])
        self.assertEqual(len(self.gatus.calls), 1)
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[0]["query"]["error"], "echec-dump-ancien")

    def test_copier_missing_key_keeps_7d_ceiling(self) -> None:
        make_valid_dump(self.src_dir / "vigie-20261219T0233Z.dump", age_hours=1)
        res = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_GPG_NO_KEY="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(len(self._deletes("7d")), 1)
        self.assertEqual(self._deletes("5d"), [])
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-gpg-cle")

    def test_copier_upload_failure_keeps_7d_ceiling_skips_5d(self) -> None:
        make_valid_dump(self.src_dir / "vigie-20261219T0233Z.dump", age_hours=1)
        res = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_RCLONE_COPYTO_FAIL="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(len(self._deletes("7d")), 1)
        self.assertEqual(self._deletes("5d"), [])
        self.assertEqual(len(self.gatus.calls), 1)
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[0]["query"]["error"], "echec-drive-envoi")

    def test_copier_md5_mismatch_skips_5d(self) -> None:
        make_valid_dump(self.src_dir / "vigie-20261219T0233Z.dump", age_hours=1)
        res = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_RCLONE_MD5_MISMATCH="1"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(len(self._deletes("7d")), 1)
        self.assertEqual(self._deletes("5d"), [])
        self.assertEqual(len(self.gatus.calls), 1)
        self.assertEqual(self.gatus.calls[0]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[0]["query"]["error"], "echec-drive-md5")

    def test_copier_failed_7d_ceiling_still_uploads_and_5d_covers_it(self) -> None:
        make_valid_dump(self.src_dir / "vigie-20261219T0233Z.dump", age_hours=1)
        res = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_RCLONE_DELETE_FAIL_AGE="7d"))
        self.assertEqual(res.returncode, 0, msg=res.stderr)
        self.assertTrue(any(c.startswith("rclone copyto ") for c in self._calls()))
        self.assertEqual(len(self._deletes("5d")), 1)
        self.assertIn("7d purge failed", res.stdout)
        self.assertEqual(self.gatus.calls[-1]["query"]["success"], "true")

    def test_copier_failed_5d_purge_pushes_false(self) -> None:
        make_valid_dump(self.src_dir / "vigie-20261219T0233Z.dump", age_hours=1)
        res = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_RCLONE_DELETE_FAIL_AGE="5d"))
        self.assertNotEqual(res.returncode, 0)
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-drive-purge")

    def test_copier_pg_restore_and_gpg_failures_push_false(self) -> None:
        make_valid_dump(self.src_dir / "vigie-20261219T0233Z.dump", age_hours=1)
        res_pg = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_PG_RESTORE_FAIL="1"))
        self.assertNotEqual(res_pg.returncode, 0)
        self.assertEqual(self.gatus.calls[-1]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-pg-restore")

        res_gpg = self._run_script(COPIER_SCRIPT, self._copier_env(MOCK_GPG_FAIL="1"))
        self.assertNotEqual(res_gpg.returncode, 0)
        self.assertEqual(self.gatus.calls[-1]["query"]["success"], "false")
        self.assertEqual(self.gatus.calls[-1]["query"]["error"], "echec-gpg-chiffrement")

if __name__ == "__main__":
    unittest.main()
