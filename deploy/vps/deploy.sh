#!/usr/bin/env bash
# Installs and updates Vigie on a rented server (Debian 13, Podman rootless quadlets). See README.md.
#
#   VIGIE_HOST=<address> deploy/vps/deploy.sh setup           # once: system, user "vigie", firewall (admin account, sudo)
#   VIGIE_HOST_MANAGED=1 VIGIE_HOST=<address> deploy/vps/deploy.sh setup   # a host that keeps its own firewall and SSH
#                                                             # settings (Docker next to it): Podman and the user only
#   VIGIE_HOST=<address> deploy/vps/deploy.sh files           # quadlets, Caddyfile, backup timer and scripts, health scripts
#   VIGIE_HOST=<address> deploy/vps/deploy.sh secrets         # once: the database password, made on the server
#   <key> | VIGIE_HOST=<address> deploy/vps/deploy.sh firms-key   # the NASA FIRMS key, read on stdin
#   <token> | VIGIE_HOST=<address> deploy/vps/deploy.sh admin-token  # the API's admin token, read on stdin
#   <key> | VIGIE_HOST=<address> deploy/vps/deploy.sh vapid-public   # the notifications' keys (web-push), on stdin
#   <key> | VIGIE_HOST=<address> deploy/vps/deploy.sh vapid-private
#   <file> | VIGIE_HOST=<address> deploy/vps/deploy.sh fcm-key   # optional: the Firebase service account (JSON), on stdin
#   VIGIE_HOST=<address> deploy/vps/deploy.sh api [ref]       # the vigie-api repository (VIGIE_API_REPO), origin/main
#   VIGIE_HOST=<address> deploy/vps/deploy.sh web [ref]       # this repository, origin/main
#   VIGIE_HOST=<address> deploy/vps/deploy.sh caddy [ref]     # Caddy with the rate limit module (caddy/Containerfile)
#   VIGIE_HOST=<address> deploy/vps/deploy.sh db [ref]        # PostgreSQL with PostGIS (db/Containerfile)
#   VIGIE_HOST=<address> deploy/vps/deploy.sh basemap <folder>  # Vigie's base map, a folder <out>/<date> made by
#                                                             # scripts/build-basemap.mjs; "basemap off" goes back to OpenFreeMap's
#   VIGIE_HOST=<address> deploy/vps/deploy.sh scenarios [ref] # optional, on trial: the API's program that reads the scenarios once
#                                                             # a day (vigie-api, sidecars/scenario_share); "scenarios off" takes it away
#
# VIGIE_ADMIN_USER is the provider's admin account (default "debian"), VIGIE_SSH_KEY the private key to use.
# Images are tagged with the commit and with :current; the previous one stays for a rollback.
set -euo pipefail

component=${1:?"setup, files, secrets, firms-key, admin-token, vapid-public, vapid-private, fcm-key, api, web, caddy, db, basemap or scenarios"}
ref=${2:-origin/main}
host=${VIGIE_HOST:?"set VIGIE_HOST to the server's address"}
server=vigie@$host
ssh_opts=(-o BatchMode=yes -o ServerAliveInterval=30 -o StrictHostKeyChecking=accept-new)
[ -n "${VIGIE_SSH_KEY:-}" ] && ssh_opts+=(-i "$VIGIE_SSH_KEY")
here=$(cd "$(dirname "$0")" && pwd)
shared=$here/../deck

remote() { ssh "${ssh_opts[@]}" "$server" "$@"; }
copy() { scp -q "${ssh_opts[@]}" "$@"; }

# One change at a time on the server: two deploys at once build in the same folder, and the first one stops halfway
# (two "web" 14 s apart, 27/11/2026). mkdir is atomic, so the folder is the lock; its file says what holds it since
# when, and it goes when this script ends, on an error too. A deploy killed hard leaves it behind: once sure that none
# runs, remove ~/vigie/deploy.lock. Exit 3 when another deploy holds it. ssh never reads stdin here: a secret waits there.
lock=vigie/deploy.lock
take_lock() {
	local status=0
	remote "mkdir ~/$lock 2>/dev/null || exit 75; echo \"$component $ref, \$(date '+%F %T %Z')\" >~/$lock/holder" \
		</dev/null || status=$?
	if [ "$status" = 75 ]; then
		echo "another deploy is changing $host: $(remote "cat ~/$lock/holder" </dev/null 2>/dev/null || echo '?')" >&2
		echo "wait for it to end; if none runs any more, remove ~/$lock on the server" >&2
		exit 3
	fi
	[ "$status" = 0 ] || exit "$status"
	trap 'remote "rm -rf ~/$lock" </dev/null || true' EXIT
}

setup() {
	local admin=${VIGIE_ADMIN_USER:-debian}@$host
	ssh "${ssh_opts[@]}" "$admin" 'rm -rf /tmp/vigie-setup && mkdir -m 700 /tmp/vigie-setup'
	scp -q "${ssh_opts[@]}" "$here/setup.sh" "$here/nftables.conf" "$here/prune-journal.sh" "$admin:/tmp/vigie-setup/"
	local managed=0
	[ "${VIGIE_HOST_MANAGED:-0}" = 1 ] && managed=1
	ssh "${ssh_opts[@]}" "$admin" "sudo VIGIE_HOST_MANAGED=$managed bash /tmp/vigie-setup/setup.sh /tmp/vigie-setup; status=\$?; rm -rf /tmp/vigie-setup; exit \$status"
}

install_files() {
	# ~/vigie/basemap before caddy.container mounts it (deploy.sh basemap fills it).
	remote 'mkdir -p ~/.config/containers/systemd ~/.config/systemd/user ~/vigie/sites ~/vigie/basemap'
	copy "$shared/vigie.network" "$here/vigie-db.container" "$here/vigie-api.container" "$here/vigie-web.container" \
		"$here/caddy.container" "$server:.config/containers/systemd/"
	copy "$here/vigie-backup.service" "$here/vigie-backup.timer" "$server:.config/systemd/user/"
	copy "$shared/api-healthcheck.py" "$shared/web-healthcheck.mjs" "$here/backup.sh" "$here/export-oracle.sh" \
		"$here/Caddyfile" "$here/public.caddy.example" "$here/web.env.example" "$here/api.env.example" \
		"$here/caddy.env.example" "$server:vigie/"
	# Machine-specific files (web.env, api.env, caddy.env, sites/public.caddy) are created once and then left alone.
	remote 'cd ~/vigie && chmod 644 api-healthcheck.py web-healthcheck.mjs Caddyfile && chmod 755 backup.sh export-oracle.sh \
		&& { [ -f web.env ] || cp web.env.example web.env; } \
		&& { [ -f api.env ] || cp api.env.example api.env; } \
		&& { [ -f caddy.env ] || cp caddy.env.example caddy.env; } \
		&& systemctl --user daemon-reload \
		&& systemctl --user enable -q --now vigie-backup.timer \
		&& systemctl --user try-restart caddy.service'
	echo "files installed"
}

# The database password is made on the server and never leaves it. It is set once: the volume keeps the first one.
secrets() {
	remote 'if podman secret exists vigie_db_password; then echo "database secrets already there"; else
		pw=$(head -c 24 /dev/urandom | od -An -tx1 | tr -d " \n")
		printf %s "$pw" | podman secret create vigie_db_password - >/dev/null
		printf %s "postgres://vigie:$pw@vigie-db:5432/vigie" | podman secret create --replace vigie_database_url - >/dev/null
		echo "database secrets created"; fi'
}

# A secret, read on stdin (never on the command line), then the service that uses it restarts if it runs.
secret() {
	local name=$1 service=$2 value
	value=$(tr -d '\r\n')
	if [ -z "$value" ]; then
		echo "nothing on stdin" >&2
		exit 2
	fi
	printf %s "$value" | remote "podman secret create --replace $name - >/dev/null \
		&& systemctl --user try-restart $service.service && echo '$name stored'"
}

# The Firebase service account that sends the Android app's notifications (its JSON key), read on stdin. Optional, so
# vigie-web.container does not name it: a drop-in made here mounts the secret as a file and points
# VIGIE_FCM_SERVICE_ACCOUNT at it. The line breaks of the file go (the JSON stays the same: its key keeps its \n).
fcm_key() {
	local value
	value=$(tr -d '\r\n')
	if [ -z "$value" ]; then
		echo "nothing on stdin" >&2
		exit 2
	fi
	printf %s "$value" | remote 'set -e
		podman secret create --replace vigie_fcm_service_account - >/dev/null
		mkdir -p ~/.config/containers/systemd/vigie-web.container.d
		printf "%s\n" "# Made by deploy.sh fcm-key: the Firebase service account, mounted as a file." "[Container]" \
			"Secret=vigie_fcm_service_account,type=mount,target=/run/secrets/vigie_fcm_service_account" \
			"Environment=VIGIE_FCM_SERVICE_ACCOUNT=/run/secrets/vigie_fcm_service_account" \
			>~/.config/containers/systemd/vigie-web.container.d/fcm.conf
		systemctl --user daemon-reload
		systemctl --user try-restart vigie-web.service
		echo "vigie_fcm_service_account stored"'
}

# Vigie's base map (scripts/build-basemap.mjs, docs/basemap.md): the folder of one planet, <out>/<date>, goes to
# ~/vigie/basemap/<date>, which Caddy serves at /data/basemap/<date>/; then the site's maps read it (VIGIE_BASEMAP, set by
# a drop-in as fcm-key does). The folder arrives under another name and is renamed once whole: a visitor never sees half a
# planet. A date already there is refused (its files are served as never changing). The three latest planets stay (a page
# opened before the change still names the previous one); older ones go. "off": the drop-in goes, the maps read
# OpenFreeMap's tiles again; the folders stay.
basemap() {
	local dropin=.config/containers/systemd/vigie-web.container.d/basemap.conf
	if [ "$ref" = off ]; then
		remote "rm -f ~/$dropin && systemctl --user daemon-reload && systemctl --user try-restart vigie-web.service \
			&& echo 'the maps read OpenFreeMap again'" </dev/null
		return
	fi
	local dir=${ref%/} date
	date=$(basename "$dir")
	if ! [[ $date =~ ^[0-9]{8}$ ]] || [ ! -f "$dir/manifest.json" ]; then
		echo "basemap: give the folder <out>/<date> that scripts/build-basemap.mjs made (or \"off\")" >&2
		exit 2
	fi
	remote "set -e; mkdir -p ~/vigie/basemap; cd ~/vigie/basemap
		if [ -e $date ]; then echo '$date is already on the server: a planet is sent once' >&2; exit 4; fi
		rm -rf .incoming && mkdir .incoming" </dev/null
	# The tiles and fonts are compressed already: a plain tar.
	tar -C "$dir" -cf - . | remote 'tar -C ~/vigie/basemap/.incoming -xf -'
	remote "set -e; cd ~/vigie/basemap && chmod -R a+rX .incoming && mv .incoming $date
		ls -d [0-9]*[0-9] | sort | head -n -3 | xargs -r rm -rf
		mkdir -p ~/.config/containers/systemd/vigie-web.container.d
		printf '%s\n' '# Made by deploy.sh basemap: the folder of the base map the site reads.' '[Container]' \
			'Environment=VIGIE_BASEMAP=/data/basemap/$date' >~/$dropin
		systemctl --user daemon-reload && systemctl --user restart vigie-web.service
		du -sh $date && echo 'planets kept:' && ls -d [0-9]*[0-9]" </dev/null
}

# The scenarios behind an icon (vigie-api, ADR 0151): the image of the program beside the API, its unit and its timer, a first
# read, then the API is told where the file is by a drop-in, as basemap does for the site. The API restarts only once the first
# read is there. "off": the drop-in, the timer and the unit go, the API says nothing of it any more; the volume stays.
scenarios() {
	local dropin=.config/containers/systemd/vigie-api.container.d/scenarios.conf
	if [ "$ref" = off ]; then
		remote "rm -f ~/$dropin; systemctl --user disable -q --now vigie-scenarios.timer || true
			rm -f ~/.config/systemd/user/vigie-scenarios.timer ~/.config/containers/systemd/vigie-scenarios.container
			systemctl --user daemon-reload && systemctl --user try-restart vigie-api.service && echo 'the scenarios are off'" </dev/null
		return
	fi
	local repo=${VIGIE_API_REPO:-$(cd "$here/../../../vigie_api" && pwd)} sha tmp
	git -C "$repo" fetch -q origin
	sha=$(git -C "$repo" rev-parse --short=7 "$ref")
	tmp=$(mktemp -d)
	git -C "$repo" archive --format=tar.gz -o "$tmp/src.tar.gz" "$ref:sidecars/scenario_share"
	remote 'rm -rf ~/vigie/build/vigie-scenarios && mkdir -p ~/vigie/build/vigie-scenarios ~/.config/containers/systemd ~/.config/systemd/user'
	copy "$tmp/src.tar.gz" "$server:vigie/build/vigie-scenarios.tar.gz"
	rm -rf "$tmp"
	copy "$here/vigie-scenarios.container" "$server:.config/containers/systemd/"
	copy "$here/vigie-scenarios.timer" "$server:.config/systemd/user/"
	remote "set -e; cd ~/vigie/build/vigie-scenarios && tar -xzf ../vigie-scenarios.tar.gz
		podman build -q --label org.opencontainers.image.revision=$sha -t localhost/vigie-scenarios:$sha -f Dockerfile .
		podman tag localhost/vigie-scenarios:$sha localhost/vigie-scenarios:current
		systemctl --user daemon-reload
		systemctl --user enable -q --now vigie-scenarios.timer
		systemctl --user start vigie-scenarios.service
		if ! podman run --rm --network none -v vigie-scenarios:/out:ro localhost/vigie-scenarios:current test -s /out/scenario-share.npz; then
			echo 'no file yet: the API is left as it was; run this again once the run of the day is published (7:15 UTC)' >&2
			exit 5
		fi
		if [ ! -f ~/$dropin ]; then
			mkdir -p ~/.config/containers/systemd/vigie-api.container.d
			printf '%s\n' '# Made by deploy.sh scenarios: the file of the scenarios, read only.' '[Container]' \
				'Volume=vigie-scenarios:/scenarios:ro' \
				'Environment=VIGIE_ICON_CERTAINTY_FILE=/scenarios/scenario-share.npz' >~/$dropin
			systemctl --user daemon-reload && systemctl --user try-restart vigie-api.service
		fi
		journalctl --user -u vigie-scenarios.service -n 3 --no-pager -o cat" </dev/null
	echo "vigie-scenarios now runs $sha"
}

build() {
	local repo=$1 image=$2 file=$3 service=${4:-$2}
	git -C "$repo" fetch -q origin
	local sha
	sha=$(git -C "$repo" rev-parse --short=7 "$ref")
	local tmp
	tmp=$(mktemp -d)
	git -C "$repo" archive --format=tar.gz -o "$tmp/src.tar.gz" "$ref"
	remote "rm -rf ~/vigie/build/$image && mkdir -p ~/vigie/build/$image"
	copy "$tmp/src.tar.gz" "$server:vigie/build/$image.tar.gz"
	rm -rf "$tmp"
	remote "set -e; cd ~/vigie/build/$image && tar -xzf ../$image.tar.gz \
		&& podman build -q --label org.opencontainers.image.revision=$sha -t localhost/$image:$sha -f $file . \
		&& podman tag localhost/$image:$sha localhost/$image:current \
		&& podman image prune -f >/dev/null \
		&& systemctl --user restart $service.service \
		&& sleep 10 && podman ps --filter name=$image --format '{{.Names}} {{.Image}} {{.Status}}'"
	echo "$image now runs $sha"
}

# Not for setup: it runs as the admin account, before the user "vigie" exists.
case $component in
files | secrets | firms-key | admin-token | vapid-public | vapid-private | fcm-key | api | web | caddy | db | basemap | scenarios) take_lock ;;
esac

case $component in
setup) setup ;;
files) install_files ;;
secrets) secrets ;;
firms-key) secret vigie_firms_map_key vigie-api ;;
admin-token) secret vigie_admin_token vigie-api ;;
vapid-public) secret vigie_vapid_public_key vigie-web ;;
vapid-private) secret vigie_vapid_private_key vigie-web ;;
fcm-key) fcm_key ;;
web) build "$(cd "$here/../.." && pwd)" vigie-web Containerfile ;;
api) build "${VIGIE_API_REPO:-$(cd "$here/../../../vigie_api" && pwd)}" vigie-api Dockerfile ;;
# Before the first "files" that needs it: the Caddyfile uses the module, caddy.container this image.
caddy) build "$(cd "$here/../.." && pwd)" vigie-caddy deploy/vps/caddy/Containerfile caddy ;;
# After "files" (the unit) and "secrets" (its password, read when the volume is made): the build then starts it.
db) build "$(cd "$here/../.." && pwd)" vigie-db deploy/vps/db/Containerfile ;;
# After a "files" that mounts ~/vigie/basemap in Caddy.
basemap) basemap ;;
# After an "api" that knows the setting (vigie-api, ADR 0151).
scenarios) scenarios ;;
*)
	echo "unknown component: $component (setup, files, secrets, firms-key, admin-token, vapid-public, vapid-private, fcm-key, api, web, caddy, db, basemap or scenarios)" >&2
	exit 2
	;;
esac
