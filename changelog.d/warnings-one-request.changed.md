- The map asks for the official warnings of all the countries in view in one request (`/data/warnings.json?cc=…`) instead
  of one per country, and the page of a place reuses a country the map has just read. Opening Europe made 40 requests for
  them, France 17. What is drawn and said is the same; a country the source cannot give is still said so, and the others
  are shown. The page of one country keeps its own address.
