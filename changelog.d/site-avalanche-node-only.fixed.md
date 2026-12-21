- The site decides whether to ask the avalanche answer of a cell (`cell_regions`) on the node of the cell alone: it is asked
  wherever an edge of a massif or a micro-region comes within 0.0404° of the node (half the diagonal of a cell of 0.05°, and the
  tolerance), whichever side of it the place is on. It was asked only where the place and the node were in different regions,
  which told the API which side of the edge the place was on (ADR 0092 of vigie-api); two places of one cell now make the same
  avalanche requests.
