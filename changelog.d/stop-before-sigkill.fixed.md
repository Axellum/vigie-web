- The site also stops by itself when a request or a call to the API is still under way at a restart: adapter-node let a
  request run 30 s after SIGTERM and Podman killed the container after 10 s, and a call to the API still waiting (up to 90 s)
  kept the process alive after that. The rented server now gives the requests 5 s (`SHUTDOWN_TIMEOUT`) and Podman 15 s
  (`StopTimeout`), and once its database pool is closed the site exits, whatever still waits.
