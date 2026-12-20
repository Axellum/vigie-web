- **Server**: on a host that is already managed (`VIGIE_HOST_MANAGED=1`), `setup.sh` now deletes every day the journal
  files of the user `vigie`, the logs of the containers, once last written more than 14 days ago (`prune-journal.sh`);
  the rest of the host's journal is left as it is.
