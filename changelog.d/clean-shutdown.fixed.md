- The site stops by itself when its container is restarted: on SIGTERM its loops of alerts stop and its pool of database
  connections closes (the queries under way get 5 s), where the open connections kept it alive until Podman killed it
  after 10 s, at every deploy.
