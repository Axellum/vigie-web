- SvelteKit goes from 3.2.0 to 3.5.3 and its server adapter from 6.0.1 to 6.0.7, which fix faults that could stop the site or
  slow it down (GHSA-ggm8-cv6q-2c35, GHSA-h6r2-rmf2-rm62, GHSA-x35v-76jc-m8f5 among others). The server reads `ORIGIN` again:
  set, it must be the address visitors use.
