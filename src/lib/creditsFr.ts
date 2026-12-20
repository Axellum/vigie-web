// The French text of the credits whose words are Vigie's own (`wording` "ours" in the API's `app/attribution.py`), keyed by
// the API's English text. The credits whose words the provider prescribes, or names, stay as the API gives them, in their
// own language. A credit the API changes and this table does not know yet is shown in English: refresh the table then.
export const CREDITS_FR: Record<string, string> = {
	// candhis_stations
	'Source: Candhis, Cerema (Licence Ouverte 2.0), list of the stations of 2024-12-03; the distances to the surf spots are calculated by Vigie':
		'Source : Candhis, Cerema (Licence Ouverte 2.0), liste des stations du 03/12/2024 ; les distances aux spots de surf sont calculées par Vigie',
	// candhis_tr
	'Source: Candhis, Cerema (Licence Ouverte 2.0), latest real-time record of the buoy, dated as in the answer (measured_at, UTC); the choice of the buoy, its distance and its age are calculated by Vigie':
		'Source : Candhis, Cerema (Licence Ouverte 2.0), dernier relevé en temps réel de la bouée, à l’heure indiquée ; le choix de la bouée, sa distance et l’âge du relevé sont calculés par Vigie',
	// coops_tides
	"Source: NOAA National Ocean Service, Center for Operational Oceanographic Products and Services (CO-OPS), tide prediction at its harmonic station and its high and low waters, against mean sea level (https://tidesandcurrents.noaa.gov, public domain); the ranges, the tide now and any height between two of CO-OPS' are calculated by Vigie":
		'Source : NOAA National Ocean Service, Center for Operational Oceanographic Products and Services (CO-OPS), prédiction de la marée à sa station harmonique et ses pleines et basses mers, par rapport au niveau moyen de la mer (https://tidesandcurrents.noaa.gov, domaine public) ; les marnages, la marée du moment et toute hauteur entre deux de celles de CO-OPS sont calculés par Vigie',
	// ecmwf_opendata
	'Forecast: ECMWF IFS open data (CC BY 4.0). Unofficial pre-alert computed by Vigie, not an official warning':
		'Prévision : données ouvertes ECMWF IFS (CC BY 4.0). Pré-alerte non officielle calculée par Vigie, pas une vigilance officielle',
	// eot20
	'Tides computed by Vigie from the EOT20 ocean tide model (Hart-Davis et al. 2021, DGFI-TUM, SEANOE, https://doi.org/10.17882/79489), CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/); constants kept near the coasts and rounded by Vigie. Not for navigation':
		'Marées calculées par Vigie avec le modèle de marée océanique EOT20 (Hart-Davis et al. 2021, DGFI-TUM, SEANOE, https://doi.org/10.17882/79489), CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/) ; constantes gardées près des côtes et arrondies par Vigie. Pas pour la navigation',
	// euregio_avalanche
	'Source: Avalanche.report — Avalanche Warning Service Tirol, Südtirol, Trentino (https://avalanche.report). CC BY 4.0 DEED':
		'Source : Avalanche.report — services d’alerte avalanche du Tyrol, du Tyrol du Sud et du Trentin (https://avalanche.report). CC BY 4.0 DEED',
	// gaspar_catnat
	'Source: Arrêtés de catastrophe naturelle par commune (TACCT / GASPAR extraction, 2026-07-20, Licence Ouverte 2.0); commune centroids from API Découpage Administratif (DINUM/Etalab, Licence Ouverte 2.0)':
		'Source : Arrêtés de catastrophe naturelle par commune (TACCT / extraction GASPAR du 20/07/2026, Licence Ouverte 2.0) ; centres des communes d’après l’API Découpage Administratif (DINUM/Etalab, Licence Ouverte 2.0)',
	// gdacs
	'Global Disaster Alert and Coordination System, GDACS (https://www.gdacs.org). GDACS alerts are automatic and do not replace official warnings':
		'Global Disaster Alert and Coordination System, GDACS (https://www.gdacs.org). Les alertes du GDACS sont automatiques et ne remplacent pas les vigilances officielles',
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
	// ign_bdtopo
	'Beaches, lifts and coastline: IGN, BD TOPO, read through the Géoplateforme (data.geopf.fr) on 2026-11-28, Licence Ouverte 2.0; whether a beach is by the sea, the lifts of each ski area and its lowest and highest points worked out by Vigie':
		'Plages, remontées mécaniques et trait de côte : IGN, BD TOPO, lue par la Géoplateforme (data.geopf.fr) le 28/11/2026, Licence Ouverte 2.0 ; Vigie établit si une plage est en bord de mer, les remontées de chaque domaine skiable et ses points le plus bas et le plus haut',
	// kartverket_tides
	"Source: the Norwegian Mapping Authority, Hydrographic Service (Kartverket), tide prediction for the tidal zone of the point and its high and low waters, against mean sea level (https://vannstand.kartverket.no, CC BY 4.0), converted from centimetres to metres by Vigie; the ranges, the tide now and any height between two of Kartverket's are calculated by Vigie":
		'Source : l’Autorité cartographique de Norvège, service hydrographique (Kartverket), prédiction de la marée pour la zone de marée du point et ses pleines et basses mers, par rapport au niveau moyen de la mer (https://vannstand.kartverket.no, CC BY 4.0), convertie de centimètres en mètres par Vigie ; les marnages, la marée du moment et toute hauteur entre deux de celles de Kartverket sont calculés par Vigie',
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
	// meteofrance_ensemble
	"Source: Météo-France, prévisions d'ensemble PE-AROME and PE-ARPEGE (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), read by a vigie-meteo gateway; the PE-AROME probabilities are Météo-France's, the PE-ARPEGE ones are counted by Vigie among the 35 members; a model forecast, not an official warning":
		'Source : Météo-France, prévisions d’ensemble PE-AROME et PE-ARPEGE (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), lues par une passerelle vigie-meteo ; les probabilités PE-AROME sont celles de Météo-France, celles de PE-ARPEGE sont comptées par Vigie parmi les 35 membres ; une prévision de modèle, pas une vigilance officielle',
	// meteofrance_forests
	'Source: Météo-France, Météo des forêts (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), read by a vigie-meteo gateway and dated as in the answer (reference_time); a danger for a whole department, not a warning and not a fire detected; the department of a position is found by Vigie':
		'Source : Météo-France, Météo des forêts (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), lue par une passerelle vigie-meteo, à la date indiquée ; un danger pour tout un département, ni une vigilance ni un feu détecté ; le département d’une position est trouvé par Vigie',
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
	'Source: Météo-France, forecast models AROME (France) and ARPEGE (Europe, world), total precipitation (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), dated by the run in the answer (run_at); rendered by Vigie at a reduced resolution':
		'Source : Météo-France, modèles de prévision AROME (France) et ARPEGE (Europe, monde), précipitations totales (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), datés par leur run ; rendu par Vigie à une résolution réduite',
	// meteofrance_shortterm
	'Source: Météo-France, modèle AROME-PI (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), read by a vigie-meteo gateway; the levels (strong gusts, reduced visibility) and the kinds of precipitation are worked out by Vigie, not an official warning':
		'Source : Météo-France, modèle AROME-PI (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), lu par une passerelle vigie-meteo ; les niveaux (fortes rafales, visibilité réduite) et les types de précipitations sont établis par Vigie, ce n’est pas une vigilance officielle',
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
	'Source: Météo-France, forecast models AROME (France) and ARPEGE (Europe, world), wind at 10 m (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), dated by the run in the answer (run_at); drawn by Vigie at a reduced resolution (every 2nd node, lightly smoothed)':
		'Source : Météo-France, modèles de prévision AROME (France) et ARPEGE (Europe, monde), vent à 10 m (https://portail-api.meteofrance.fr, Licence Ouverte 2.0), datés par leur run ; dessiné par Vigie à une résolution réduite (un nœud sur deux, légèrement lissé)',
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
	// osm_beaches_ski
	"Beaches and ski areas: © OpenStreetMap contributors, ODbL 1.0 (https://www.openstreetmap.org/copyright); merged with the IGN's beaches by Vigie":
		'Plages et domaines skiables : © les contributeurs d’OpenStreetMap, ODbL 1.0 (https://www.openstreetmap.org/copyright) ; réunis par Vigie avec les plages de l’IGN',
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
	// surf_height_factors
	'Height of the sea at some surf spots, when the correction is asked: factors calculated by Vigie from the measures of the wave buoys of Candhis, Cerema (Licence Ouverte 2.0), 2025-12-01 to 2026-10-31, against the MFWAM forecast of Météo-France (Copernicus Marine, through Open-Meteo)':
		'Hauteur de la mer sur certains spots de surf, quand la correction est demandée : coefficients calculés par Vigie d’après les mesures des houlographes Candhis du Cerema (Licence Ouverte 2.0), du 01/12/2025 au 31/10/2026, comparées à la prévision MFWAM de Météo-France (Copernicus Marine, par Open-Meteo)',
	// towns_list
	"Towns: chosen by Vigie from the Liste des communes de France (Ville de rêve, data.gouv.fr, Licence Ouverte 2.0), the populated places of Natural Earth (public domain) and the places of the base map of the site, © OpenStreetMap contributors (ODbL 1.0, https://www.openstreetmap.org/copyright), through the tiles of OpenFreeMap (https://openfreemap.org); with the beaches and ski areas of France of Vigie's catalogues: IGN, BD TOPO (Licence Ouverte 2.0) and © OpenStreetMap contributors (ODbL 1.0)":
		'Villes : choisies par Vigie dans la Liste des communes de France (Ville de rêve, data.gouv.fr, Licence Ouverte 2.0), les lieux habités de Natural Earth (domaine public) et les lieux du fond de carte du site, © les contributeurs d’OpenStreetMap (ODbL 1.0, https://www.openstreetmap.org/copyright), par les tuiles d’OpenFreeMap (https://openfreemap.org) ; avec les plages et les domaines skiables de France des catalogues de Vigie : IGN, BD TOPO (Licence Ouverte 2.0) et © les contributeurs d’OpenStreetMap (ODbL 1.0)',
	// travel_ca
	'Source: Global Affairs Canada, travel advice and advisories (https://travel.gc.ca). Contains information licensed under the Open Government Licence – Canada.':
		'Source : Affaires mondiales Canada, conseils aux voyageurs et avertissements (https://travel.gc.ca). Contient des informations visées par la Licence du gouvernement ouvert – Canada.',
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
	// wmo_swic
	"Warnings of a national meteorological service, from the registry of the WMO Severe Weather Information Centre (https://severeweather.wmo.int). The issuer's own terms apply to each warning":
		'Vigilances d’un service météorologique national, d’après le registre du Severe Weather Information Centre de l’OMM (https://severeweather.wmo.int). Les conditions de l’émetteur s’appliquent à chaque vigilance'
};
