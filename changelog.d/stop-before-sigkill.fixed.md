- The site also stops by itself when a request is still under way at a restart: adapter-node let it run 30 s after SIGTERM,
  and Podman killed the container after 10 s. The rented server now gives it 5 s (`SHUTDOWN_TIMEOUT`) and Podman 15 s
  (`StopTimeout`), more than the 5 s of the requests and the 5 s of the database pool together.
