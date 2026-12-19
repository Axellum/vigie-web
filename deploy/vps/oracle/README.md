# Oracle Cloud backup and monitoring configuration

Snapshot of the backup scripts, systemd units, and monitoring stack running on the Oracle Cloud Marseille host (copied as-is before the fixes in the follow-up PR).

## File mapping

| Repository path                          | Path on Oracle                                       | Purpose                                                                                                                        |
| ---------------------------------------- | ---------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------ |
| `bin/tirer-sauvegarde-vigie`             | `/usr/local/bin/tirer-sauvegarde-vigie`              | Pulls the SQLite archive (`/data/vigie.db`), verifies integrity, pushes to OCI Object Storage and Google Drive, notifies Gatus |
| `bin/copier-comptes-drive`               | `/usr/local/bin/copier-comptes-drive`                | Encrypts the latest PostgreSQL accounts dump with the public GPG key and uploads it to Google Drive                            |
| `bin/pousser-archive-oci`                | `/usr/local/bin/pousser-archive-oci`                 | Uploads an archive file to OCI Object Storage via `${OCI_ARCHIVE_PAR_URL}`                                                     |
| `systemd/tirer-sauvegarde-vigie.service` | `/etc/systemd/system/tirer-sauvegarde-vigie.service` | Systemd oneshot unit running `tirer-sauvegarde-vigie` as `sauvegardes`                                                         |
| `systemd/tirer-sauvegarde-vigie.timer`   | `/etc/systemd/system/tirer-sauvegarde-vigie.timer`   | Daily timer (`06:15` + 10m jitter)                                                                                             |
| `systemd/copier-comptes-drive.service`   | `/etc/systemd/system/copier-comptes-drive.service`   | Systemd oneshot unit running `copier-comptes-drive` as `root`                                                                  |
| `systemd/copier-comptes-drive.timer`     | `/etc/systemd/system/copier-comptes-drive.timer`     | Daily timer (`06:45` + 5m jitter)                                                                                              |
| `surveillance/compose.yaml`              | `/opt/surveillance/compose.yaml`                     | Docker Compose definition for Gatus, VictoriaMetrics, `vmagent`, `vmalert`, `ntfy-relay`, `node-exporter`, and Grafana         |
| `surveillance/config/config.yaml`        | `/opt/surveillance/config/config.yaml`               | Gatus probes and external heartbeat endpoints                                                                                  |
| `surveillance/vmalert/alerts.yml`        | `/opt/surveillance/vmalert/alerts.yml`               | `vmalert` alerting rules evaluated against VictoriaMetrics                                                                     |

## Related files already in `deploy/vps/`

The user-level units and scripts running under `vigie` on Oracle match the files already tracked in [`deploy/vps/`](../):

- `deploy/vps/backup.sh` -> `~/vigie/backup.sh`
- `deploy/vps/export-oracle.sh` -> `~/vigie/export-oracle.sh`
- `deploy/vps/vigie-backup.service` -> `~/.config/systemd/user/vigie-backup.service`
- `deploy/vps/vigie-backup.timer` -> `~/.config/systemd/user/vigie-backup.timer`

## Weather archive, disk watch and alert relay

| Repository path                                   | Path on Oracle                          | Purpose                                                                                                                                                                                                                 |
| ------------------------------------------------- | --------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `bin/archiver-meteo-gdrive`                       | `/usr/local/bin/archiver-meteo-gdrive`  | Weather archive to OCI Object Storage (the name dates from before the move away from Google Drive): wave forecasts at buoys, several models at reference stations, radar tiles while an orange or red warning is active |
| `systemd/archiver-meteo-gdrive.service`, `.timer` | `/etc/systemd/system/`                  | All of the above, daily at 07:30 UTC                                                                                                                                                                                    |
| `systemd/archiver-meteo-radar.service`, `.timer`  | `/etc/systemd/system/`                  | Radar only, every 2 hours (at :05 UTC)                                                                                                                                                                                  |
| `bin/surveiller-disques`                          | `/usr/local/bin/surveiller-disques`     | Disk space of `/` and of the Open-Meteo world volume, pushed to Gatus (`Oracle / Disques`)                                                                                                                              |
| `systemd/surveiller-disques.service`, `.timer`    | `/etc/systemd/system/`                  | Every 15 minutes                                                                                                                                                                                                        |
| `surveillance/ntfy-relay/relay.py`                | `/opt/surveillance/ntfy-relay/relay.py` | vmalert to ntfy: repeats a firing `warning` every 6 h and a `critical` every hour; a `warning` goes out at low priority from 23:00 to 07:00 (Paris time), a `critical` as urgent at any hour                            |
| `surveillance/vmagent/scrape.yml`                 | `/opt/surveillance/vmagent/scrape.yml`  | Local scrape targets of `vmagent`                                                                                                                                                                                       |

These files are byte for byte the live ones.

## Private addresses

The live files hold addresses of private networks; the repository copies show placeholders instead: `<wireguard-ip>` (the host on its tunnel), `<home-router>`, `<home-assistant>`, `<deck>` (machines reached through the tunnel) and `<oracle-private-ip>` (the host on its cloud network). The firewall details are left out of the comments of `surveillance/compose.yaml`, and two comments no longer name the private machine a secret comes from (`surveillance/config/config.yaml`, `bin/copier-comptes-drive`). So `surveillance/config/config.yaml` and `surveillance/compose.yaml` are never copied whole onto the host: only the blocks a change adds are applied there.

## Secrets

No secret values are stored here. Runtime secrets (`OCI_ARCHIVE_PAR_URL`, `ORACLE_GATUS_PUSH_TOKEN`, `NTFY_TOPIC`) are injected from `/etc/surveillance/secrets.env` on the host, and `rclone` credentials live outside version control.
