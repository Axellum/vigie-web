- The alerts Vigie computes (rain soon, gusts and hail, aurora, good slot, fresh snow) are written in the database before they
  leave, as the official warnings are: a database restarted at that moment no longer has them sent twice. A site that is
  stopped, or whose database stays away for minutes, also writes what has just left before it sends anything else. After a
  long absence, what expired or was cancelled meanwhile does not leave, and an alert of rain, gusts or hail that leaves late
  says the time instead of "in 14 min" or "now".
