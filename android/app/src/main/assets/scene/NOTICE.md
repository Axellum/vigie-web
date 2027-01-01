# The places drawn in the app

The site's files, copied as they are, but for `aerial/`, `runs/` and `towns.bin`, which the site does not have. A test keeps the copies equal to them.

- `place/`: the real places, copied from `src/lib/scene/place/views/`. Their sources and their licence are in `place/NOTICE.md`.
- `aerial/`: three places seen from the air, made for the app. Their sources and their licence are in `aerial/NOTICE.md`.
- `runs/`: the mountains drawn with their ski runs, in the app alone for now. Their sources and their two licences are in `runs/NOTICE.md`.
- `towns.bin`: where the towns of France and those just over its border are, and how many people live there, from [GeoNames](https://www.geonames.org/) ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)), rounded and shortened by `android/tools/town_list_asset.py` from the site's `data/places.tsv.gz`. It only tells a city, a village and the countryside apart; the drawings of those three are made up and come from no source.
