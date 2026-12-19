# Oracle Cloud backup and monitoring configuration

Backup scripts, systemd units, and monitoring configuration running on the Oracle Cloud Marseille host.

## File mapping

| Repository path                          | Path on Oracle                                       | Purpose                                                                                                                                                                                                                                                                |
| ---------------------------------------- | ---------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `bin/tirer-sauvegarde-vigie`             | `/usr/local/bin/tirer-sauvegarde-vigie`              | Pulls the SQLite archive (`/data/vigie.db`), verifies integrity, pushes to OCI Object Storage and Google Drive (purging Drive copies > 30 days only after upload succeeds; `VIGIE_DRIVE_PURGE=dry-run` only logs them), notifies Gatus on success or failure           |
| `bin/copier-comptes-drive`               | `/usr/local/bin/copier-comptes-drive`                | Validates and GPG-encrypts the latest PostgreSQL accounts dump, uploads to Google Drive, verifies remote MD5; purges remote copies > 7 days first, whatever happens (privacy promise), and > 5 days only after a verified upload; notifies Gatus on success or failure |
| `bin/pousser-archive-oci`                | `/usr/local/bin/pousser-archive-oci`                 | Uploads an archive file to OCI Object Storage via `${OCI_ARCHIVE_PAR_URL}`                                                                                                                                                                                             |
| `systemd/tirer-sauvegarde-vigie.service` | `/etc/systemd/system/tirer-sauvegarde-vigie.service` | Systemd oneshot unit running `tirer-sauvegarde-vigie` as `sauvegardes`                                                                                                                                                                                                 |
| `systemd/tirer-sauvegarde-vigie.timer`   | `/etc/systemd/system/tirer-sauvegarde-vigie.timer`   | Daily timer (`06:15` + 10m jitter)                                                                                                                                                                                                                                     |
| `systemd/copier-comptes-drive.service`   | `/etc/systemd/system/copier-comptes-drive.service`   | Systemd oneshot unit running `copier-comptes-drive` as `root` with `/etc/surveillance/secrets.env`                                                                                                                                                                     |
| `systemd/copier-comptes-drive.timer`     | `/etc/systemd/system/copier-comptes-drive.timer`     | Daily timer (`06:45` + 5m jitter)                                                                                                                                                                                                                                      |
| `surveillance/compose.yaml`              | `/opt/surveillance/compose.yaml`                     | Docker Compose definition for Gatus, VictoriaMetrics, `vmagent`, `vmalert`, `ntfy-relay`, `node-exporter`, and Grafana                                                                                                                                                 |
| `surveillance/config/config.yaml`        | `/opt/surveillance/config/config.yaml`               | Gatus probes and external heartbeat endpoints (`Sauvegardes / Vigie API` and `Sauvegardes / Comptes Vigie`)                                                                                                                                                            |
| `surveillance/vmalert/alerts.yml`        | `/opt/surveillance/vmalert/alerts.yml`               | `vmalert` alerting rules evaluated against VictoriaMetrics, including providers down for a large share of the last hours                                                                                                                                               |
| `tests/test_backup_scripts.py`           | —                                                    | Simulated-failure tests (Gatus reports, purge order, dry-run), run by CI                                                                                                                                                                                               |

## Tests

The simulated-failure tests run in CI (job `Types, format, unit and end-to-end tests`). Locally, with Python 3 and `bash`:

```sh
python -m unittest -v deploy/vps/oracle/tests/test_backup_scripts.py
```

## Deploying on Oracle

Production: only with the owner's go-ahead, one step at a time. The commands below run on the host.

**When.** The host clock is on Paris time. Stay out of 03:15-07:00: the nightly database dumps start around 03:30, the archive copy runs at 06:15 (plus up to 10 min) and the accounts copy at 06:45 (plus up to 5 min). First check that neither copy is running:

```sh
systemctl is-active tirer-sauvegarde-vigie.service copier-comptes-drive.service   # inactive, twice
```

**1. Back up the live files** (the date stays in the name):

```sh
d=$(date +%Y%m%d)
for f in /usr/local/bin/tirer-sauvegarde-vigie /usr/local/bin/copier-comptes-drive \
  /etc/systemd/system/copier-comptes-drive.service \
  /opt/surveillance/config/config.yaml /opt/surveillance/vmalert/alerts.yml; do
  sudo cp -a "$f" "$f.bak-$d"
done
```

**2. Compare and prepare.** Copy this folder to the host (for example to `/tmp/oracle-deploy/`). The scripts and the unit are installed whole: their diff may show only the changes of this pull request, and they hold no placeholder.

```sh
cd /tmp/oracle-deploy
diff -u /usr/local/bin/tirer-sauvegarde-vigie bin/tirer-sauvegarde-vigie
diff -u /usr/local/bin/copier-comptes-drive bin/copier-comptes-drive
diff -u /etc/systemd/system/copier-comptes-drive.service systemd/copier-comptes-drive.service
grep -n '<[a-z-]*>' bin/* systemd/* || echo 'no placeholder'
```

The two YAML files of the repository show placeholders instead of private addresses (see [Private addresses](#private-addresses)), so they are never copied whole. The live file only gets the block this change adds at its end: the `Comptes Vigie` heartbeat for Gatus, the `vigie_providers_health` group for vmalert.

```sh
sudo cat /opt/surveillance/config/config.yaml > config.new.yaml
{ echo; sed -n '/^  # Pushed nightly around 06:45/,$p' surveillance/config/config.yaml; } >> config.new.yaml
sudo cat /opt/surveillance/vmalert/alerts.yml > alerts.new.yml
{ echo; sed -n '/^  - name: vigie_providers_health$/,$p' surveillance/vmalert/alerts.yml; } >> alerts.new.yml
diff -u /opt/surveillance/config/config.yaml config.new.yaml   # the Comptes Vigie block, nothing else
diff -u /opt/surveillance/vmalert/alerts.yml alerts.new.yml    # the vigie_providers_health group, nothing else
sudo docker run --rm -v /tmp/oracle-deploy/alerts.new.yml:/rules.yml:ro \
  docker.io/victoriametrics/vmalert:v1.110.0 -dryRun -rule=/rules.yml
```

**3. Install.** `install` writes a new file, so a copy running at that moment keeps reading the old one; every file ends up `root:root`, as the live YAML files already are.

```sh
sudo install -o root -g root -m 0755 bin/tirer-sauvegarde-vigie bin/copier-comptes-drive /usr/local/bin/
sudo install -o root -g root -m 0644 systemd/copier-comptes-drive.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo install -o root -g root -m 0644 config.new.yaml /opt/surveillance/config/config.yaml
sudo install -o root -g root -m 0644 alerts.new.yml /opt/surveillance/vmalert/alerts.yml
cd /opt/surveillance && sudo docker restart gatus vmalert   # vmalert mounts one file: restart to read the new one
curl -s http://127.0.0.1:3001/api/v1/endpoints/statuses | grep -o 'sauvegardes_comptes-vigie'
curl -s http://127.0.0.1:8428/api/v1/query --data-urlencode 'query=ALERTS{alertstate="firing"}'
```

**4. Drive purge in dry-run mode first.** The 30-day purge of `gdrive:Vigie-Archives/vigie-db/` deletes for good (no trash). Until its first run has been read, it only logs:

```sh
sudo mkdir -p /etc/systemd/system/tirer-sauvegarde-vigie.service.d
printf '[Service]\nEnvironment=VIGIE_DRIVE_PURGE=dry-run\n' |
  sudo tee /etc/systemd/system/tirer-sauvegarde-vigie.service.d/purge-dry-run.conf
sudo systemctl daemon-reload
```

**5. Simulated failure, with nothing written off-site.** Both copies stop before any upload or purge:

```sh
sudo systemd-run --unit=test-backup-failure --wait --pipe -p User=sauvegardes \
  -p EnvironmentFile=/etc/surveillance/secrets.env \
  -E OCI_UPLOAD_BIN=/bin/false -E VIGIE_DRIVE_REMOTE=absent:x /usr/local/bin/tirer-sauvegarde-vigie
sudo systemd-run --unit=test-accounts-failure --wait --pipe \
  -p EnvironmentFile=/etc/surveillance/secrets.env \
  -E COMPTES_DRIVE_REMOTE=absent:x /usr/local/bin/copier-comptes-drive
```

Expected: both end with status 1; Gatus shows `Sauvegardes / Vigie API` failed with `echec-oci-latest,echec-drive-config` and `Sauvegardes / Comptes Vigie` failed with `echec-drive-mkdir`; ntfy sends two alerts. The archive copy still writes its local file in `/srv/sauvegardes/vigie-api/`.

**6. Normal run.** Gatus turns green again and ntfy sends resolved messages:

```sh
sudo systemctl start tirer-sauvegarde-vigie.service
sudo systemctl start copier-comptes-drive.service
journalctl -u tirer-sauvegarde-vigie -n 40 --no-pager   # the files the purge would delete, skipped (dry run)
journalctl -u copier-comptes-drive -n 40 --no-pager
```

If the dry run lists only `vigie-api-*.db.zst` files older than 30 days, remove the drop-in; the next night purges for real:

```sh
sudo rm /etc/systemd/system/tirer-sauvegarde-vigie.service.d/purge-dry-run.conf
sudo systemctl daemon-reload
```

**Rollback.** With `d` set to the date of the `.bak` files (`cp -a` puts back the content, owner and mode of the copy):

```sh
for f in /usr/local/bin/tirer-sauvegarde-vigie /usr/local/bin/copier-comptes-drive \
  /etc/systemd/system/copier-comptes-drive.service \
  /opt/surveillance/config/config.yaml /opt/surveillance/vmalert/alerts.yml; do
  sudo cp -a "$f.bak-$d" "$f"
done
sudo rm -f /etc/systemd/system/tirer-sauvegarde-vigie.service.d/purge-dry-run.conf
sudo systemctl daemon-reload
cd /opt/surveillance && sudo docker restart gatus vmalert
```

Files already purged from Drive cannot come back. This change does not touch the OCI copies.

## Related files already in `deploy/vps/`

The user-level units and scripts running under `vigie` on Oracle match the files already tracked in [`deploy/vps/`](../):

- `deploy/vps/backup.sh` -> `~/vigie/backup.sh`
- `deploy/vps/export-oracle.sh` -> `~/vigie/export-oracle.sh`
- `deploy/vps/vigie-backup.service` -> `~/.config/systemd/user/vigie-backup.service`
- `deploy/vps/vigie-backup.timer` -> `~/.config/systemd/user/vigie-backup.timer`

## Private addresses

The live files hold addresses of private networks; the repository copies show placeholders instead: `<wireguard-ip>` (the host on its tunnel), `<home-router>`, `<home-assistant>`, `<deck>` (machines reached through the tunnel) and `<oracle-private-ip>` (the host on its cloud network). The firewall details are left out of the comments of `surveillance/compose.yaml`, and two comments no longer name the private machine a secret comes from (`surveillance/config/config.yaml`, `bin/copier-comptes-drive`). So `surveillance/config/config.yaml` and `surveillance/compose.yaml` are never copied whole onto the host: only the blocks a change adds are applied there.

## Secrets

No secret values are stored here. Runtime secrets (`OCI_ARCHIVE_PAR_URL`, `ORACLE_GATUS_PUSH_TOKEN`, `NTFY_TOPIC`) are injected from `/etc/surveillance/secrets.env` on the host, and `rclone` credentials live outside version control.
