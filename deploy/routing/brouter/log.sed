# What BRouter prints, line by line, before it reaches the log of the container (start.sh). BRouter has no setting for it.
# Kept: the time, the duration, the profile, the kind of a fault and where it is in the code. Left out: the stops of the
# route, the address of who asks, and any other number that could be a position.

# A request: « <time> new ip=/192.0.2.4 ms=812 -> GET /brouter?lonlats=...&profile=fastbike&... HTTP/1.1 ».
/ ms=[0-9]+ -> /{
	s/ ip=.* ms=([0-9]+ -> )/ ms=\1/
	/[?&]profile=[A-Za-z_-]+/!s/ -> .*$/ -> no profile/
	s/ -> .*[?&]profile=([A-Za-z_-]+).*$/ -> profile=\1/
	b
}

# Two requests too many, and the version at the start: numbers, but no position.
/ contention! ms [a-z]+ [0-9]+$/b
/^BRouter [0-9.]+$/b

# A fault: its kind only, for its words may quote the request.
s/^(RouteServer got exception[^:]*: |Caused by: |[[:space:]]*Suppressed: )([A-Za-z0-9_.$]+).*$/\1\2/
s/^([A-Za-z0-9_$]+(\.[A-Za-z0-9_$]+)+): .*$/\1/

# Anything else: no decimal number, and no long one (BRouter counts in millionths of a degree).
s/-?[0-9]+(\.|%2[Ee])[0-9]+/*/g
s/-?[0-9]{6,}/*/g
