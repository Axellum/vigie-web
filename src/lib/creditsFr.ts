// The French text of the credits whose words are Vigie's own (`wording` "ours" in the API's `app/attribution.py`), keyed by
// the API's English text. The credits whose words the provider prescribes, or names, stay as the API gives them, in their
// own language. A credit the API changes and this table does not know yet is shown in English: refresh the table then.
export const CREDITS_FR: Record<string, string> = {
	// asnr_nuclear_notices
	"Source: ASNR, Autorité de sûreté nucléaire et de radioprotection (https://reglementation-controle.asnr.fr, Licence Ouverte 2.0), notices of incidents in the nuclear installations (avis d'incidents), titles and texts as published, dated as in the answer (published_utc); the site a notice names and its INES level are read by Vigie from the words (derived), and the positions of the sites come from EDF's open data (Licence Ouverte 2.0) and from Wikidata (CC0)":
		'Source : ASNR, Autorité de sûreté nucléaire et de radioprotection (https://reglementation-controle.asnr.fr, Licence Ouverte 2.0), avis d’incidents dans les installations nucléaires, titres et textes tels que publiés, à la date indiquée ; le site nommé par un avis et son niveau INES sont lus par Vigie dans le texte (déduits), et les positions des sites viennent des données ouvertes d’EDF (Licence Ouverte 2.0) et de Wikidata (CC0)',
	// atmo_pollen
	"Source des données : Atmo France/AASQA (Associations agréées de surveillance de la qualité de l'air); indice pollen of Atmo Data (https://www.data.gouv.fr/datasets/indice-pollen), ODbL; the commune of a position is found by Vigie; a modelled index, not a count":
		"Source des données : Atmo France/AASQA (Associations agréées de surveillance de la qualité de l'air) ; indice pollen d’Atmo Data (https://www.data.gouv.fr/datasets/indice-pollen), ODbL ; la commune d’une position est trouvée par Vigie ; un indice modélisé, pas un comptage",
	// candhis_stations
	'Source: Candhis, Cerema (Licence Ouverte 2.0), list of the stations of 2024-12-03; the distances to the surf spots are calculated by Vigie':
		'Source : Candhis, Cerema (Licence Ouverte 2.0), liste des stations du 03/12/2024 ; les distances aux spots de surf sont calculées par Vigie',
	// candhis_tr
	'Source: Candhis, Cerema (Licence Ouverte 2.0), latest real-time record of the buoy, dated as in the answer (measured_at, UTC); the choice of the buoy, its distance and its age are calculated by Vigie':
		'Source : Candhis, Cerema (Licence Ouverte 2.0), dernier relevé en temps réel de la bouée, à l’heure indiquée ; le choix de la bouée, sa distance et l’âge du relevé sont calculés par Vigie',
	// coops_sea_level
	'Source: NOAA National Ocean Service, Center for Operational Oceanographic Products and Services (CO-OPS), preliminary sea level measured by the active tide gauges of the United States against mean sea level (https://tidesandcurrents.noaa.gov, public domain), latest 6-minute values; the age of each measure is calculated by Vigie':
		'Source : NOAA National Ocean Service, Center for Operational Oceanographic Products and Services (CO-OPS), niveau de la mer provisoire mesuré par les marégraphes en service des États-Unis, par rapport au niveau moyen de la mer (https://tidesandcurrents.noaa.gov, domaine public), dernières valeurs à 6 minutes ; l’âge de chaque mesure est calculé par Vigie',
	// coops_tides
	"Source: NOAA National Ocean Service, Center for Operational Oceanographic Products and Services (CO-OPS), tide prediction at its harmonic station and its high and low waters, against mean sea level (https://tidesandcurrents.noaa.gov, public domain); the ranges, the tide now and any height between two of CO-OPS' are calculated by Vigie":
		'Source : NOAA National Ocean Service, Center for Operational Oceanographic Products and Services (CO-OPS), prédiction de la marée à sa station harmonique et ses pleines et basses mers, par rapport au niveau moyen de la mer (https://tidesandcurrents.noaa.gov, domaine public) ; les marnages, la marée du moment et toute hauteur entre deux de celles de CO-OPS sont calculés par Vigie',
	// dmi_sea_level
	'Source: DMI, sea level measured by the tide gauges of Denmark against DVR90 (https://opendataapi.dmi.dk, CC BY 4.0), latest 10-minute values, converted from centimetres to metres by Vigie; the age of each measure is calculated by Vigie':
		'Source : DMI, niveau de la mer mesuré par les marégraphes du Danemark par rapport au DVR90 (https://opendataapi.dmi.dk, CC BY 4.0), dernières valeurs à 10 minutes, converties de centimètres en mètres par Vigie ; l’âge de chaque mesure est calculé par Vigie',
	// dmi_stations
	'Source: DMI, observations of the weather stations of Denmark, Greenland and the Faroe Islands (https://opendataapi.dmi.dk, CC BY 4.0), latest 10-minute values; the age of each observation is calculated by Vigie':
		'Source : DMI, observations des stations météorologiques du Danemark, du Groenland et des îles Féroé (https://opendataapi.dmi.dk, CC BY 4.0), dernières valeurs à 10 minutes ; l’âge de chaque observation est calculé par Vigie',
	// dwd_stations
	'Source: Deutscher Wetterdienst, reports of the German weather stations (opendata.dwd.de, CC BY 4.0), latest 10-minute wind; the age of each observation is calculated by Vigie':
		'Source : Deutscher Wetterdienst, relevés des stations météorologiques allemandes (opendata.dwd.de, CC BY 4.0), dernier vent à 10 minutes ; l’âge de chaque observation est calculé par Vigie',
	// ecmwf_ens
	'Cloud odds: ECMWF IFS ensemble forecast (CC BY 4.0), counted by Vigie':
		'Probabilités de nuages : prévision d’ensemble ECMWF IFS (CC BY 4.0), comptées par Vigie',
	// ecmwf_opendata
	'Forecast: ECMWF IFS open data (CC BY 4.0). Unofficial pre-alert computed by Vigie, not an official warning':
		'Prévision : données ouvertes ECMWF IFS (CC BY 4.0). Pré-alerte non officielle calculée par Vigie, pas une vigilance officielle',
	// eot20
	'Tides computed by Vigie from the EOT20 ocean tide model (Hart-Davis et al. 2021, DGFI-TUM, SEANOE, https://doi.org/10.17882/79489), CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/); constants kept near the coasts and rounded by Vigie. Not for navigation':
		'Marées calculées par Vigie avec le modèle de marée océanique EOT20 (Hart-Davis et al. 2021, DGFI-TUM, SEANOE, https://doi.org/10.17882/79489), CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/) ; constantes gardées près des côtes et arrondies par Vigie. Pas pour la navigation',
	// era5
	'Clouds of past years: ERA5 reanalysis, generated using Copernicus Climate Change Service information 2026, counted by Vigie':
		'Nuages des années passées : réanalyse ERA5, « Generated using Copernicus Climate Change Service information 2026 », comptés par Vigie',
	// eumetnet_opera_radar
	"Source: EUMETNET OPERA, composite radar européen (https://eumetnet.github.io/openradardata-documentation/, CC BY 4.0), read through MeteoGate's Open Radar Data API and drawn as tiles by a vigie-meteo gateway: its maximum reflectivity is turned into rain by Vigie (Marshall-Palmer), the intensity classes and their colours are ours":
		'Source : EUMETNET OPERA, composite radar européen (https://eumetnet.github.io/openradardata-documentation/, CC BY 4.0), lu par l’Open Radar Data API de MeteoGate et dessiné en tuiles par une passerelle vigie-meteo : sa réflectivité maximale est convertie en pluie par Vigie (Marshall-Palmer), les classes d’intensité et leurs couleurs sont celles de Vigie',
	// euregio_avalanche
	'Source: Avalanche.report — Avalanche Warning Service Tirol, Südtirol, Trentino (https://avalanche.report). CC BY 4.0 DEED':
		'Source : Avalanche.report — services d’alerte avalanche du Tyrol, du Tyrol du Sud et du Trentin (https://avalanche.report). CC BY 4.0 DEED',
	// fmi_sea_level
	'Source: Finnish Meteorological Institute, sea level measured by the tide gauges of Finland against the theoretical mean water (https://opendata.fmi.fi, CC BY 4.0), converted from millimetres to metres by Vigie; the age of each measure is calculated by Vigie':
		'Source : Finnish Meteorological Institute, niveau de la mer mesuré par les marégraphes de Finlande par rapport au niveau moyen théorique (https://opendata.fmi.fi, CC BY 4.0), converti de millimètres en mètres par Vigie ; l’âge de chaque mesure est calculé par Vigie',
	// fmi_stations
	'Source: Finnish Meteorological Institute, observations of the weather stations of Finland (https://opendata.fmi.fi, CC BY 4.0), latest 10-minute values; the age of each observation is calculated by Vigie':
		'Source : Finnish Meteorological Institute, observations des stations météorologiques de Finlande (https://opendata.fmi.fi, CC BY 4.0), dernières valeurs à 10 minutes ; l’âge de chaque observation est calculé par Vigie',
	// gaspar_catnat
	'Source: Arrêtés de catastrophe naturelle par commune (TACCT / GASPAR extraction, 2026-07-20, Licence Ouverte 2.0); commune centroids from API Découpage Administratif (DINUM/Etalab, Licence Ouverte 2.0)':
		'Source : Arrêtés de catastrophe naturelle par commune (TACCT / extraction GASPAR du 20/07/2026, Licence Ouverte 2.0) ; centres des communes d’après l’API Découpage Administratif (DINUM/Etalab, Licence Ouverte 2.0)',
	// gdacs
	'Global Disaster Alert and Coordination System, GDACS (https://www.gdacs.org). GDACS alerts are automatic and do not replace official warnings':
		'Global Disaster Alert and Coordination System, GDACS (https://www.gdacs.org). Les alertes du GDACS sont automatiques et ne remplacent pas les vigilances officielles',
	// geo_communes
	'Communes: API Découpage Administratif (geo.api.gouv.fr), Licence Ouverte 2.0, read on 2026-12-26':
		'Communes : API Découpage Administratif (geo.api.gouv.fr), Licence Ouverte 2.0, lue le 26/12/2026',
	// georisques
	'Source: Géorisques (https://www.georisques.gouv.fr, BRGM for the State, Licence Ouverte 2.0), report of the risks of the position, radon potential, seismic zoning, exposure to the clays and classified installations, as read on the date of the answer; the Seveso counts and distances are calculated by Vigie':
		'Source : Géorisques (https://www.georisques.gouv.fr, BRGM pour l’État, Licence Ouverte 2.0), rapport des risques de la position, potentiel radon, zonage sismique, exposition aux argiles et installations classées, tels que lus à la date de la réponse ; les nombres et les distances des sites Seveso sont calculés par Vigie',
	// geosphere_tawes
	'Source: GeoSphere Austria, automatic weather stations TAWES (https://data.hub.geosphere.at, CC BY 4.0), latest 10-minute values; the age of each observation is calculated by Vigie':
		'Source : GeoSphere Austria, stations météorologiques automatiques TAWES (https://data.hub.geosphere.at, CC BY 4.0), dernières valeurs à 10 minutes ; l’âge de chaque observation est calculé par Vigie',
	// geosphere_warnings
	"Source: GeoSphere Austria, weather warnings (https://warnungen.zamg.at, dataset warnungen v1 of https://data.hub.geosphere.at), licensed under Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/); municipality outlines by GeoSphere from Statistik Austria (data.statistik.gv.at). Converted to WGS 84 by Vigie; the common level and phenomenon beside each warning are Vigie's":
		'Source : GeoSphere Austria, vigilances météo (https://warnungen.zamg.at, jeu de données warnungen v1 de https://data.hub.geosphere.at), sous licence Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/) ; contours des communes par GeoSphere d’après Statistik Austria (data.statistik.gv.at). Convertis en WGS 84 par Vigie ; le niveau et le phénomène communs à côté de chaque vigilance sont ceux de Vigie',
	// gip_littoral_plages
	'Beaches of Nouvelle-Aquitaine: GIP Littoral, "Plages de Nouvelle-Aquitaine" (PIGMA / data.gouv.fr, read on 2026-11-15), Licence Ouverte 2.0':
		'Plages de Nouvelle-Aquitaine : GIP Littoral, « Plages de Nouvelle-Aquitaine » (PIGMA / data.gouv.fr, lu le 15/11/2026), Licence Ouverte 2.0',
	// glofas
	'River discharge: Global Flood Awareness System (GloFAS)':
		'Débit des rivières : Global Flood Awareness System (GloFAS)',
	// health_cdc
	"Source: U.S. Centers for Disease Control and Prevention (CDC), Travel Health Notices, https://wwwnc.cdc.gov/travel/notices (title, level, date and link only, as published; the notices are on the CDC's website at no charge). Use of this material does not imply endorsement by the CDC, HHS or the U.S. Government; the countries a title names are matched by Vigie":
		'Source : Centers for Disease Control and Prevention des États-Unis (CDC), Travel Health Notices, https://wwwnc.cdc.gov/travel/notices (titre, niveau, date et lien seulement, tels que publiés ; les avis sont sur le site du CDC, sans frais). L’usage de ces contenus ne signifie pas que le CDC, le HHS ou le gouvernement des États-Unis les approuvent ; les pays que nomme un titre sont repérés par Vigie',
	// health_ecdc
	'Source: European Centre for Disease Prevention and Control (ECDC), https://www.ecdc.europa.eu. Licensed under CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/); the countries an item names are matched by Vigie':
		'Source : Centre européen de prévention et de contrôle des maladies (ECDC), https://www.ecdc.europa.eu. Sous licence CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/) ; les pays que nomme chaque article sont retrouvés par Vigie',
	// hubeau_hydrometry
	"Source: Hub'Eau, API Hydrométrie (https://hubeau.eaufrance.fr, OFB and BRGM, Licence Ouverte), raw heights and flows of the stations of the flood forecasting services (SCHAPI, PHyC), dated as in the answer (observed_utc); the trend and the month mean are calculated by Vigie":
		'Source : Hub’Eau, API Hydrométrie (https://hubeau.eaufrance.fr, OFB et BRGM, Licence Ouverte), hauteurs et débits bruts des stations des services de prévision des crues (SCHAPI, PHyC), à l’heure indiquée ; la tendance et la moyenne du mois sont calculées par Vigie',
	// hubeau_piezometry
	"Source: Hub'Eau, API Piézométrie (https://hubeau.eaufrance.fr, OFB and BRGM, ADES, Licence Ouverte), levels of the groundwater wells, dated as in the answer (observed_utc); the level of the season is calculated by Vigie":
		'Source : Hub’Eau, API Piézométrie (https://hubeau.eaufrance.fr, OFB et BRGM, ADES, Licence Ouverte), niveaux des nappes aux piézomètres, à la date indiquée ; le niveau de la saison est calculé par Vigie',
	// iers_eop
	"Delta-T: IERS Earth orientation data (finals2000A, USNO), extrapolated by Vigie beyond the IERS's predictions":
		'Delta T : données d’orientation de la Terre de l’IERS (finals2000A, USNO), extrapolées par Vigie au-delà des prévisions de l’IERS',
	// ign_bdtopo
	'Beaches, lifts and coastline: IGN, BD TOPO, read through the Géoplateforme (data.geopf.fr) on 2026-11-28, Licence Ouverte 2.0; whether a beach is by the sea, the lifts of each ski area and its lowest and highest points worked out by Vigie':
		'Plages, remontées mécaniques et trait de côte : IGN, BD TOPO, lue par la Géoplateforme (data.geopf.fr) le 28/11/2026, Licence Ouverte 2.0 ; Vigie établit si une plage est en bord de mer, les remontées de chaque domaine skiable et ses points le plus bas et le plus haut',
	// ign_rge_alti
	'Heights of the ground at the lift stations: IGN, RGE ALTI, read through the altimetry service of the Géoplateforme (data.geopf.fr) on 2026-11-29, Licence Ouverte 2.0; the lowest and highest points of each ski area worked out by Vigie':
		'Altitudes du sol aux gares des remontées : IGN, RGE ALTI, lues par le service d’altimétrie de la Géoplateforme (data.geopf.fr) le 29/11/2026, Licence Ouverte 2.0 ; les points le plus bas et le plus haut de chaque domaine skiable sont calculés par Vigie',
	// jtwc
	"Source: Joint Typhoon Warning Center, Pearl Harbor (https://www.metoc.navy.mil/jtwc/): a warning centre of the U.S. armed forces, not the WMO's regional centre for these basins. Levels computed by Vigie. Not endorsed by the U.S. Navy":
		'Source : Joint Typhoon Warning Center, Pearl Harbor (https://www.metoc.navy.mil/jtwc/) : un centre d’alerte des forces armées des États-Unis, pas le centre régional de l’OMM pour ces bassins. Niveaux calculés par Vigie. Non approuvé par l’U.S. Navy',
	// kartverket_sea_level
	'Source: the Norwegian Mapping Authority, Hydrographic Service (Kartverket), sea level measured by the permanent tide gauges of Norway and their predicted tide, against mean sea level (https://vannstand.kartverket.no, CC BY 4.0), latest 10-minute values, converted from centimetres to metres by Vigie; the age of each measure and the surge (the level minus the predicted tide) are calculated by Vigie':
		'Source : Service hydrographique de l’Autorité cartographique norvégienne (Kartverket), niveau de la mer mesuré par les marégraphes permanents de Norvège et leur marée prédite, par rapport au niveau moyen de la mer (https://vannstand.kartverket.no, CC BY 4.0), dernières valeurs à 10 minutes, converties de centimètres en mètres par Vigie ; l’âge de chaque mesure et la surcote (le niveau moins la marée prédite) sont calculés par Vigie',
	// kartverket_tides
	"Source: the Norwegian Mapping Authority, Hydrographic Service (Kartverket), tide prediction for the tidal zone of the point and its high and low waters, against mean sea level (https://vannstand.kartverket.no, CC BY 4.0), converted from centimetres to metres by Vigie; the ranges, the tide now and any height between two of Kartverket's are calculated by Vigie":
		'Source : l’Autorité cartographique de Norvège, service hydrographique (Kartverket), prédiction de la marée pour la zone de marée du point et ses pleines et basses mers, par rapport au niveau moyen de la mer (https://vannstand.kartverket.no, CC BY 4.0), convertie de centimètres en mètres par Vigie ; les marnages, la marée du moment et toute hauteur entre deux de celles de Kartverket sont calculés par Vigie',
	// knmi_stations
	'Source: KNMI, 10-minute in-situ meteorological observations of the stations of the Netherlands and the Caribbean Netherlands (https://dataplatform.knmi.nl, CC BY 4.0), latest values; the age of each observation is calculated by Vigie':
		'Source : KNMI, observations météorologiques in situ à 10 minutes des stations des Pays-Bas et des Pays-Bas caribéens (https://dataplatform.knmi.nl, CC BY 4.0), dernières valeurs ; l’âge de chaque observation est calculé par Vigie',
	// madininair_sargassum
	"Source : Madininair – Observatoire de la qualité de l'air en Martinique (https://www.madininair.fr), sargassum network bulletin (H2S, NH3), Licence Ouverte 2.0; the distance to the commune of each site and the English words of the levels are Vigie's":
		"Source : Madininair – Observatoire de la qualité de l'air en Martinique (https://www.madininair.fr), bulletin du réseau sargasses (H2S, NH3), Licence Ouverte 2.0 ; la distance à la commune de chaque site et les mots anglais des niveaux sont ceux de Vigie",
	// meteoalarm
	'Source: EUMETNET – MeteoAlarm (https://meteoalarm.org/en/live/), warnings of the national meteorological and hydrological services. Terms equivalent to CC BY 4.0 with additional requirements for redistributors':
		'Source : EUMETNET – MeteoAlarm (https://meteoalarm.org/en/live/), vigilances des services météorologiques et hydrologiques nationaux. Conditions équivalentes à la CC BY 4.0, avec des exigences en plus pour ceux qui les rediffusent',
	// meteofrance_bra
	"Source: Météo-France, bulletin d'estimation du risque d'avalanche (BRA, https://meteofrance.com/meteo-montagne). Licence Ouverte 2.0 (Etalab)":
		'Source : Météo-France, bulletin d’estimation du risque d’avalanche (BRA, https://meteofrance.com/meteo-montagne). Licence Ouverte 2.0 (Etalab)',
	// meteofrance_buoys
	'Source: Météo-France, observations des bouées (https://portail-api.meteofrance.fr/web/fr/api/DonneesPubliquesObservation), dated as in the answer (measured_at, UTC); the distance and the age are calculated by Vigie, the units converted by Vigie':
		'Source : Météo-France, observations des bouées (https://portail-api.meteofrance.fr/web/fr/api/DonneesPubliquesObservation), à l’heure indiquée ; la distance et l’âge de la mesure sont calculés par Vigie, les unités converties par Vigie',
	// meteofrance_climate
	'Source: Météo-France, Fiches climatologiques (https://www.data.gouv.fr/datasets/fiches-climatologiques, Licence Ouverte 2.0), dated as in the answer (sheet_edited); the choice of the station, its distance and the comparison with a given value are calculated by Vigie':
		'Source : Météo-France, Fiches climatologiques (https://www.data.gouv.fr/datasets/fiches-climatologiques, Licence Ouverte 2.0), à la date d’édition indiquée ; le choix de la station, sa distance et la comparaison avec une valeur donnée sont calculés par Vigie',
	// meteofrance_cloud_field
	'Source: Météo-France, modèle AROME, couverture nuageuse basse, moyenne et haute (https://portail-api.meteofrance.fr, or data.gouv.fr when the portal fails; Licence Ouverte 2.0), dated by the run in the answer (run_at); resampled by Vigie to a reduced resolution':
		'Source : Météo-France, modèle AROME, couverture nuageuse basse, moyenne et haute (https://portail-api.meteofrance.fr, ou data.gouv.fr quand le portail est en panne ; Licence Ouverte 2.0), datée par son run ; rééchantillonnée par Vigie à une résolution réduite',
	// meteofrance_ensemble
	"Source: Météo-France, prévisions d'ensemble PE-AROME and PE-ARPEGE (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), read by a vigie-meteo gateway; the PE-AROME probabilities are Météo-France's, the PE-ARPEGE ones are counted by Vigie among the 35 members; a model forecast, not an official warning":
		'Source : Météo-France, prévisions d’ensemble PE-AROME et PE-ARPEGE (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), lues par une passerelle vigie-meteo ; les probabilités PE-AROME sont celles de Météo-France, celles de PE-ARPEGE sont comptées par Vigie parmi les 35 membres ; une prévision de modèle, pas une vigilance officielle',
	// meteofrance_forests
	'Source: Météo-France, Météo des forêts (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), read by a vigie-meteo gateway and dated as in the answer (reference_time); a danger for a whole department, not a warning and not a fire detected; the department of a position is found by Vigie':
		'Source : Météo-France, Météo des forêts (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), lue par une passerelle vigie-meteo, à la date indiquée ; un danger pour tout un département, ni une vigilance ni un feu détecté ; le département d’une position est trouvé par Vigie',
	// meteofrance_lightning
	'Source: Météo-France, modèle AROME, densité de foudre cumulée sur une heure (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), dated by the run in the answer (run_utc); per 100 km2, the largest value of an area of about 30 km and the levels are worked out by Vigie; a model forecast, not a measure and not an official warning':
		'Source : Météo-France, modèle AROME, densité de foudre cumulée sur une heure (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), datée par son run ; par 100 km², la plus forte valeur d’une zone d’environ 30 km et les niveaux sont calculés par Vigie ; une prévision de modèle, ni une mesure ni une vigilance officielle',
	// meteofrance_nivo
	'Source: Météo-France, archive réseau nivo-météorologique (https://www.data.gouv.fr/datasets/68aeced879316c333d564f95, Licence Ouverte 2.0), measures of the stations run with partners for the watch of the snowpack, dated as in the answer (observed_utc); the choice of the station and its distance are calculated by Vigie':
		'Source : Météo-France, archive réseau nivo-météorologique (https://www.data.gouv.fr/datasets/68aeced879316c333d564f95, Licence Ouverte 2.0), mesures des stations tenues avec des partenaires pour la surveillance du manteau neigeux, à la date indiquée ; le choix de la station et sa distance sont calculés par Vigie',
	// meteofrance_obs
	'Source: Météo-France, observations infrahoraires 6 min (https://portail-api.meteofrance.fr/web/fr/api/PaquetObs, Licence Ouverte 2.0), dated as in the answer (measured_at, UTC); the choice of the station, its distance, its age and the relative wind are calculated by Vigie':
		'Source : Météo-France, observations infrahoraires 6 min (https://portail-api.meteofrance.fr/web/fr/api/PaquetObs, Licence Ouverte 2.0), à l’heure indiquée ; le choix de la station, sa distance, l’âge de la mesure et le vent relatif sont calculés par Vigie',
	// meteofrance_overseas
	'Source: Météo-France, modèle AROME Outre-mer (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), read by a vigie-meteo gateway, dated by its run; the weather code is worked out by Vigie from the rain and the cloud cover, not a Météo-France product':
		'Source : Météo-France, modèle AROME Outre-mer (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), lu par une passerelle vigie-meteo, daté par son run ; le code du temps est établi par Vigie d’après la pluie et la couverture nuageuse, ce n’est pas un produit de Météo-France',
	// meteofrance_piaf
	'Source: Météo-France, prévision immédiate des précipitations PIAF (https://portail-api.meteofrance.fr), 5-minute steps read through a vigie-meteo gateway; the 15-minute amounts are summed by Vigie':
		'Source : Météo-France, prévision immédiate des précipitations PIAF (https://portail-api.meteofrance.fr), pas de 5 minutes lus par une passerelle vigie-meteo ; les cumuls par quart d’heure sont additionnés par Vigie',
	// meteofrance_piaf_tiles
	'Source: Météo-France, prévision immédiate des précipitations PIAF (https://portail-api.meteofrance.fr), 5-minute steps drawn as tiles by a vigie-meteo gateway: the intensity classes and their colours are ours':
		'Source : Météo-France, prévision immédiate des précipitations PIAF (https://portail-api.meteofrance.fr), pas de 5 minutes dessinés en tuiles par une passerelle vigie-meteo : les classes d’intensité et leurs couleurs sont les nôtres',
	// meteofrance_radar
	"Source: Météo-France, mosaïque radar lame d'eau (https://portail-api.meteofrance.fr/web/fr/api/DonneesPubliquesRadar, Licence Ouverte 2.0), drawn as tiles by a vigie-meteo gateway: the intensity classes and their colours are ours":
		'Source : Météo-France, mosaïque radar lame d’eau (https://portail-api.meteofrance.fr/web/fr/api/DonneesPubliquesRadar, Licence Ouverte 2.0), dessinée en tuiles par une passerelle vigie-meteo : les classes d’intensité et leurs couleurs sont les nôtres',
	// meteofrance_radar_nowcast
	"Source: Météo-France, mosaïque radar lame d'eau (https://portail-api.meteofrance.fr/web/fr/api/DonneesPubliquesRadar, Licence Ouverte 2.0), dated by its latest image; the rain of the next 30 minutes is calculated by Vigie (a vigie-meteo gateway moves that image along the motion of the showers measured over the last 30 minutes), not a Météo-France forecast":
		'Source : Météo-France, mosaïque radar lame d’eau (https://portail-api.meteofrance.fr/web/fr/api/DonneesPubliquesRadar, Licence Ouverte 2.0), datée par sa dernière image ; la pluie des 30 prochaines minutes est calculée par Vigie (une passerelle vigie-meteo déplace cette image selon le mouvement des averses mesuré sur les 30 dernières minutes), ce n’est pas une prévision de Météo-France',
	// meteofrance_rain_field
	'Source: Météo-France, forecast models AROME (France) and ARPEGE (Europe, world), total precipitation (https://portail-api.meteofrance.fr, or data.gouv.fr when the portal fails; Licence Ouverte 2.0), dated by the run in the answer (run_at); rendered by Vigie at a reduced resolution':
		'Source : Météo-France, modèles de prévision AROME (France) et ARPEGE (Europe, monde), précipitations totales (https://portail-api.meteofrance.fr, ou data.gouv.fr quand le portail est en panne ; Licence Ouverte 2.0), datés par leur run ; rendu par Vigie à une résolution réduite',
	// meteofrance_rain_nowcast
	'Source: Météo-France, modèle AROME-PI, précipitations cumulées sur 15 minutes (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), dated by the run in the answer (run_at); averaged by Vigie over blocks of 4 by 4 nodes and drawn in mm/h':
		'Source : Météo-France, modèle AROME-PI, précipitations cumulées sur 15 minutes (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), datées par leur run ; moyennées par Vigie sur des blocs de 4 sur 4 points de grille et dessinées en mm/h',
	// meteofrance_shortterm
	'Source: Météo-France, modèle AROME-PI (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), read by a vigie-meteo gateway; the levels (strong gusts, reduced visibility) and the kinds of precipitation are worked out by Vigie, not an official warning':
		'Source : Météo-France, modèle AROME-PI (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), lu par une passerelle vigie-meteo ; les niveaux (fortes rafales, visibilité réduite) et les types de précipitations sont établis par Vigie, ce n’est pas une vigilance officielle',
	// meteofrance_sim
	"Source: Météo-France, données changement climatique - SIM quotidienne (https://www.data.gouv.fr/datasets/donnees-changement-climatique-sim-quotidienne, Licence Ouverte 2.0), the soil wetness index and the standardized soil wetness index over 10 days of the day given (date), 8 km grid; the cell of a position and the class of the index (Météo-France's table) are worked out by Vigie; a model, not a measure":
		'Source : Météo-France, données changement climatique - SIM quotidienne (https://www.data.gouv.fr/datasets/donnees-changement-climatique-sim-quotidienne, Licence Ouverte 2.0), l’indice d’humidité des sols et l’indice standardisé d’humidité des sols sur 10 jours, du jour indiqué, grille de 8 km ; la maille d’une position et la classe de l’indice (table de Météo-France) sont calculées par Vigie ; un modèle, pas une mesure',
	// meteofrance_snow_model
	'Source: Météo-France, données de modèle de simulation nivologique (https://www.data.gouv.fr/datasets/68243ea47db32bb739936ef7, Licence Ouverte 2.0), the depth of the day given (model_date), flat ground; the massif of a position and a depth between two levels of the model are worked out by Vigie; a model, not a measure':
		'Source : Météo-France, données de modèle de simulation nivologique (https://www.data.gouv.fr/datasets/68243ea47db32bb739936ef7, Licence Ouverte 2.0), la hauteur du jour indiqué, en terrain plat ; le massif d’une position et une hauteur entre deux niveaux du modèle sont calculés par Vigie ; un modèle, pas une mesure',
	// meteofrance_snow_posts
	'Source: Météo-France, données climatologiques de base quotidiennes (https://www.data.gouv.fr/datasets/donnees-climatologiques-de-base-quotidiennes, Licence Ouverte 2.0), depth of snow read at the posts, dated as in the answer (observed_utc); the choice of the posts and their distance are calculated by Vigie':
		'Source : Météo-France, données climatologiques de base quotidiennes (https://www.data.gouv.fr/datasets/donnees-climatologiques-de-base-quotidiennes, Licence Ouverte 2.0), hauteur de neige relevée aux postes, datée comme dans la réponse (observed_utc) ; le choix des postes et leur distance sont calculés par Vigie',
	// meteofrance_station_daily
	'Source: Météo-France, données climatologiques de base quotidiennes (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), read by a vigie-meteo gateway and dated as in the answer (fetched_at_utc); a measure Météo-France marks doubtful is left out; the choice of the station and its distance are calculated by Vigie':
		'Source : Météo-France, données climatologiques de base quotidiennes (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), lues par une passerelle vigie-meteo, à la date indiquée ; une mesure que Météo-France marque douteuse est écartée ; le choix de la station et sa distance sont calculés par Vigie',
	// meteofrance_station_names
	"Source: Météo-France, file 'POSTES_MF.csv' (Licence Ouverte 2.0), names and altitudes of the open ground stations":
		'Source : Météo-France, fichier « POSTES_MF.csv » (Licence Ouverte 2.0), noms et altitudes des stations sol ouvertes',
	// meteofrance_stations
	"Source: Météo-France, file 'POSTES_MF.csv' (Licence Ouverte 2.0), open real-time stations within 35 km of the surf spots; the distances to the surf spots are calculated by Vigie":
		'Source : Météo-France, fichier « POSTES_MF.csv » (Licence Ouverte 2.0), stations ouvertes en temps réel à moins de 35 km des spots de surf ; les distances aux spots sont calculées par Vigie',
	// meteofrance_uv
	'Source: Météo-France, indice UV quotidien du modèle PHEALTH (https://portail-api.meteofrance.fr); the UV index of the current hour is calculated by Vigie from the maximum of the day':
		'Source : Météo-France, indice UV quotidien du modèle PHEALTH (https://portail-api.meteofrance.fr) ; l’indice UV de l’heure est calculé par Vigie d’après le maximum du jour',
	// meteofrance_vigilance
	'Source: Météo-France, Vigilance météorologique (https://vigilance.meteofrance.fr). Licence Ouverte 2.0':
		'Source : Météo-France, Vigilance météorologique (https://vigilance.meteofrance.fr). Licence Ouverte 2.0',
	// meteofrance_weather
	'Source: Météo-France, modèles AROME et ARPEGE (https://portail-api.meteofrance.fr), through an Open-Meteo server (https://open-meteo.com/) synchronised with the Météo-France models and a vigie-meteo gateway; the weather code is calculated by Open-Meteo':
		'Source : Météo-France, modèles AROME et ARPEGE (https://portail-api.meteofrance.fr), par un serveur Open-Meteo (https://open-meteo.com/) synchronisé avec les modèles de Météo-France et une passerelle vigie-meteo ; le code du temps est calculé par Open-Meteo',
	// meteofrance_wind_field
	'Source: Météo-France, forecast models AROME (France) and ARPEGE (Europe, world), wind at 10 m (https://portail-api.meteofrance.fr, or data.gouv.fr when the portal fails; Licence Ouverte 2.0), dated by the run in the answer (run_at); drawn by Vigie at a reduced resolution (every 2nd node, lightly smoothed)':
		'Source : Météo-France, modèles de prévision AROME (France) et ARPEGE (Europe, monde), vent à 10 m (https://portail-api.meteofrance.fr, ou data.gouv.fr quand le portail est en panne ; Licence Ouverte 2.0), datés par leur run ; dessiné par Vigie à une résolution réduite (un nœud sur deux, légèrement lissé)',
	// meteoswiss_smn
	'Source: MeteoSwiss, automatic weather stations SwissMetNet (https://opendatadocs.meteoswiss.ch, CC BY 4.0), latest 10-minute values; the age of each observation is calculated by Vigie':
		'Source : MétéoSuisse, stations météorologiques automatiques SwissMetNet (https://opendatadocs.meteoswiss.ch, CC BY 4.0), dernières valeurs à 10 minutes ; l’âge de chaque observation est calculé par Vigie',
	// metservice_alerts
	'Source: MetService (Meteorological Service of New Zealand Limited), licensed under Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)':
		'Source : MetService (Meteorological Service of New Zealand Limited), sous licence Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)',
	// noaa_ndbc
	'Source: NOAA National Weather Service, National Data Buoy Center (https://www.ndbc.noaa.gov), latest buoy observation (measured_at, UTC); the choice of the buoy, its distance and its age are calculated by Vigie. Not endorsed by NOAA or the NWS':
		'Source : NOAA National Weather Service, National Data Buoy Center (https://www.ndbc.noaa.gov), dernière observation de la bouée, à l’heure indiquée ; le choix de la bouée, sa distance et l’âge de l’observation sont calculés par Vigie. Sans approbation de la NOAA ni du NWS',
	// noaa_nhc
	'Source: NOAA National Weather Service, National Hurricane Center (https://www.nhc.noaa.gov). Not endorsed by NOAA or the NWS':
		'Source : NOAA National Weather Service, National Hurricane Center (https://www.nhc.noaa.gov). Sans approbation de la NOAA ni du NWS',
	// noaa_nws
	'Source: NOAA National Weather Service (https://api.weather.gov). Not endorsed by NOAA or the NWS':
		'Source : NOAA National Weather Service (https://api.weather.gov). Sans approbation de la NOAA ni du NWS',
	// noaa_swpc
	'Source: NOAA Space Weather Prediction Center (https://www.swpc.noaa.gov). Not endorsed by NOAA':
		'Source : NOAA Space Weather Prediction Center (https://www.swpc.noaa.gov). Sans approbation de la NOAA',
	// noaa_tsunami
	'Source: NOAA National Weather Service, U.S. Tsunami Warning Centers (https://www.tsunami.gov). Not endorsed by NOAA or the NWS':
		'Source : NOAA National Weather Service, U.S. Tsunami Warning Centers (https://www.tsunami.gov). Sans approbation de la NOAA ni du NWS',
	// nve_avalanche
	'Varsler fra Snøskredvarslingen i Norge og www.varsom.no (NVE, Norwegian Licence for Open Government Data, NLOD: https://data.norge.no/nlod/). Changed by Vigie: times in UTC; levels, problems, aspects and heights in EAWS terms':
		'Varsler fra Snøskredvarslingen i Norge og www.varsom.no (NVE, Norwegian Licence for Open Government Data, NLOD : https://data.norge.no/nlod/). Modifié par Vigie : heures en UTC ; niveaux, problèmes, expositions et altitudes dans les termes de l’EAWS',
	// osm_beaches_ski
	"Beaches and ski areas, and outside France the lifts and the coastline: © OpenStreetMap contributors, ODbL 1.0 (https://www.openstreetmap.org/copyright); in France merged with the IGN's beaches by Vigie":
		'Plages et domaines skiables, et hors de France les remontées et le trait de côte : © les contributeurs d’OpenStreetMap, ODbL 1.0 (https://www.openstreetmap.org/copyright) ; en France, fusionnés par Vigie avec les plages de l’IGN',
	// osm_places
	'Places and localities: © OpenStreetMap contributors, ODbL 1.0 (https://www.openstreetmap.org/copyright); chosen, merged and named after the nearest locality by Vigie':
		'Lieux et lieux-dits : © les contributeurs d’OpenStreetMap, ODbL 1.0 (https://www.openstreetmap.org/copyright) ; choisis, regroupés et nommés d’après la localité la plus proche par Vigie',
	// osm_spots
	'Surf spots: © OpenStreetMap contributors, ODbL 1.0 (https://www.openstreetmap.org/copyright); chosen and their facing worked out by Vigie':
		'Spots de surf : © les contributeurs d’OpenStreetMap, ODbL 1.0 (https://www.openstreetmap.org/copyright) ; choisis par Vigie, qui calcule aussi leur orientation',
	// qsb_bathing
	'Bathing sites: "Qualité des sites de baignade", TACCT on data.gouv.fr (Licence Ouverte 2.0), classes of the four years 2021 to 2024 calculated by TACCT from the results of the Ministère des Solidarités et de la Santé':
		'Sites de baignade : « Qualité des sites de baignade », TACCT sur data.gouv.fr (Licence Ouverte 2.0), classements des quatre années 2021 à 2024 calculés par TACCT d’après les résultats du Ministère des Solidarités et de la Santé',
	// rainviewer
	'Radar data: RainViewer (https://www.rainviewer.com/)':
		'Données radar : RainViewer (https://www.rainviewer.com/)',
	// refmar_tides
	'Calibration of the tide: observations of REFMAR, SHOM (Licence Ouverte 2.0, https://refmar.shom.fr); the correction is calculated by Vigie':
		'Calage de la marée : observations REFMAR du SHOM (Licence Ouverte 2.0, https://refmar.shom.fr) ; la correction est calculée par Vigie',
	// sandre_ports
	'Ports: Sandre / Système d\'Information sur l\'Eau, "Ports - Espace maritime français" (file of 2023-12-19), Licence Ouverte; the ports with pleasure boats are chosen by Vigie':
		'Ports : Sandre / Système d’Information sur l’Eau, « Ports - Espace maritime français » (fichier du 19/12/2023), Licence Ouverte ; les ports de plaisance sont choisis par Vigie',
	// shom_refmar
	"Source: SHOM, REFMAR network of tide gauges (Licence Ouverte 2.0), https://refmar.shom.fr; the correction of the tide worked out from it is Vigie's":
		'Source : SHOM, réseau de marégraphes REFMAR (Licence Ouverte 2.0), https://refmar.shom.fr ; la correction de la marée qui en est tirée est celle de Vigie',
	// slf_avalanche
	'Source: WSL Institute for Snow and Avalanche Research SLF (https://www.slf.ch). CC BY 4.0':
		'Source : Institut WSL pour l’étude de la neige et des avalanches SLF (https://www.slf.ch). CC BY 4.0',
	// smhi_warnings
	"Source: SMHI (Swedish Meteorological and Hydrological Institute), impact-based weather warnings and messages (https://opendata-download-warnings.smhi.se), shown as issued. The common level and phenomenon beside each warning are Vigie's":
		'Source : SMHI (Institut suédois de météorologie et d’hydrologie), vigilances météo fondées sur les impacts et messages (https://opendata-download-warnings.smhi.se), telles qu’émises. Le niveau et le phénomène communs à côté de chaque vigilance sont ceux de Vigie',
	// surf_height_factors
	'Height of the sea at some surf spots, when the correction is asked: factors calculated by Vigie from the measures of the wave buoys of Candhis, Cerema (Licence Ouverte 2.0), 2025-12-01 to 2026-10-31, against the MFWAM forecast of Météo-France (Copernicus Marine, through Open-Meteo)':
		'Hauteur de la mer sur certains spots de surf, quand la correction est demandée : coefficients calculés par Vigie d’après les mesures des houlographes Candhis du Cerema (Licence Ouverte 2.0), du 01/12/2025 au 31/10/2026, comparées à la prévision MFWAM de Météo-France (Copernicus Marine, par Open-Meteo)',
	// towns_list
	"Towns: chosen by Vigie from the Liste des communes de France (Ville de rêve, data.gouv.fr, Licence Ouverte 2.0), the populated places of Natural Earth (public domain) and the places of the base map of the site, © OpenStreetMap contributors (ODbL 1.0, https://www.openstreetmap.org/copyright), through the tiles of OpenFreeMap (https://openfreemap.org); with the beaches and ski areas of France of Vigie's catalogues: IGN, BD TOPO (Licence Ouverte 2.0) and © OpenStreetMap contributors (ODbL 1.0)":
		'Villes : choisies par Vigie dans la Liste des communes de France (Ville de rêve, data.gouv.fr, Licence Ouverte 2.0), les lieux habités de Natural Earth (domaine public) et les lieux du fond de carte du site, © les contributeurs d’OpenStreetMap (ODbL 1.0, https://www.openstreetmap.org/copyright), par les tuiles d’OpenFreeMap (https://openfreemap.org) ; avec les plages et les domaines skiables de France des catalogues de Vigie : IGN, BD TOPO (Licence Ouverte 2.0) et © les contributeurs d’OpenStreetMap (ODbL 1.0)',
	// travel_ca
	'Source: Global Affairs Canada, travel advice and advisories (https://travel.gc.ca). Contains information licensed under the Open Government Licence – Canada.':
		'Source : Affaires mondiales Canada, conseils aux voyageurs et avertissements (https://travel.gc.ca). Contient des informations visées par la Licence du gouvernement ouvert – Canada.',
	// travel_gb
	'Source: FCDO foreign travel advice (https://www.gov.uk/foreign-travel-advice). Contains public sector information licensed under the Open Government Licence v3.0.':
		'Source : conseils aux voyageurs du FCDO (https://www.gov.uk/foreign-travel-advice). « Contains public sector information licensed under the Open Government Licence v3.0. »',
	// travel_nl
	'Source: Ministerie van Buitenlandse Zaken, NederlandWereldwijd (https://www.nederlandwereldwijd.nl/reisadvies), CC0 1.0':
		'Source : Ministerie van Buitenlandse Zaken, NederlandWereldwijd (https://www.nederlandwereldwijd.nl/reisadvies), CC0 1.0',
	// usgs_volcano
	'Credit: U.S. Geological Survey, Volcano Hazards Program':
		'Crédit : U.S. Geological Survey, Volcano Hazards Program',
	// vigicrues
	"Source: Vigicrues, Service central d'hydrométéorologie et d'appui à la prévision des inondations (SCHAPI), https://www.vigicrues.gouv.fr. Licence Ouverte 2.0":
		'Source : Vigicrues, Service central d’hydrométéorologie et d’appui à la prévision des inondations (SCHAPI), https://www.vigicrues.gouv.fr. Licence Ouverte 2.0',
	// vigieau
	'Source: VigiEau, Ministère de la Transition écologique (https://vigieau.gouv.fr). Licence Ouverte 2.0':
		'Source : VigiEau, Ministère de la Transition écologique (https://vigieau.gouv.fr). Licence Ouverte 2.0',
	// warnings_dhmz
	'Source: DHMZ (Državni hidrometeorološki zavod), Croatia, under the Open Licence of the Republic of Croatia':
		'Source : DHMZ (Državni hidrometeorološki zavod), Croatie, sous la licence ouverte de la République de Croatie',
	// warnings_fmi
	'Source: Finnish Meteorological Institute (FMI). Copyright Finnish Meteorological Institute. Licensed under Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)':
		'Source : Finnish Meteorological Institute (FMI). Copyright Finnish Meteorological Institute. Sous licence Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)',
	// warnings_met_eireann
	"Source: met.ie. Copyright Met Éireann. Published under the Met Éireann Custom Open Data Licence (CC BY 4.0, the warnings kept up to date and their content unaltered). Met Éireann does not accept any liability whatsoever for any error or omission in the data, their availability, or for any loss or damage arising from their use. The warnings are shown as issued; the common level beside them is Vigie's":
		'Source : met.ie. Copyright Met Éireann. Publié sous la Met Éireann Custom Open Data Licence (CC BY 4.0, les vigilances tenues à jour et leur contenu non modifié). « Met Éireann does not accept any liability whatsoever for any error or omission in the data, their availability, or for any loss or damage arising from their use. » Les vigilances sont montrées telles qu’émises ; le niveau commun à côté d’elles est celui de Vigie',
	// warnings_met_norway
	'Source: MET Norway (Norwegian Meteorological Institute). Data from MET Norway, licensed under the Norwegian Licence for Open Government Data (NLOD) 2.0 and Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)':
		'Source : MET Norway (Institut météorologique norvégien). Données de MET Norway, sous la Norwegian Licence for Open Government Data (NLOD) 2.0 et Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)',
	// warnings_nve
	'Source: NVE (Norwegian Water Resources and Energy Directorate), varsom.no, licensed under the Norwegian Licence for Open Government Data (NLOD) and Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)':
		'Source : NVE (Direction norvégienne des ressources en eau et de l’énergie), varsom.no, sous la Norwegian Licence for Open Government Data (NLOD) et Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)',
	// wmo:ar-smn-es
	'Source: Servicio Meteorológico Nacional (SMN), Argentina, licensed under Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)':
		'Source : Servicio Meteorológico Nacional (SMN), Argentine, sous licence Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)',
	// wmo:bb-dem-xx
	'Source: Department of Emergency Management, Barbados, licensed under Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)':
		'Source : Department of Emergency Management, Barbade, sous licence Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)',
	// wmo:br-inmet-pt
	'Source: Instituto Nacional de Meteorologia (INMET), Brazil. Reuse terms not verified':
		'Source : Instituto Nacional de Meteorologia (INMET), Brésil. Conditions de réutilisation non vérifiées',
	// wmo:by-belhydromet-en
	'Source: Belhydromet (Belarus). Reuse terms not verified':
		'Source : Belhydromet (Biélorussie). Conditions de réutilisation non vérifiées',
	// wmo:cl-meteo-es
	'Source: Dirección Meteorológica de Chile (DMC). Reuse terms not verified':
		'Source : Dirección Meteorológica de Chile (DMC). Conditions de réutilisation non vérifiées',
	// wmo:co-ungrd-es
	'Source: UNGRD (Colombia), alerts of the IDEAM. Reuse terms not verified':
		'Source : UNGRD (Colombie), alertes de l’IDEAM. Conditions de réutilisation non vérifiées',
	// wmo:dz-onm-fr
	'Source: Office National de la Météorologie (ONM), Algeria, licensed under Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)':
		'Source : Office National de la Météorologie (ONM), Algérie, sous licence Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)',
	// wmo:eg-ema-en
	'Source: Egyptian Meteorological Authority (EMA). Reuse terms not verified':
		'Source : Egyptian Meteorological Authority (EMA). Conditions de réutilisation non vérifiées',
	// wmo:es-aemet-es
	'Source: AEMET (Agencia Estatal de Meteorología), Spain. Información elaborada por la Agencia Estatal de Meteorología. © AEMET':
		'Source : AEMET (Agencia Estatal de Meteorología), Espagne. « Información elaborada por la Agencia Estatal de Meteorología. © AEMET »',
	// wmo:gy-hms-en
	'Source: Hydrometeorological Service of Guyana. Reuse terms not verified':
		'Source : Hydrometeorological Service of Guyana. Conditions de réutilisation non vérifiées',
	// wmo:id-inatews-id
	'Source: BMKG (Badan Meteorologi, Klimatologi, dan Geofisika), Indonesia. Reuse terms not verified':
		'Source : BMKG (Badan Meteorologi, Klimatologi, dan Geofisika), Indonésie. Conditions de réutilisation non vérifiées',
	// wmo:in-imd-en
	'Source: India Meteorological Department (IMD). Reuse terms not verified':
		'Source : India Meteorological Department (IMD). Conditions de réutilisation non vérifiées',
	// wmo:in-ndma-xx
	'Source: National Disaster Management Authority (NDMA), India. Reuse terms not verified':
		'Source : National Disaster Management Authority (NDMA), Inde. Conditions de réutilisation non vérifiées',
	// wmo:jm-jms-en
	'Source: Meteorological Service of Jamaica, licensed under Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)':
		'Source : Meteorological Service of Jamaica, sous licence Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)',
	// wmo:ke-kmd-en
	'Source: Kenya Meteorological Department (KMD). Reuse terms not verified':
		'Source : Kenya Meteorological Department (KMD). Conditions de réutilisation non vérifiées',
	// wmo:kw-dom-en
	'Source: Meteorological Department, Kuwait (DGCA). Reuse terms not verified':
		'Source : Meteorological Department, Koweït (DGCA). Conditions de réutilisation non vérifiées',
	// wmo:kz-kazhydromet-ru
	'Source: Kazhydromet (Kazakhstan). Reuse terms not verified':
		'Source : Kazhydromet (Kazakhstan). Conditions de réutilisation non vérifiées',
	// wmo:mv-met-en
	'Source: Maldives Meteorological Service. Reuse terms not verified':
		'Source : Maldives Meteorological Service. Conditions de réutilisation non vérifiées',
	// wmo:mx-smn-es
	'Source: Servicio Meteorológico Nacional (SMN), CONAGUA, Mexico, licensed under Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/). Not an official channel of the SMN':
		'Source : Servicio Meteorológico Nacional (SMN), CONAGUA, Mexique, sous licence Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/). Ce n’est pas un canal officiel du SMN',
	// wmo:ng-nimet-en
	'Source: Nigerian Meteorological Agency (NiMet). Reuse terms not verified':
		'Source : Nigerian Meteorological Agency (NiMet). Conditions de réutilisation non vérifiées',
	// wmo:ph-pagasa-en
	'Source: PAGASA (Philippines), licensed under Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)':
		'Source : PAGASA (Philippines), sous licence Creative Commons BY 4.0 (https://creativecommons.org/licenses/by/4.0/)',
	// wmo:ru-roshydromet-en
	'Source: Hydrometeorological Centre of Russia (Roshydromet). Reuse terms not verified':
		'Source : Hydrometeorological Centre of Russia (Roshydromet). Conditions de réutilisation non vérifiées',
	// wmo:sa-ncm-en
	'Source: National Center for Meteorology (NCM), Saudi Arabia. Reuse terms not verified':
		'Source : National Center for Meteorology (NCM), Arabie saoudite. Conditions de réutilisation non vérifiées',
	// wmo:sg-mss-en
	'Source: Meteorological Service Singapore (MSS). Reuse terms not verified':
		'Source : Meteorological Service Singapore (MSS). Conditions de réutilisation non vérifiées',
	// wmo:th-tmd-th
	'Source: Thai Meteorological Department (TMD). Reuse terms not verified':
		'Source : Thai Meteorological Department (TMD). Conditions de réutilisation non vérifiées',
	// wmo:tn-meteo-en
	'Source: Institut National de la Météorologie (INM), Tunisia. Reuse terms not verified':
		'Source : Institut National de la Météorologie (INM), Tunisie. Conditions de réutilisation non vérifiées',
	// wmo:tt-ttms-en
	'Source: Trinidad and Tobago Meteorological Service (TTMS). Reuse terms not verified':
		'Source : Trinidad and Tobago Meteorological Service (TTMS). Conditions de réutilisation non vérifiées',
	// wmo:uy-inumet-es
	'Source: Instituto Uruguayo de Meteorología (INUMET). Reuse terms not verified':
		'Source : Instituto Uruguayo de Meteorología (INUMET). Conditions de réutilisation non vérifiées',
	// wmo:vu-vms-xx
	'Source: Vanuatu Meteorology and Geo-hazards Department (VMGD). Reuse terms not verified':
		'Source : Vanuatu Meteorology and Geo-hazards Department (VMGD). Conditions de réutilisation non vérifiées',
	// wmo:za-saws-en
	'Source: South African Weather Service (SAWS). Reuse terms not verified':
		'Source : South African Weather Service (SAWS). Conditions de réutilisation non vérifiées',
	// wmo_swic
	"Warnings of a national meteorological service, from the registry of the WMO Severe Weather Information Centre (https://severeweather.wmo.int). The issuer's own terms apply to each warning":
		'Vigilances d’un service météorologique national, d’après le registre du Severe Weather Information Centre de l’OMM (https://severeweather.wmo.int). Les conditions de l’émetteur s’appliquent à chaque vigilance',
	'Source: Deutscher Wetterdienst (https://www.dwd.de/copyright, CC BY 4.0). Contains modified EUMETSAT Meteosat product [Year] (Lightning Imager, CC BY 4.0). The time and the place of each flash are worked out by Vigie':
		'Source : Deutscher Wetterdienst (https://www.dwd.de/copyright, CC BY 4.0). « Contains modified EUMETSAT Meteosat product [Year] » (Lightning Imager, CC BY 4.0). L’heure et le lieu de chaque éclair sont calculés par Vigie',
	'Chance of rain of each hour in France: ECMWF IFS ensemble forecast (CC BY 4.0), corrected by Vigie from the hourly rain measured by Météo-France (Licence Ouverte 2.0)':
		'Chance de pluie de chaque heure en France : prévision d’ensemble IFS d’ECMWF (CC BY 4.0), corrigée par Vigie d’après la pluie horaire mesurée par Météo-France (Licence Ouverte 2.0)',
	'Rain of the next days in France: worked out by Vigie from the forecasts of Météo-France (Licence Ouverte 2.0), ECMWF (CC BY 4.0), NOAA and Deutscher Wetterdienst (CC BY 4.0)':
		'Pluie des prochains jours en France : calculée par Vigie à partir des prévisions de Météo-France (Licence Ouverte 2.0), d’ECMWF (CC BY 4.0), de la NOAA et du Deutscher Wetterdienst (CC BY 4.0)',
	'Temperature in two and three days in France: worked out by Vigie from the forecasts of Météo-France (Licence Ouverte 2.0), ECMWF (CC BY 4.0), NOAA and Deutscher Wetterdienst (CC BY 4.0)':
		'Température dans deux et trois jours en France : calculée par Vigie à partir des prévisions de Météo-France (Licence Ouverte 2.0), d’ECMWF (CC BY 4.0), de la NOAA et du Deutscher Wetterdienst (CC BY 4.0)',
	'Contains modified EUMETSAT Meteosat Cloud Mask [Year] (https://view.eumetsat.int, CC BY 4.0). The cloud cover of now and of the next hours is worked out by Vigie from this image and the forecast':
		'« Contains modified EUMETSAT Meteosat Cloud Mask [Year] » (https://view.eumetsat.int, CC BY 4.0). La couverture nuageuse de maintenant et des heures suivantes est calculée par Vigie à partir de cette image et de la prévision',
	'Source: Deutscher Wetterdienst, ICON-D2-RUC (opendata.dwd.de, CC BY 4.0), brought to a grid over France and used in a calculation by Vigie':
		'Source : Deutscher Wetterdienst, ICON-D2-RUC (opendata.dwd.de, CC BY 4.0), ramené à une grille sur la France et utilisé dans un calcul de Vigie',
	'Mountain refuges and shelters of France: IGN, BD TOPO (zone_d_activite_ou_d_interet) and RGE ALTI (ground elevations), read through the Géoplateforme (data.geopf.fr) on 2026-12-22, Licence Ouverte 2.0; representative points and straight-line distances worked out by Vigie':
		'Refuges et abris de montagne de France : IGN, BD TOPO (zone_d_activite_ou_d_interet) et RGE ALTI (altitudes du sol), lus par la Géoplateforme (data.geopf.fr) le 22/12/2026, Licence Ouverte 2.0 ; points représentatifs et distances à vol d’oiseau calculés par Vigie',
	'Forecast: NOAA Global Forecast System (GFS, https://registry.opendata.aws/noaa-gfs-bdp-pds/), cut to France and used in a calculation by Vigie. Not endorsed by NOAA':
		'Prévision : NOAA Global Forecast System (GFS, https://registry.opendata.aws/noaa-gfs-bdp-pds/), découpée sur la France et utilisée dans un calcul de Vigie. Non approuvé par la NOAA',
	'Downhill ski pistes and lifts: © OpenStreetMap contributors, ODbL 1.0 (https://www.openstreetmap.org/copyright); profiles, slope, aspect, 360° horizon, wind shelter and lift matching worked out by Vigie':
		'Pistes de ski alpin et remontées : © les contributeurs d’OpenStreetMap, ODbL 1.0 (https://www.openstreetmap.org/copyright) ; profils, pente, orientation, horizon à 360°, abri du vent et remontées associées calculés par Vigie'
};
