- A page downloads the texts of its own language only: the French and English dictionaries are two files, and a page
  preloads the one of its language with its code and starts once it is ready (on the home map, 14 kB brotli of script
  less in French, 17 kB in English). The server still holds both, for the television screens and the notifications;
  changing the language in the settings of an account fetches the other one without reloading the page; both are kept
  by the service worker for a visit without a network.
