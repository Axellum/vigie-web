# The places seen from the air

One file per place, made for the app and read by `Panorama.kt` (`ui/scene/place/`), as those of `../place/`: a 32-bit length, a header in JSON, then the place itself, gzip-compressed. Each holds what is seen from one point in the air: the ground, the buildings, the trees, the shore, and what was modelled by hand, as they fall on the drawing. Nothing in the files gives back the maps they come from.

| What                                        | Source                                          | Licence                      |
| ------------------------------------------- | ----------------------------------------------- | ---------------------------- |
| Relief, shore                               | IGN, RGE ALTI®                                  | Licence Ouverte 2.0 (Etalab) |
| Sand, rock, water, meadow and wood          | IGN, CoSIA                                      | Licence Ouverte 2.0 (Etalab) |
| Buildings and their height                  | IGN, BD TOPO®                                   | Licence Ouverte 2.0 (Etalab) |
| Where the trees stand and how tall they are | IGN, LiDAR HD (height of what is on the ground) | Licence Ouverte 2.0 (Etalab) |

Read in December 2026 from the IGN's Géoplateforme (`data.geopf.fr`).

What is not as on the map: the houses round the old harbour of Honfleur, its Lieutenance, its quays and its boats, the ramparts and the great rock of Bonifacio, the palace of Versailles and its gardens were modelled by hand, at their place and about their size: they are drawings, not surveys. The colours, the windows, the people, the tables, the lamps, the boats on their way, the fountains and the birds are made up. The water follows no tide. One face of the cliff of Bonifacio is given more light than it would have, which left a dark streak down the middle of it.
