# The mountains drawn with their runs

- `<area>.bin`: the whole mountain, and `<area>-<side>.bin`: its sides, from the same eye, closer and in more detail. Same form and same sources as the files of [`../place/`](../place/NOTICE.md): IGN (RGE ALTI®, CoSIA, BD TOPO®, LiDAR HD), Licence Ouverte 2.0 (Etalab). They hold nothing of OpenStreetMap.
- `<area>.json`: the runs, where they fall on that drawing, their names, difficulty, length, heights and slope, the way they face, how much the land shelters them from the wind and how high it stands around them. The lines, the names and the difficulty are from OpenStreetMap, © OpenStreetMap contributors; this file is a database derived from it, under the [Open Database License (ODbL) 1.0](https://opendatacommons.org/licenses/odbl/1-0/). `osm_data_utc` is the day of the data. The heights, the shelter and the horizons are worked out from IGN's RGE ALTI® (Licence Ouverte 2.0).

The two are kept in separate files on purpose: the licence of the one does not reach the other.

A run is all the stretches of one name and one difficulty less than 500 m apart; the stretches without a name are drawn as links. The heights along a run follow its stretches one after the other, down the longest drop they make together, from where one touches the next, or over a gap of no more than 300 m (250 m at Cauterets); at La Clusaz, they are those of its longest stretch. In two tunnels, « Le Tunnel » at La Plagne and « Tunnel des Grandes Rousses » at Alpe d'Huez, they go straight from one mouth to the other.

Where OpenStreetMap writes the name of one run in two ways, the file keeps one: at Cauterets, « Malh Blanc », « Combe du Barbat », « Crêtes » and « Espace Snowpark ». Two stretches there without a difficulty, 94 m of « Dryade » and 141 m of « Orchis », have that of the rest of their run.
