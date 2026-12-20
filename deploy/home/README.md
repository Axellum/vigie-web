# Watching from home

Gatus, vmalert and ntfy-relay run on the rented server ([`../vps/oracle/`](../vps/oracle/README.md)). They ring for
everything, except the loss of that server itself. These files close that gap from the owner's home, and let Gatus
know when the home side stops:

| File                                      | Installed at (home machine)                     | Role                                                                                                                                                                                                                                                                       |
| ----------------------------------------- | ----------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `deck/surveiller-vigie`                   | `~/.local/bin/surveiller-vigie`                 | Reads the public API health, the site, the home page and the Gatus health page; rings ntfy.sh directly after 3 failed runs (about 9 min), once, with a reminder every 6 h and one resolved message; pushes the heartbeat `Maison / Veilleur du Deck` to Gatus on every run |
| `deck/surveiller-vigie.service`, `.timer` | `~/.config/systemd/user/`                       | Runs it every 3 minutes as a user unit                                                                                                                                                                                                                                     |
| `ha/vigie_battement_gatus.yaml`           | `packages/` of the Home Assistant configuration | Pushes the heartbeat `Maison / Battement de HA` every 5 minutes                                                                                                                                                                                                            |
| `tests/test_home_watch.py`                | —                                               | Simulated outages, reminders, home Internet down, no secret in the log; the heartbeat keys match Gatus                                                                                                                                                                     |

Why from home and not from a free uptime service: the home machine needs no new account, already reaches Gatus through
the private tunnel, and sends to the same ntfy topic as Gatus, which does not depend on the rented server. What it
does not cover: the home Internet and the rented server down at the same time (then nobody rings), and a home outage
alone, which Gatus already reports through its home router probe.

The two heartbeats use a token of their own (`ORACLE_GATUS_MAISON_TOKEN`), not the one of the backup heartbeats.

## Install

Secrets never pass through this repository or a terminal echo.

1. Rented server: add `ORACLE_GATUS_MAISON_TOKEN` to `/etc/surveillance/secrets.env`, add the two `Maison` blocks at
   the end of `external-endpoints:` of the live Gatus file, check the new file with a throwaway Gatus, then recreate
   the container so that it reads the new variable: `sudo docker compose up -d gatus` in `/opt/surveillance`
   (`docker restart` keeps the old environment).
2. Deck: copy the script and the two units, write `~/.config/surveiller-vigie/env` (mode 600) with `NTFY_TOPIC`,
   `ORACLE_GATUS_MAISON_TOKEN` and `GATUS_URL` (the private address of Gatus), then
   `systemctl --user daemon-reload && systemctl --user enable --now surveiller-vigie.timer`. User units run while the
   user session runs; on a machine that does not log in by itself, `loginctl enable-linger`.
3. Home Assistant: copy the package, add `gatus_battement_ha_url` and `gatus_battement_bearer` to `secrets.yaml`
   (forms in the package header), then call `rest_command.reload` and `automation.reload`.

## Proof

1. Gatus shows `Maison / Veilleur du Deck` and `Maison / Battement de HA` healthy after their first pushes.
2. Stop one heartbeat on purpose (`systemctl --user stop surveiller-vigie.timer`, or turn the HA automation off): the
   ntfy alert arrives 20 to 30 min (Deck) or 30 to 45 min (HA) after the last heartbeat: Gatus checks a heartbeat once per
   interval, counted from its own start, and rings at the second missed check. Start it again: one resolved message after two pushes.
3. The home watch itself: run it with `VIGIE_URL` pointing at an address that does not answer and a state file of its
   own; the third run sends the alert.
