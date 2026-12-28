- SvelteKit goes from 3.2.0 to 3.5.3 and its server adapter from 6.0.1 to 6.0.7. They fix ten published faults, none known to
  reach this site, and an unexpected error in a request now answers 500 instead of stopping the server. The server reads
  `ORIGIN` again: set, it must be the address visitors use.
