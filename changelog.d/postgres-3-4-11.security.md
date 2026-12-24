- The PostgreSQL driver goes from 3.4.9 to 3.4.11, which no longer takes an object made from a visitor's JSON for a piece of
  SQL. Where this matters, the site gives the driver only lists it makes itself: it did not look exposed.
