- **Server**: on a host that is already managed (`VIGIE_HOST_MANAGED=1`), `setup.sh` now deletes every day the journal
  files of the user `vigie`, the logs of the containers, once last written more than 14 days ago (`prune-journal.sh`);
  the rest of the host's journal keeps its history. Each file holds a day (`MaxFileSec=1day`), and journald may keep up
  to 1000 files (`SystemMaxFiles`), so that more files do not delete the host's history sooner.
