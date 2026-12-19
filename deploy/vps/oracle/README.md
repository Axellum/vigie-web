# Oracle Cloud backup and monitoring configuration

Backup scripts, systemd units, and monitoring configuration running on the Oracle Cloud Marseille host.

## File mapping

| Repository path                          | Path on Oracle                                       | Purpose                                                                                                                                                                                                          |
| ---------------------------------------- | ---------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `bin/tirer-sauvegarde-vigie`             | `/usr/local/bin/tirer-sauvegarde-vigie`              | Pulls the SQLite archive (`/data/vigie.db`), verifies integrity, pushes to OCI Object Storage and Google Drive (purging Drive copies > 30 days only after upload succeeds), notifies Gatus on success or failure |
| `bin/copier-comptes-drive`               | `/usr/local/bin/copier-comptes-drive`                | Validates and GPG-encrypts the latest PostgreSQL accounts dump, uploads to Google Drive, verifies remote MD5, purges remote copies > 5 days only after verified upload, notifies Gatus on success or failure     |
| `bin/pousser-archive-oci`                | `/usr/local/bin/pousser-archive-oci`                 | Uploads an archive file to OCI Object Storage via `${OCI_ARCHIVE_PAR_URL}`                                                                                                                                       |
| `systemd/tirer-sauvegarde-vigie.service` | `/etc/systemd/system/tirer-sauvegarde-vigie.service` | Systemd oneshot unit running `tirer-sauvegarde-vigie` as `sauvegardes`                                                                                                                                           |
| `systemd/tirer-sauvegarde-vigie.timer`   | `/etc/systemd/system/tirer-sauvegarde-vigie.timer`   | Daily timer (`06:15` + 10m jitter)                                                                                                                                                                               |
| `systemd/copier-comptes-drive.service`   | `/etc/systemd/system/copier-comptes-drive.service`   | Systemd oneshot unit running `copier-comptes-drive` as `root` with `/etc/surveillance/secrets.env`                                                                                                               |
| `systemd/copier-comptes-drive.timer`     | `/etc/systemd/system/copier-comptes-drive.timer`     | Daily timer (`06:45` + 5m jitter)                                                                                                                                                                                |
| `surveillance/compose.yaml`              | `/opt/surveillance/compose.yaml`                     | Docker Compose definition for Gatus, VictoriaMetrics, `vmagent`, `vmalert`, `ntfy-relay`, `node-exporter`, and Grafana                                                                                           |
| `surveillance/config/config.yaml`        | `/opt/surveillance/config/config.yaml`               | Gatus probes and external heartbeat endpoints (`Sauvegardes / Vigie API` and `Sauvegardes / Comptes Vigie`)                                                                                                      |
| `surveillance/vmalert/alerts.yml`        | `/opt/surveillance/vmalert/alerts.yml`               | `vmalert` alerting rules evaluated against VictoriaMetrics, including non-France provider circuits and failures                                                                                                  |
| `tests/test_backup_scripts.py`           | —                                                    | Simulated-failure test suite verifying Gatus notifications and post-upload purge ordering                                                                                                                        |

## Tests

Run the simulated-failure tests locally with Python 3 and `bash`:

```sh
python -m unittest -v deploy/vps/oracle/tests/test_backup_scripts.py
```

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
