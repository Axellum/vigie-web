# The real places drawn on the pages of the beaches and of the ski areas

One file per place, gzip-compressed: a 32-bit length, a header in JSON, then the place itself. `Panorama.kt` (`ui/scene/place/`) reads them. They are the very files of the site (`src/lib/scene/place/views/`), which `PlaceReferenceTest` checks. Each holds what is seen from one point in the air, 38 to 210 m above the ground: the lines of the ridges, and for each cell of the ground its altitude, its distance, the light and the shadows it gets from two sides, and what covers it; then the walls and the roofs of the buildings, the lifts, the trees and the line of the shore, all as they fall on the drawing. The heights are the real ones. Nothing in the files gives back the maps they come from.

| What                                        | Source                                          | Licence                      |
| ------------------------------------------- | ----------------------------------------------- | ---------------------------- |
| Relief, shore                               | IGN, RGE ALTI®                                  | Licence Ouverte 2.0 (Etalab) |
| Sand, rock, water, ice, meadow and wood     | IGN, CoSIA                                      | Licence Ouverte 2.0 (Etalab) |
| Buildings and their height, lifts           | IGN, BD TOPO®                                   | Licence Ouverte 2.0 (Etalab) |
| Where the trees stand and how tall they are | IGN, LiDAR HD (height of what is on the ground) | Licence Ouverte 2.0 (Etalab) |

Read in December 2026 from the IGN's Géoplateforme (`data.geopf.fr`). No photograph was used, nor OpenStreetMap.

What is not as on the map: where the IGN gives no measured trees, they are placed at random in the woods of CoSIA. The IGN's relief stops a little beyond the border: a far mountain of Spain, Italy or Switzerland may be missing. The roofs are simplified, a building too small to be seen is left out. The level of the sea is one chosen for each beach, up to 3 m above the zero of the maps; it does not follow the tide, and the waves are not to scale. The place of the boats, of the land yachts and of the parasols is by chance.

The lighthouses, the bell tower of Collioure, the needle and the arch of Étretat stand at their place and are drawn by the code, as are the pier of Arcachon, the boats, the parasols, the skiers, the shape of the trees, the windows and every colour (`Styles.kt`): they come from no map and no photograph.

Some of the views stand for a whole coast, a whole range or a sort of place, on the pages of the places nobody drew: `sand` (the west of the Cotentin), `cliff` (the Pays de Caux), `cove` (the calanques), `town` (the mouth of the Gironde), `azur`, `basque`, `bretagne`, `charente`, `corse`, `fleurie`, `granit`, `landes`, `languedoc`, `opale`, `reunion`, `tropical` (Guadeloupe); `high`, `forest` and `gentle` (the northern Alps), `auvergne`, `jura`, `needles` (the mountains of Corsica), `pyrenees`, `south` (the southern Alps), `vosges`. The page then says that it is another place, but on those of the places the views were taken at.
