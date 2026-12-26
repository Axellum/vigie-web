# Oracle Cloud backup and monitoring configuration

Backup scripts, systemd units, and monitoring configuration running on the Oracle Cloud Marseille host.

## File mapping

| Repository path                          | Path on Oracle                                       | Purpose                                                                                                                                                                                                                                                                                                                                                                                                               |
| ---------------------------------------- | ---------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `bin/tirer-sauvegarde-vigie`             | `/usr/local/bin/tirer-sauvegarde-vigie`              | Pulls the SQLite archive (`/data/vigie.db`), verifies integrity, pushes to OCI Object Storage and Google Drive (purging Drive copies > 30 days only after upload succeeds; `VIGIE_DRIVE_PURGE=dry-run` only logs them), notifies Gatus on success or failure                                                                                                                                                          |
| `bin/copier-comptes-drive`               | `/usr/local/bin/copier-comptes-drive`                | Validates and GPG-encrypts the latest PostgreSQL accounts dump, uploads it to Google Drive under a temporary name and verifies its MD5 before it replaces anything; counts the age of a copy from the dump date in its name and purges copies 142 h old first, whatever happens (privacy promise: 7 days), and 120 h old only after a verified upload; notifies Gatus on success or failure                           |
| `bin/pousser-archive-oci`                | `/usr/local/bin/pousser-archive-oci`                 | Uploads an archive file to OCI Object Storage via `${OCI_ARCHIVE_PAR_URL}`                                                                                                                                                                                                                                                                                                                                            |
| `systemd/tirer-sauvegarde-vigie.service` | `/etc/systemd/system/tirer-sauvegarde-vigie.service` | Systemd oneshot unit running `tirer-sauvegarde-vigie` as `sauvegardes`                                                                                                                                                                                                                                                                                                                                                |
| `systemd/tirer-sauvegarde-vigie.timer`   | `/etc/systemd/system/tirer-sauvegarde-vigie.timer`   | Daily timer (`06:15` + 10m jitter)                                                                                                                                                                                                                                                                                                                                                                                    |
| `systemd/copier-comptes-drive.service`   | `/etc/systemd/system/copier-comptes-drive.service`   | Systemd oneshot unit running `copier-comptes-drive` as `root` with `/etc/surveillance/secrets.env`                                                                                                                                                                                                                                                                                                                    |
| `systemd/copier-comptes-drive.timer`     | `/etc/systemd/system/copier-comptes-drive.timer`     | Daily timer (`06:45` + 5m jitter)                                                                                                                                                                                                                                                                                                                                                                                     |
| `surveillance/compose.yaml`              | `/opt/surveillance/compose.yaml`                     | Docker Compose definition for Gatus, VictoriaMetrics, `vmagent`, `vmalert`, `ntfy-relay`, `node-exporter`, and Grafana                                                                                                                                                                                                                                                                                                |
| `surveillance/config/config.yaml`        | `/opt/surveillance/config/config.yaml`               | Gatus probes and external heartbeat endpoints (`Sauvegardes / Vigie API`, `Sauvegardes / Comptes Vigie`, `Oracle / Synchro Open-Meteo`, `Sauvegardes / Archive avant purge`)                                                                                                                                                                                                                                          |
| `surveillance/vmalert/alerts.yml`        | `/opt/surveillance/vmalert/alerts.yml`               | `vmalert` alerting rules evaluated against VictoriaMetrics, including providers down for a large share of the last hours (only while the source is asked; French sources: one alert per family)                                                                                                                                                                                                                       |
| `tests/test_backup_scripts.py`           | —                                                    | Simulated-failure tests (Gatus reports, purges and the dates they count from, dry-run), run by CI                                                                                                                                                                                                                                                                                                                     |
| `tests/test_alert_rules.py`              | —                                                    | Checks that the core provider alert fires within an hour and that provider alerts never ring at night; checks that every provider rule counts a source only while it is asked (a source left alone after failing never alerts); replays the French family rules on the recorded week of 12-19/12/2026 through the code of `ntfy-relay`; checks that the Gatus probe of the French sources no longer alerts; run by CI |
| `tests/french_breakers_2026-12-12.txt`   | —                                                    | The breakers of the 33 French sources from 12/12/2026 15:00 to 19/12/2026 21:00 UTC, every 30 s, read from VictoriaMetrics: the data of that replay                                                                                                                                                                                                                                                                   |
| `tests/french_reads_2026-12-12.txt`      | —                                                    | Whether each of those sources was read in the 40 min before, on the same points, read from VictoriaMetrics: the other data of that replay                                                                                                                                                                                                                                                                             |

## Tests

The simulated-failure tests run in CI (job `Types, format, unit and end-to-end tests`). Locally, with Python 3 and `bash`:

```sh
python -m unittest -v deploy/vps/oracle/tests/test_backup_scripts.py deploy/vps/oracle/tests/test_alert_rules.py
```

## Keeping what the server erases

Some weather data is erased before it can be scored against measurements. `bin/archive-before-purge` copies it, once an hour, to
`archives/before-purge/<day>/` of the bucket, as one tar per run, through `pousser-archive-oci`. It only reads the data folders;
what it sent is listed in `/var/lib/vigie-before-purge/sent.txt`.

| What                                                       | Kept on the host      | Kept per day (25/12/2026 sizes) |
| ---------------------------------------------------------- | --------------------- | ------------------------------- |
| Rain calculations run in silence (gateway and API)         | 30 days               | about 6 MB                      |
| Lightning seen by satellite, daily minimum, run in silence | 30 and 120 days       | about 0.5 MB                    |
| PE-AROME and PE-ARPEGE maps                                | the last 3 and 2 runs | about 1.3 MB                    |
| AROME-PI hail, visibility, type, gusts and rain, at gauges | the last 3 hours      | about 2.8 MB                    |
| AROME overseas, every value, at the overseas stations      | 12 hours              | about 0.8 MB                    |

About 12 MB a day, 4 to 4.5 GB a year. The served answers of the forecast bench are not erased, and the wave buoys (CANDHIS) give
their history again on request: neither is copied here. A tar holds the same folder layout as the data folders.

Installed on 25/12/2026. To install or update it (production, only with the owner's go-ahead), from a checkout of this
repository:

```sh
scp deploy/vps/oracle/bin/archive-before-purge deploy/vps/oracle/systemd/archive-before-purge.service \
  deploy/vps/oracle/systemd/archive-before-purge.timer deploy/vps/oracle/data/overseas-rain-stations.csv \
  deploy/vps/oracle/surveillance/config/config.yaml <host>:/tmp/
```

Then on the host, first the probe the script reports to (the live file keeps its addresses: only the block is added):

```sh
sudo grep -c 'name: Archive avant purge' /opt/surveillance/config/config.yaml   # 0: go on; 1: the probe is there, skip this block
sudo cp -a /opt/surveillance/config/config.yaml /opt/surveillance/config/config.yaml.bak-$(date +%Y%m%d)
sudo cat /opt/surveillance/config/config.yaml > config.new.yaml
{ echo; sed -n '/^  # Pushed hourly by archive-before-purge/,/^        description:/p' /tmp/config.yaml; } >> config.new.yaml
sudo diff -u /opt/surveillance/config/config.yaml config.new.yaml              # the new probe, nothing else
sudo install -o root -g root -m 0644 config.new.yaml /opt/surveillance/config/config.yaml && rm config.new.yaml
(cd /opt/surveillance && sudo docker restart gatus)
```

Then the script (the rain gauges are read from the gateway's own checkout):

```sh
sudo install -m 0755 /tmp/archive-before-purge /usr/local/bin/archive-before-purge
sudo install -d -m 0755 /usr/local/share/vigie-before-purge
sudo install -m 0644 ~/meteo-france-api/app/data/rain-gauges.npz /tmp/overseas-rain-stations.csv /usr/local/share/vigie-before-purge/
sudo install -m 0644 /tmp/archive-before-purge.service /tmp/archive-before-purge.timer /etc/systemd/system/
sudo /usr/local/bin/archive-before-purge --dry-run      # counts what would go; sends and writes nothing
sudo systemctl daemon-reload
sudo systemctl start archive-before-purge.service; journalctl -u archive-before-purge.service -n 20 --no-pager
sudo systemctl enable --now archive-before-purge.timer
curl -s http://127.0.0.1:3001/api/v1/endpoints/statuses | grep -o 'sauvegardes_archive-avant-purge'   # the run above was reported
```

The journal must show `done: ... new ones sent, 0 unreadable`. The service ends in failure, after sending what it could, when
a data folder is missing or a file still on the disk cannot be read. Each run is reported to Gatus (`Sauvegardes / Archive avant
purge`): the phone rings after two runs in failure, or when none has reported for about three hours. A file of the last ten
minutes waits for the next run, as a calculation may still be adding to it.

Trying the alert, without harm: the two runs below fail because their upload command is `/bin/false`, and write nothing (their
state file is a throwaway one). The phone rings after the second.

```sh
for n in 1 2; do sudo systemd-run --unit=test-archive-alert-$n --collect --wait --pipe -p EnvironmentFile=/etc/surveillance/secrets.env \
  /usr/local/bin/archive-before-purge --state /tmp/test-archive-alert.txt --push /bin/false; done
```

Both end with `ERROR: upload failed`. Two real runs then close the alert (`sudo systemctl start archive-before-purge.service`,
twice), and ntfy sends the resolved message.

To undo (what is in the bucket stays; also take the probe's block out of the Gatus file and restart Gatus, or it will ring):

```sh
sudo systemctl disable --now archive-before-purge.timer
sudo rm /etc/systemd/system/archive-before-purge.service /etc/systemd/system/archive-before-purge.timer /usr/local/bin/archive-before-purge
sudo rm -r /usr/local/share/vigie-before-purge /var/lib/vigie-before-purge
sudo systemctl daemon-reload
```

## Deploying on Oracle

Production: only with the owner's go-ahead, one step at a time. The commands below run on the host.

**When.** The host clock is on Paris time. Stay out of 03:15-07:00: the nightly database dumps start around 03:30, the archive copy runs at 06:15 (plus up to 10 min) and the accounts copy at 06:45 (plus up to 5 min).

**0. Checks before anything changes.** Stop at the first `STOP`.

```sh
systemctl is-active tirer-sauvegarde-vigie.service copier-comptes-drive.service   # inactive, twice
# Step 5 sends both copies to a remote named "absent", which must not exist, so that nothing is written.
# Each user must list gdrive: (otherwise the check itself failed) and not absent:.
r=$(sudo systemd-run --quiet --collect --wait --pipe -p User=sauvegardes \
  -p EnvironmentFile=/etc/surveillance/secrets.env rclone listremotes)
printf '%s\n' "$r" | grep -qx 'gdrive:' || echo 'STOP: no remote list for sauvegardes'
printf '%s\n' "$r" | grep -qx 'absent:' && echo 'STOP: remote absent: exists (sauvegardes)'
r=$(sudo systemd-run --quiet --collect --wait --pipe \
  -p EnvironmentFile=/etc/surveillance/secrets.env rclone listremotes)
printf '%s\n' "$r" | grep -qx 'gdrive:' || echo 'STOP: no remote list for root'
printf '%s\n' "$r" | grep -qx 'absent:' && echo 'STOP: remote absent: exists (root)'
# Step 3 adds the blocks below to the live files: they must not be there yet.
sudo grep -q 'name: Comptes Vigie' /opt/surveillance/config/config.yaml && echo 'STOP: Comptes Vigie already in Gatus'
sudo grep -q 'name: vigie_providers_health' /opt/surveillance/vmalert/alerts.yml && echo 'STOP: group already in vmalert'
# Step 2 adds this drop-in and the rollback removes it: it must not be there already, nor another purge setting.
sudo test -e /etc/systemd/system/tirer-sauvegarde-vigie.service.d/purge-dry-run.conf && echo 'STOP: drop-in already there'
systemctl show tirer-sauvegarde-vigie.service -p Environment | grep -q VIGIE_DRIVE_PURGE && echo 'STOP: purge set in the unit'
sudo grep -q '^VIGIE_DRIVE_PURGE=' /etc/surveillance/secrets.env && echo 'STOP: purge set in secrets.env'
```

**1. Back up the live files.** The stamp goes down to the second and an existing copy is never overwritten. Write down the stamp: the rollback needs it.

```sh
d=$(date +%Y%m%dT%H%M%S); echo "backup stamp: $d"
for f in /usr/local/bin/tirer-sauvegarde-vigie /usr/local/bin/copier-comptes-drive \
  /etc/systemd/system/copier-comptes-drive.service \
  /opt/surveillance/config/config.yaml /opt/surveillance/vmalert/alerts.yml; do
  { sudo test ! -e "$f.bak-$d" && sudo cp -a "$f" "$f.bak-$d"; } || echo "STOP: $f.bak-$d"
done
```

**2. Drive purge in dry-run mode, before the new script is installed.** The 30-day purge of `gdrive:Vigie-Archives/vigie-db/` is new and deletes for good (no trash). Until its first run has been read, it only logs, even if the timer fires right after step 4:

```sh
sudo mkdir -p /etc/systemd/system/tirer-sauvegarde-vigie.service.d
printf '[Service]\nEnvironment=VIGIE_DRIVE_PURGE=dry-run\n' |
  sudo tee /etc/systemd/system/tirer-sauvegarde-vigie.service.d/purge-dry-run.conf
sudo systemctl daemon-reload
systemctl show tirer-sauvegarde-vigie.service -p Environment   # VIGIE_DRIVE_PURGE=dry-run
```

The accounts copy has no dry run: its purges only touch `comptes-*.dump.gpg` copies, and the privacy page does not allow keeping them longer.

**3. Compare and prepare.** Copy this folder to the host (for example to `/tmp/oracle-deploy/`). The scripts and the unit are installed whole: their diff may show only the changes of this pull request, and they hold no placeholder.

```sh
cd /tmp/oracle-deploy
diff -u /usr/local/bin/tirer-sauvegarde-vigie bin/tirer-sauvegarde-vigie
diff -u /usr/local/bin/copier-comptes-drive bin/copier-comptes-drive
diff -u /etc/systemd/system/copier-comptes-drive.service systemd/copier-comptes-drive.service
grep -n '<[a-z-]*>' bin/* systemd/* || echo 'no placeholder'
```

The two YAML files of the repository show placeholders instead of private addresses (see [Private addresses](#private-addresses)), so they are never copied whole. The live file only gets the block this change adds at its end: the `Comptes Vigie` heartbeat for Gatus, the `vigie_providers_health` group for vmalert. In the live vmalert file, one line also changes: `OpenMeteoPublicFallbackCritical` becomes a warning (19/12/2026, so that it no longer rings as urgent at night).

```sh
sudo cat /opt/surveillance/config/config.yaml > config.new.yaml
{ echo; sed -n '/^  # Pushed nightly around 06:45/,$p' surveillance/config/config.yaml; } >> config.new.yaml
sudo cat /opt/surveillance/vmalert/alerts.yml > alerts.new.yml
{ echo; sed -n '/^  - name: vigie_providers_health$/,$p' surveillance/vmalert/alerts.yml; } >> alerts.new.yml
sed -i '/^      - alert: OpenMeteoPublicFallbackCritical$/,/^          severity: / s/^          severity: critical$/          severity: warning/' alerts.new.yml
diff -u /opt/surveillance/config/config.yaml config.new.yaml   # the Comptes Vigie block, nothing else
diff -u /opt/surveillance/vmalert/alerts.yml alerts.new.yml    # that severity line and the vigie_providers_health group, nothing else
sudo docker run --rm --pull never -v /tmp/oracle-deploy/alerts.new.yml:/rules.yml:ro \
  docker.io/victoriametrics/vmalert:v1.110.0 -dryRun -rule=/rules.yml
```

**4. Install.** `install` writes a new file, so a copy running at that moment keeps reading the old one; every file ends up `root:root`, as the live YAML files already are.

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

**5. Simulated failure, with nothing written off-site.** Both copies stop before any upload or purge:

```sh
sudo systemd-run --unit=test-backup-failure --collect --wait --pipe -p User=sauvegardes \
  -p EnvironmentFile=/etc/surveillance/secrets.env \
  -E OCI_UPLOAD_BIN=/bin/false -E VIGIE_DRIVE_REMOTE=absent:x /usr/local/bin/tirer-sauvegarde-vigie
sudo systemd-run --unit=test-accounts-failure --collect --wait --pipe \
  -p EnvironmentFile=/etc/surveillance/secrets.env \
  -E COMPTES_DRIVE_REMOTE=absent:x /usr/local/bin/copier-comptes-drive
```

Expected: both end with status 1; Gatus shows `Sauvegardes / Vigie API` failed with `echec-oci-latest,echec-drive-config` (plus `echec-oci-hebdo` on a Sunday or the first of a month) and `Sauvegardes / Comptes Vigie` failed with `echec-drive-mkdir`; ntfy sends two alerts. The archive copy still writes its local file in `/srv/sauvegardes/vigie-api/`.

**6. Normal runs.** Gatus closes an alert after two successes in a row (`success-threshold: 2`), so each copy runs twice, a few minutes apart; after the second runs, ntfy sends two resolved messages. The second archive copy adds one more file in `/srv/sauvegardes/vigie-api/` and on Drive; the second accounts copy replaces its copy of the same dump, once the new one is verified (`earlier copy of the same dump replaced` in its log). Leaving the second runs to the next night also works, but the two alerts stay open until then.

```sh
sudo systemctl start tirer-sauvegarde-vigie.service
sudo systemctl start copier-comptes-drive.service
journalctl -u tirer-sauvegarde-vigie -n 40 --no-pager   # the files the purge would delete, skipped (dry run)
journalctl -u copier-comptes-drive -n 40 --no-pager
sudo systemctl start tirer-sauvegarde-vigie.service
sudo systemctl start copier-comptes-drive.service
```

If the dry run lists only `vigie-api-*.db.zst` files older than 30 days, remove the drop-in; the next night purges for real:

```sh
sudo rm /etc/systemd/system/tirer-sauvegarde-vigie.service.d/purge-dry-run.conf
sudo systemctl daemon-reload
```

**Rollback.** With `d` set to the stamp written down at step 1 (`cp -a` puts back the content, owner and mode of the copy). The drop-in removed here is the one step 2 added: step 0 checked that none was there before.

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

## Updating Grafana

Production: only with the owner's go-ahead. Only Grafana stops, for about a minute; the measurements, the alerts and the sites
do not depend on it. Its database changes at the first start of a new version: keep a copy made while it is stopped.

`compose.yaml` on the server differs from the one here (comments, quotes): change its lines, do not copy the file over it.
Example from 11.5.2 to 13.4.1:

```sh
cd /opt/surveillance && d=$(date +%Y%m%d-%H%M) && echo "$d"          # write it down: the rollback needs it
sudo docker pull docker.io/grafana/grafana:13.4.1
sudo cp -a compose.yaml compose.yaml.bak-$d
sudo sed -i -e 's#docker.io/grafana/grafana-oss:11.5.2#docker.io/grafana/grafana:13.4.1#' \
  -e '/^  grafana:$/,/^volumes:$/s/mem_limit: 384m/mem_limit: 512m/' compose.yaml
sudo diff -u compose.yaml.bak-$d compose.yaml                         # two lines: Grafana's image and memory limit
```

Read the `diff`. Two lines changed and nothing else: go on, in the same shell. The new version starts only if the copy was made
and can be read:

```sh
sudo docker compose stop grafana &&
  sudo tar -C /var/lib/docker/volumes/surveillance_grafana-data/_data -czf grafana-data-$d.tgz . &&
  sudo chmod 600 grafana-data-$d.tgz && sudo tar -tzf grafana-data-$d.tgz >/dev/null &&
  sudo docker compose up -d --no-deps grafana                         # 600: the copy holds the hash of the admin password
```

If it stopped before the last line, `sudo docker compose start grafana` brings the old version back.

Then check, from the server:

```sh
curl -fsS http://127.0.0.1:3002/api/health                             # "version": "13.4.1", "database": "ok"
curl -fsS 'http://127.0.0.1:3002/api/search?type=dash-db'              # the dashboard "Capacité & Limites Vigie"
sudo docker stats --no-stream grafana                                  # 240 to 290 MB, its limit is 512
```

and open the dashboard in a browser: every panel draws its curves.

**Rollback**, with `d` set to the stamp written down (it checks the two copies, then empties
Grafana's volume and puts its copy back; nothing else is in it):

```sh
cd /opt/surveillance && sudo test -s "compose.yaml.bak-$d" &&
  sudo tar -tzf "grafana-data-$d.tgz" >/dev/null && sudo docker compose stop grafana && sudo sh -c "
  v=/var/lib/docker/volumes/surveillance_grafana-data/_data
  find \$v -mindepth 1 -delete && tar -C \$v -xzpf grafana-data-$d.tgz && cp -a compose.yaml.bak-$d compose.yaml" &&
  sudo docker compose up -d --no-deps grafana
```

## Related files already in `deploy/vps/`

The user-level units and scripts running under `vigie` on Oracle match the files already tracked in [`deploy/vps/`](../):

- `deploy/vps/backup.sh` -> `~/vigie/backup.sh`
- `deploy/vps/export-oracle.sh` -> `~/vigie/export-oracle.sh`
- `deploy/vps/vigie-backup.service` -> `~/.config/systemd/user/vigie-backup.service`
- `deploy/vps/vigie-backup.timer` -> `~/.config/systemd/user/vigie-backup.timer`

## Weather archive, disk watch and alert relay

| Repository path                                   | Path on Oracle                          | Purpose                                                                                                                                                                                                                                                                                                  |
| ------------------------------------------------- | --------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `bin/archiver-meteo-gdrive`                       | `/usr/local/bin/archiver-meteo-gdrive`  | Weather archive to OCI Object Storage (the name dates from before the move away from Google Drive): wave forecasts at buoys, several models at reference stations and what the French ones measured each day (`obs`, from the vigie-meteo gateway), radar tiles while an orange or red warning is active |
| `systemd/archiver-meteo-gdrive.service`, `.timer` | `/etc/systemd/system/`                  | All of the above, daily at 07:30 UTC                                                                                                                                                                                                                                                                     |
| `systemd/archiver-meteo-radar.service`, `.timer`  | `/etc/systemd/system/`                  | Radar only, every 2 hours (at :05 UTC)                                                                                                                                                                                                                                                                   |
| `bin/surveiller-disques`                          | `/usr/local/bin/surveiller-disques`     | Disk space of `/` and of the Open-Meteo world volume, pushed to Gatus (`Oracle / Disques`)                                                                                                                                                                                                               |
| `systemd/surveiller-disques.service`, `.timer`    | `/etc/systemd/system/`                  | Every 15 minutes                                                                                                                                                                                                                                                                                         |
| `surveillance/ntfy-relay/relay.py`                | `/opt/surveillance/ntfy-relay/relay.py` | vmalert to ntfy: repeats a firing `warning` every 6 h and a `critical` every hour; a `warning` goes out at low priority from 23:00 to 07:00 (Paris time), a `critical` as urgent at any hour                                                                                                             |
| `surveillance/vmagent/scrape.yml`                 | `/opt/surveillance/vmagent/scrape.yml`  | Local scrape targets of `vmagent`                                                                                                                                                                                                                                                                        |
| `bin/archive-before-purge`                        | `/usr/local/bin/archive-before-purge`   | Keeps, in the same bucket, the weather data erased before it is scored: see above                                                                                                                                                                                                                        |
| `systemd/archive-before-purge.service`, `.timer`  | `/etc/systemd/system/`                  | Every hour (at :40)                                                                                                                                                                                                                                                                                      |
| `data/overseas-rain-stations.csv`                 | `/usr/local/share/vigie-before-purge/`  | Météo-France stations of the overseas departments (Licence Ouverte 2.0)                                                                                                                                                                                                                                  |
| `tests/test_archive_before_purge.py`              | —                                       | Run by CI, with made-up data folders and a stubbed upload                                                                                                                                                                                                                                                |

These files are byte for byte the live ones.

## Private addresses

The live files hold addresses of private networks; the repository copies show placeholders instead: `<wireguard-ip>` (the host on its tunnel), `<home-router>`, `<home-assistant>`, `<deck>` (machines reached through the tunnel) and `<oracle-private-ip>` (the host on its cloud network). The firewall details are left out of the comments of `surveillance/compose.yaml`, and two comments no longer name the private machine a secret comes from (`surveillance/config/config.yaml`, `bin/copier-comptes-drive`). So `surveillance/config/config.yaml` and `surveillance/compose.yaml` are never copied whole onto the host: only the blocks a change adds are applied there.

## Secrets

No secret values are stored here. Runtime secrets (`OCI_ARCHIVE_PAR_URL`, `ORACLE_GATUS_PUSH_TOKEN`, `NTFY_TOPIC`) are injected from `/etc/surveillance/secrets.env` on the host, and `rclone` credentials live outside version control.
