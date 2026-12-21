- An API slow or restarting no longer breaks the site: a body cut in the middle is read as an API that does not
  answer (the home page answered 500), a page shows its copy at once while the API is read again behind it (a copy
  read less than twice its lifetime ago; never for the alerts), a visitor with no copy waits 15 s at most, and the
  message of a refused request names the operation, not the request and its positions.
