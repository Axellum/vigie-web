- **Server**: on a host that is already managed (`VIGIE_HOST_MANAGED=1`), `setup.sh` now keeps the journal 14 days at most
  too, as on a server of its own: the journal holds the logs of the containers. Its size stays the host's call there.
