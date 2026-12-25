- The server adapter of the site (`@sveltejs/adapter-node`) goes from 6.0.0 to 6.0.1, which fixes a crash on some streamed
  answers (GHSA-rqw3-x7hx-mm3p). The site sends no such answer: it did not look exposed.
