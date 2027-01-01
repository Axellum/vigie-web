package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.Lang

/*
 * The landscapes one may choose for a place, whatever that place is (sketch B, chosen by the author on 01/01/2027). Each has its small picture in
 * `assets/scene/thumb/`, painted from the same view by the site: on a clear morning of July. Pure.
 */

/** The chips of the drawer of the pictures. */
internal enum class PictureKind {
  Beaches,
  Mountains,
  Towns,
}

/** One of them: [file], the name of its view ([DrawnPlace.file]), which is how a choice is kept: it never changes. */
internal class PictureView(val file: String, val kind: PictureKind, private val fr: String, private val en: String) {
  val label: String
    get() = Lang.pick(fr, en)

  /** Its file among those of the app. */
  val thumb: String
    get() = PictureCatalog.thumbOf(file)

  /** The drawing itself, under the sky of a place: the sun, the moon and the hour are those of [lat], [lon]. Null when it is no longer among the drawings. */
  fun at(lat: Double, lon: Double): DrawnPlace? =
    DrawnScenes.BEACHES.find { it.file == file }?.let { PlaceElsewhere(it, lat, lon) }
      ?: DrawnScenes.MOUNTAINS.find { it.file == file }?.let { PlaceElsewhere(it, lat, lon) }
      ?: AerialPlaces.ALL.find { it.file == file }?.let { PlaceElsewhere(it, lat, lon) }
      ?: BeachKind.entries.find { it.wire == file }?.let { BeachOfKind(it, lat, lon) }
      ?: MountainKind.entries.find { it.wire == file }?.let { MountainOfKind(it, lat, lon) }
      ?: TownScene.entries.find { it.wire == file }?.let { DrawnTown(it, lat, lon) }

  /** What the page says under it: that the picture was chosen, and what it is. */
  val credit: String
    get() = Lang.pick("Illustration : ", "Illustration: ") + label + if (AerialPlaces.ALL.any { it.file == file }) " · " + AerialPlaces.credit else if (kind == PictureKind.Towns) "" else " · " + Lang.pick("Relief : IGN", "Relief: IGN")
}

internal object PictureCatalog {
  val ALL: List<PictureView> =
    listOf(
      PictureView("hossegor", PictureKind.Beaches, "Hossegor", "Hossegor"),
      PictureView("biarritz", PictureKind.Beaches, "Biarritz", "Biarritz"),
      PictureView("pilat", PictureKind.Beaches, "Dune du Pilat", "Dune of Pilat"),
      PictureView("etretat", PictureKind.Beaches, "Étretat", "Étretat"),
      PictureView("stguirec", PictureKind.Beaches, "Saint-Guirec", "Saint-Guirec"),
      PictureView("sables", PictureKind.Beaches, "Les Sables-d’Olonne", "Les Sables-d’Olonne"),
      PictureView("envau", PictureKind.Beaches, "Calanque d’En-Vau", "Calanque d’En-Vau"),
      PictureView("palombaggia", PictureKind.Beaches, "Palombaggia", "Palombaggia"),
      PictureView("saintmalo", PictureKind.Beaches, "Saint-Malo", "Saint-Malo"),
      PictureView("deauville", PictureKind.Beaches, "Deauville", "Deauville"),
      PictureView("wissant", PictureKind.Beaches, "Cap Blanc-Nez", "Cap Blanc-Nez"),
      PictureView("conche", PictureKind.Beaches, "Île de Ré", "Île de Ré"),
      PictureView("luz", PictureKind.Beaches, "Saint-Jean-de-Luz", "Saint-Jean-de-Luz"),
      PictureView("collioure", PictureKind.Beaches, "Collioure", "Collioure"),
      PictureView("cassis", PictureKind.Beaches, "Cassis", "Cassis"),
      PictureView("nice", PictureKind.Beaches, "Nice", "Nice"),
      PictureView("baule", PictureKind.Beaches, "La Baule", "La Baule"),
      PictureView("arcachon", PictureKind.Beaches, "Arcachon", "Arcachon"),
      PictureView("cannes", PictureKind.Beaches, "Cannes", "Cannes"),
      PictureView("pampelonne", PictureKind.Beaches, "Pampelonne", "Pampelonne"),
      PictureView("argeles", PictureKind.Beaches, "Argelès", "Argelès"),
      PictureView("dinard", PictureKind.Beaches, "Dinard", "Dinard"),
      PictureView("touquet", PictureKind.Beaches, "Le Touquet", "Le Touquet"),
      PictureView("salines", PictureKind.Beaches, "Les Salines", "Les Salines"),
      PictureView("boucan", PictureKind.Beaches, "Boucan Canot", "Boucan Canot"),
      PictureView("calvi", PictureKind.Beaches, "Calvi", "Calvi"),
      PictureView("erquy", PictureKind.Beaches, "Erquy", "Erquy"),
      PictureView("landes", PictureKind.Beaches, "Côte landaise", "Landes coast"),
      PictureView("basque", PictureKind.Beaches, "Côte basque", "Basque coast"),
      PictureView("charente", PictureKind.Beaches, "Charente", "Charente"),
      PictureView("bretagne", PictureKind.Beaches, "Bretagne sud", "Southern Brittany"),
      PictureView("granit", PictureKind.Beaches, "Granit rose", "Pink granite"),
      PictureView("fleurie", PictureKind.Beaches, "Côte fleurie", "Côte Fleurie"),
      PictureView("opale", PictureKind.Beaches, "Côte d’Opale", "Opal Coast"),
      PictureView("languedoc", PictureKind.Beaches, "Languedoc", "Languedoc"),
      PictureView("azur", PictureKind.Beaches, "Côte d’Azur", "French Riviera"),
      PictureView("corse", PictureKind.Beaches, "Corse", "Corsica"),
      PictureView("reunion", PictureKind.Beaches, "La Réunion", "La Réunion"),
      PictureView("tropical", PictureKind.Beaches, "Antilles", "French Antilles"),
      PictureView("sand", PictureKind.Beaches, "Grande plage", "Wide beach"),
      PictureView("cliff", PictureKind.Beaches, "Falaises", "Cliffs"),
      PictureView("cove", PictureKind.Beaches, "Calanque", "Calanque"),
      PictureView("town", PictureKind.Beaches, "Front de mer", "Sea front"),
      PictureView("chamonix", PictureKind.Mountains, "Mont Blanc", "Mont Blanc"),
      PictureView("la-grave", PictureKind.Mountains, "La Meije", "La Meije"),
      PictureView("la-clusaz", PictureKind.Mountains, "Les Aravis", "The Aravis"),
      PictureView("gavarnie", PictureKind.Mountains, "Gavarnie", "Gavarnie"),
      PictureView("gresse-en-vercors", PictureKind.Mountains, "Mont Aiguille", "Mont Aiguille"),
      PictureView("mont-dore", PictureKind.Mountains, "Puy de Sancy", "Puy de Sancy"),
      PictureView("la-mongie", PictureKind.Mountains, "Pic du Midi", "Pic du Midi"),
      PictureView("avoriaz", PictureKind.Mountains, "Avoriaz", "Avoriaz"),
      PictureView("tignes", PictureKind.Mountains, "Tignes", "Tignes"),
      PictureView("alpe-d-huez", PictureKind.Mountains, "Alpe d’Huez", "Alpe d’Huez"),
      PictureView("le-lioran", PictureKind.Mountains, "Le Lioran", "Le Lioran"),
      PictureView("la-bresse", PictureKind.Mountains, "Le Hohneck", "Le Hohneck"),
      PictureView("la-plagne", PictureKind.Mountains, "La Plagne", "La Plagne"),
      PictureView("les-arcs", PictureKind.Mountains, "Les Arcs", "Les Arcs"),
      PictureView("val-thorens", PictureKind.Mountains, "Val Thorens", "Val Thorens"),
      PictureView("courchevel", PictureKind.Mountains, "Courchevel", "Courchevel"),
      PictureView("les-deux-alpes", PictureKind.Mountains, "Les Deux Alpes", "Les Deux Alpes"),
      PictureView("serre-chevalier", PictureKind.Mountains, "Serre Chevalier", "Serre Chevalier"),
      PictureView("font-romeu", PictureKind.Mountains, "Font-Romeu", "Font-Romeu"),
      PictureView("saint-lary", PictureKind.Mountains, "Saint-Lary", "Saint-Lary"),
      PictureView("metabief", PictureKind.Mountains, "Mont d’Or", "Mont d’Or"),
      PictureView("super-besse", PictureKind.Mountains, "Super-Besse", "Super-Besse"),
      PictureView("megeve", PictureKind.Mountains, "Megève", "Megève"),
      PictureView("high", PictureKind.Mountains, "Haute montagne", "High mountain"),
      PictureView("forest", PictureKind.Mountains, "Chartreuse", "Chartreuse"),
      PictureView("gentle", PictureKind.Mountains, "Moyenne montagne", "Gentle mountain"),
      PictureView("south", PictureKind.Mountains, "Alpes du Sud", "Southern Alps"),
      PictureView("pyrenees", PictureKind.Mountains, "Pyrénées", "Pyrenees"),
      PictureView("auvergne", PictureKind.Mountains, "Auvergne", "Auvergne"),
      PictureView("jura", PictureKind.Mountains, "Jura", "Jura"),
      PictureView("vosges", PictureKind.Mountains, "Vosges", "Vosges"),
      PictureView("needles", PictureKind.Mountains, "Aiguilles corses", "Corsican needles"),
      PictureView("honfleur", PictureKind.Towns, "Honfleur", "Honfleur"),
      PictureView("bonifacio", PictureKind.Towns, "Bonifacio", "Bonifacio"),
      PictureView("versailles", PictureKind.Towns, "Versailles", "Versailles"),
      PictureView("city", PictureKind.Towns, "Ville", "City"),
      PictureView("village", PictureKind.Towns, "Village", "Village"),
      PictureView("country", PictureKind.Towns, "Campagne", "Countryside"),
    )

  /** What « Tout » opens on: one of each sort. */
  private val FIRST = listOf("etretat", "la-clusaz", "village", "cassis", "chamonix")

  /** The small picture of a view, one that may be chosen or that the app finds for a place. */
  fun thumbOf(file: String): String = "scene/thumb/$file.webp"

  fun of(file: String): PictureView? = ALL.find { it.file == file }

  /** Those of a [kind]; null, all of them. */
  fun of(kind: PictureKind?): List<PictureView> = if (kind != null) ALL.filter { it.kind == kind } else FIRST.mapNotNull(::of) + ALL.filter { it.file !in FIRST }
}
