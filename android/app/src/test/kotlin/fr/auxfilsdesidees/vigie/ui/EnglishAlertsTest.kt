package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.Bell
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.notify.BellSync
import fr.auxfilsdesidees.vigie.notify.Bells
import fr.auxfilsdesidees.vigie.notify.PhoneAccount
import fr.auxfilsdesidees.vigie.notify.PhoneBells
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The alerts and notifications of the app on a phone in English: what the server is told (`lang` while keeping « Ici » as
 * `sentName`), the sync and error messages, and the words of « My alerts » and its sheets. The language is read from the
 * app's resource files ([LangRes]), English then French in each test, so every test fails when the app cannot tell English
 * from French.
 */
class EnglishAlertsTest {
  @Before fun english() = LangRes.english()

  @After fun french() = LangRes.french()

  @Test
  fun `bells send the app language to the server and keep Ici as sent name`() {
    val here = FollowedPlace(Place("", 14.44, -60.88, here = true), emptyList(), bell = Bell.ORANGE)
    val en = Json.parseToJsonElement(Bells.body("tok", "Europe/Paris", listOf(here))).jsonObject
    assertEquals("en", en["lang"]!!.jsonPrimitive.content)
    assertEquals("Ici", en["places"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
    assertEquals("en", PhoneAccount.appLang())
    LangRes.french()
    val fr = Json.parseToJsonElement(Bells.body("tok", "Europe/Paris", listOf(here))).jsonObject
    assertEquals("fr", fr["lang"]!!.jsonPrimitive.content)
    assertEquals("Ici", fr["places"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
    assertEquals("fr", PhoneAccount.appLang())
  }

  @Test
  fun `bell sync messages speak English and keep the exact French`() {
    assertEquals("The Vigie server does not compute rain alerts yet.", BellSync.NOT_YET)
    assertEquals("The Vigie server refused these rain alerts.", BellSync.REFUSED)
    assertEquals("The alerts could not be sent. Will try again later.", BellSync.FAILED)
    assertEquals(
      "The Vigie server does not compute activity slots or fresh snow yet: only rain alerts are active.",
      BellSync.TARGETS_NOT_YET,
    )
    assertEquals("The Vigie server does not compute gusts or hail yet: these alerts are waiting.", BellSync.GUSTS_NOT_YET)
    assertEquals("The Vigie server does not compute aurora alerts yet: these alerts are waiting.", BellSync.AURORA_NOT_YET)
    assertEquals(
      "The Vigie server does not compute gusts, hail or aurora yet: these alerts are waiting.",
      BellSync.GUSTS_AURORA_NOT_YET,
    )
    assertEquals(
      "The Vigie server does not compute gusts, hail, aurora, activity slots or fresh snow yet: only rain alerts are active.",
      BellSync.ONLY_RAIN,
    )
    LangRes.french()
    assertEquals("Le serveur de Vigie ne calcule pas encore les alertes de pluie.", BellSync.NOT_YET)
    assertEquals("Le serveur de Vigie a refusé ces alertes de pluie.", BellSync.REFUSED)
    assertEquals("Les alertes n'ont pas pu être transmises. Nouvel essai plus tard.", BellSync.FAILED)
    assertEquals(
      "Le serveur de Vigie ne calcule pas encore les créneaux ni la neige fraîche : seules les alertes de pluie sont actives.",
      BellSync.TARGETS_NOT_YET,
    )
    assertEquals("Le serveur de Vigie ne calcule pas encore les rafales ni la grêle : ces alertes attendent.", BellSync.GUSTS_NOT_YET)
    assertEquals("Le serveur de Vigie ne calcule pas encore les aurores : ces alertes attendent.", BellSync.AURORA_NOT_YET)
    assertEquals(
      "Le serveur de Vigie ne calcule pas encore les rafales, la grêle ni les aurores : ces alertes attendent.",
      BellSync.GUSTS_AURORA_NOT_YET,
    )
    assertEquals(
      "Le serveur de Vigie ne calcule pas encore les rafales, la grêle, les aurores, les créneaux ni la neige fraîche : seules les " +
        "alertes de pluie sont actives.",
      BellSync.ONLY_RAIN,
    )
  }

  @Test
  fun `phone bell error messages speak English and keep the exact French`() {
    assertEquals("This build of the app does not receive notifications.", PhoneBells.noFirebase())
    assertEquals("The Vigie server cannot take any more phones for now.", PhoneBells.describe(ApiException(503)))
    assertEquals("Too many attempts at once: try again in an hour.", PhoneBells.describe(ApiException(429)))
    assertEquals("The Vigie server does not send notifications yet.", PhoneBells.describe(ApiException(404)))
    assertEquals("The Vigie server answered with an error (500).", PhoneBells.describe(ApiException(500)))
    assertEquals("No answer from the Vigie server. Will try again later.", PhoneBells.describe(IOException("down")))
    assertEquals("Notifications could not be set up. Will try again later.", PhoneBells.describe(IllegalStateException("bad")))
    LangRes.french()
    assertEquals("Cette version de l'appli ne reçoit pas de notification.", PhoneBells.noFirebase())
    assertEquals("Le serveur de Vigie ne peut plus prendre de téléphone pour l'instant.", PhoneBells.describe(ApiException(503)))
    assertEquals("Trop d'essais d'un coup : réessayez dans une heure.", PhoneBells.describe(ApiException(429)))
    assertEquals("Le serveur de Vigie n'envoie pas encore de notification.", PhoneBells.describe(ApiException(404)))
    assertEquals("Le serveur de Vigie a répondu une erreur (500).", PhoneBells.describe(ApiException(500)))
    assertEquals("Pas de réponse du serveur de Vigie. Nouvel essai plus tard.", PhoneBells.describe(IOException("down")))
    assertEquals("Les notifications n'ont pas pu être réglées. Nouvel essai plus tard.", PhoneBells.describe(IllegalStateException("bad")))
  }

  @Test
  fun `my alerts screen and rain sheet speak English and keep the exact French`() {
    assertEquals("New alert", AlertSheetWords.newAlertTitle())
    assertEquals("1. What?", AlertSheetWords.qWhat())
    assertEquals("2. Where?", AlertSheetWords.qWhere())
    assertEquals("Where?", AlertSheetWords.qWhere(numbered = false))
    assertEquals("3. How long before?", AlertSheetWords.qRainLead())
    assertEquals("How long before should I alert you?", AlertSheetWords.qRainLead(numbered = false))
    assertEquals("Incoming rain", AlertSheetWords.chipRainSoon())
    assertEquals("Rain stopping", AlertSheetWords.chipRainStop())
    assertEquals("Activity slot", AlertSheetWords.chipSlot())
    assertEquals("Fresh snow", AlertSheetWords.chipSnow())
    assertEquals("Gusts", AlertSheetWords.chipGusts())
    assertEquals("Hail", AlertSheetWords.chipHail())
    assertEquals("Aurora", AlertSheetWords.chipAurora())
    assertEquals("soon", AlertSheetWords.soonBadge())
    assertEquals("Here", AlertSheetWords.hereChip())
    assertEquals("Alert me before rain", AlertSheetWords.rainButtonOff())
    assertEquals("Rain in Lorient", AlertSheetWords.rainSheetTitle("Lorient"))
    assertEquals("This place is no longer followed.", AlertSheetWords.placeGone())
    assertEquals("Create alert", AlertSheetWords.createAlert())
    assertEquals("Alert me", AlertSheetWords.alertAction(exists = false, on = false))
    assertEquals("Keep this setting", AlertSheetWords.alertAction(exists = true, on = true))
    assertEquals("Turn alert back on", AlertSheetWords.alertAction(exists = true, on = false))
    assertEquals("Delete alert", AlertSheetWords.removeAlert())
    assertEquals("Back", AlertSheetWords.back())
    assertEquals("My alerts", AlertSheetWords.myAlertsTitle())
    assertEquals("No alerts yet.", AlertSheetWords.emptyTitle())
    assertTrue(AlertSheetWords.emptyBody().contains("\"New alert\""))
    assertEquals("+ New alert", AlertSheetWords.addAlertButton())
    assertEquals("WHAT THEY SENT · 30 DAYS", AlertSheetWords.historyHeader())
    assertTrue(AlertSheetWords.credits().contains("Météo-France"))
    assertTrue(AlertSheetWords.credits().contains("PIAF"))
    assertTrue(AlertSheetWords.credits().contains("AROME-PI"))
    assertTrue(AlertSheetWords.credits().contains("Copernicus Marine"))
    assertTrue(AlertSheetWords.credits().contains("NOAA (SWPC)"))
    assertEquals("Save this place for rain alerts", AlertSheetWords.rainSave().button)
    assertEquals("rain alerts", AlertSheetWords.rainSave().of)
    assertTrue(AlertSheetWords.saveHereAddPlace("rain alerts").contains("My places and spots"))
    assertTrue(AlertSheetWords.saveHereNoName("rain alerts").contains("\"Here\""))
    assertEquals("Lorient joins your places at today's point: it no longer follows the phone.", AlertSheetWords.saveHereNote("Lorient"))
    assertEquals("\"Here\" follows the phone: Vigie does not track it for rain. Save the place to be alerted.", AlertSheetWords.hereRainNote())
    assertEquals("An alert computed by Vigie, not an official warning.", AlertSheetWords.rainOfficialNote())
    assertEquals("Android does not allow Vigie notifications: the alert was not created.", AlertSheetWords.deniedNote())

    LangRes.french()
    assertEquals("Nouvelle alerte", AlertSheetWords.newAlertTitle())
    assertEquals("1. Quoi ?", AlertSheetWords.qWhat())
    assertEquals("2. Où ?", AlertSheetWords.qWhere())
    assertEquals("Où ?", AlertSheetWords.qWhere(numbered = false))
    assertEquals("3. Combien de temps avant ?", AlertSheetWords.qRainLead())
    assertEquals("Me prévenir combien de temps avant ?", AlertSheetWords.qRainLead(numbered = false))
    assertEquals("Pluie qui arrive", AlertSheetWords.chipRainSoon())
    assertEquals("Pluie qui s'arrête", AlertSheetWords.chipRainStop())
    assertEquals("Créneau d'activité", AlertSheetWords.chipSlot())
    assertEquals("Neige fraîche", AlertSheetWords.chipSnow())
    assertEquals("Rafales", AlertSheetWords.chipGusts())
    assertEquals("Grêle", AlertSheetWords.chipHail())
    assertEquals("Aurores", AlertSheetWords.chipAurora())
    assertEquals("bientôt", AlertSheetWords.soonBadge())
    assertEquals("Ici", AlertSheetWords.hereChip())
    assertEquals("Me prévenir avant la pluie", AlertSheetWords.rainButtonOff())
    assertEquals("Pluie à Lorient", AlertSheetWords.rainSheetTitle("Lorient"))
    assertEquals("Ce lieu n'est plus suivi.", AlertSheetWords.placeGone())
    assertEquals("Créer l'alerte", AlertSheetWords.createAlert())
    assertEquals("Me prévenir", AlertSheetWords.alertAction(exists = false, on = false))
    assertEquals("Garder ce réglage", AlertSheetWords.alertAction(exists = true, on = true))
    assertEquals("Rallumer l'alerte", AlertSheetWords.alertAction(exists = true, on = false))
    assertEquals("Supprimer l'alerte", AlertSheetWords.removeAlert())
    assertEquals("Retour", AlertSheetWords.back())
    assertEquals("Mes alertes", AlertSheetWords.myAlertsTitle())
    assertEquals("Aucune alerte pour l'instant.", AlertSheetWords.emptyTitle())
    assertEquals(
      "Une alerte vous prévient avant la pluie, des fortes rafales, de la grêle ou des aurores à un lieu enregistré, d'un bon " +
        "créneau à un spot, ou de la neige fraîche sur un domaine. Touchez « Me prévenir » sur la pluie d'un lieu, ou « Nouvelle " +
        "alerte ».",
      AlertSheetWords.emptyBody(),
    )
    assertEquals("+ Nouvelle alerte", AlertSheetWords.addAlertButton())
    assertEquals("CE QU'ELLES ONT DIT · 30 JOURS", AlertSheetWords.historyHeader())
    assertTrue(AlertSheetWords.credits().contains("elles ne remplacent pas les vigilances."))
    assertEquals("Enregistrer ce lieu pour être prévenu de la pluie", AlertSheetWords.rainSave().button)
    assertEquals("de la pluie", AlertSheetWords.rainSave().of)
    assertEquals(
      "Ajoutez un lieu dans « Mes lieux et mes spots » pour être prévenu de la pluie.",
      AlertSheetWords.saveHereAddPlace("de la pluie"),
    )
    assertEquals(
      "« Ici » n'a pas encore de nom de ville. Ajoutez le lieu dans « Mes lieux et mes spots » pour être prévenu de la pluie.",
      AlertSheetWords.saveHereNoName("de la pluie"),
    )
    assertEquals("Lorient rejoint vos lieux, à son point d'aujourd'hui : il ne suit plus le téléphone.", AlertSheetWords.saveHereNote("Lorient"))
    assertEquals("« Ici » suit le téléphone : Vigie ne le suit pas pour la pluie. Enregistrez le lieu pour être prévenu.", AlertSheetWords.hereRainNote())
    assertEquals("Une alerte calculée par Vigie, pas une vigilance officielle.", AlertSheetWords.rainOfficialNote())
    assertEquals("Android n'autorise pas les notifications de Vigie : l'alerte n'est pas créée.", AlertSheetWords.deniedNote())
  }

  @Test
  fun `gust, hail, spot, snow and aurora alert sheets speak English with 24-hour times`() {
    assertEquals("What should I alert you about?", GustSheetWords.qWhat())
    assertEquals("Gusts above…", GustSheetWords.gustsLabel())
    assertEquals("in the next 6 hours", GustSheetWords.gustsNote())
    assertEquals("Possible hail", GustSheetWords.hailLabel())
    assertEquals("when the model forecasts hail, even small", GustSheetWords.hailNote())
    assertEquals(
      "\"Here\" follows the phone: Vigie does not track it for gusts or hail. Save the place to be alerted.",
      GustSheetWords.hereNote(),
    )
    assertEquals("Save this place", GustSheetWords.save().button)
    assertEquals("gust and hail alerts", GustSheetWords.save().of)

    assertEquals("The evening before at 19:00", SpotSheetWords.eveningLabel())
    assertEquals("for a slot the next day", SpotSheetWords.eveningNote())
    assertEquals("In the morning at 07:00", SpotSheetWords.morningLabel())
    assertEquals("for a slot the same day", SpotSheetWords.morningNote())
    assertEquals("Slot at Guéthary", SpotSheetWords.slotTitle("Guéthary"))
    assertEquals("3. For which activity?", SpotSheetWords.qActivity(numbered = true))
    assertEquals("For which activity?", SpotSheetWords.qActivity(numbered = false))
    assertEquals("4. When should I alert you?", SpotSheetWords.qWhen(numbered = true))
    assertEquals("When should I alert you?", SpotSheetWords.qWhen(numbered = false))
    assertEquals("Fresh snow at Gourette", SpotSheetWords.snowTitle("Gourette"))
    assertEquals("3. From how much in 48 h?", SpotSheetWords.qSnowAmount(numbered = true))
    assertEquals("From how much in 48 h?", SpotSheetWords.qSnowAmount(numbered = false))
    assertEquals("Follow a spot in the Sea tab (\"Choose spots\") to be alerted for a slot.", SpotSheetWords.noSpotHint())
    assertEquals("Spots could not be loaded. Try again in a moment.", SpotSheetWords.spotsFailed())
    assertEquals("Loading spots…", SpotSheetWords.spotsLoading())
    assertEquals(
      "Star a ski area in the Slopes tab, or tap \"Alert me\" on a ski area, to be alerted for fresh snow.",
      SpotSheetWords.noAreaHint(),
    )
    assertEquals("An alert computed by Vigie: a rule, not safety advice.", SpotSheetWords.ruleNote())
    assertEquals("An alert computed by Vigie from the forecast, not an official bulletin.", SpotSheetWords.snowNote())

    assertEquals("3. When should I alert you?", AuroraSheetWords.qWhen(numbered = true))
    assertEquals("When should I alert you?", AuroraSheetWords.qWhen(numbered = false))
    assertEquals(
      "\"Here\" follows the phone: Vigie does not track it for aurora alerts. Save the place to be alerted.",
      AuroraSheetWords.hereNote(),
    )
    assertEquals("Save this place", AuroraSheetWords.save().button)
    assertEquals("aurora alerts", AuroraSheetWords.save().of)

    LangRes.french()
    assertEquals("Me prévenir de quoi ?", GustSheetWords.qWhat())
    assertEquals("Rafales de plus de…", GustSheetWords.gustsLabel())
    assertEquals("dans les 6 prochaines heures", GustSheetWords.gustsNote())
    assertEquals("Grêle possible", GustSheetWords.hailLabel())
    assertEquals("quand le modèle prévoit de la grêle, même petite", GustSheetWords.hailNote())
    assertEquals(
      "« Ici » suit le téléphone : Vigie ne le suit pas pour les rafales ni la grêle. Enregistrez le lieu pour être prévenu.",
      GustSheetWords.hereNote(),
    )
    assertEquals("Enregistrer ce lieu", GustSheetWords.save().button)
    assertEquals("des rafales et de la grêle", GustSheetWords.save().of)

    assertEquals("La veille à 19 h", SpotSheetWords.eveningLabel())
    assertEquals("pour un créneau du lendemain", SpotSheetWords.eveningNote())
    assertEquals("Le matin à 7 h", SpotSheetWords.morningLabel())
    assertEquals("pour un créneau du jour", SpotSheetWords.morningNote())
    assertEquals("Créneau à Guéthary", SpotSheetWords.slotTitle("Guéthary"))
    assertEquals("3. Pour quelle activité ?", SpotSheetWords.qActivity(numbered = true))
    assertEquals("Pour quelle activité ?", SpotSheetWords.qActivity(numbered = false))
    assertEquals("4. Quand me prévenir ?", SpotSheetWords.qWhen(numbered = true))
    assertEquals("Quand me prévenir ?", SpotSheetWords.qWhen(numbered = false))
    assertEquals("Neige fraîche à Gourette", SpotSheetWords.snowTitle("Gourette"))
    assertEquals("3. À partir de combien en 48 h ?", SpotSheetWords.qSnowAmount(numbered = true))
    assertEquals("À partir de combien en 48 h ?", SpotSheetWords.qSnowAmount(numbered = false))
    assertEquals("Suivez un spot dans l'onglet Mer (« Choisir des spots ») pour être prévenu d'un créneau.", SpotSheetWords.noSpotHint())
    assertEquals("Les spots n'ont pas pu être lus. Réessayez dans un moment.", SpotSheetWords.spotsFailed())
    assertEquals("Lecture des spots…", SpotSheetWords.spotsLoading())
    assertEquals(
      "Gardez un domaine (l'étoile) dans l'onglet Pistes, ou touchez « Me prévenir » sur un domaine, pour être prévenu de la neige fraîche.",
      SpotSheetWords.noAreaHint(),
    )
    assertEquals("Une alerte calculée par Vigie : une règle, pas un conseil de sécurité.", SpotSheetWords.ruleNote())
    assertEquals("Une alerte calculée par Vigie d'après la prévision, pas un bulletin officiel.", SpotSheetWords.snowNote())

    assertEquals("3. Quand me prévenir ?", AuroraSheetWords.qWhen(numbered = true))
    assertEquals("Me prévenir quand ?", AuroraSheetWords.qWhen(numbered = false))
    assertEquals(
      "« Ici » suit le téléphone : Vigie ne le suit pas pour les aurores. Enregistrez le lieu pour être prévenu.",
      AuroraSheetWords.hereNote(),
    )
    assertEquals("Enregistrer ce lieu", AuroraSheetWords.save().button)
    assertEquals("des aurores", AuroraSheetWords.save().of)
  }

  @Test
  fun `cold start and language changes plan channel refresh and server sync including routes`() {
    assertEquals("en", VigieNotifications.currentLang())
    // Cold start FR -> EN with bells or regular routes.
    assertEquals(
      VigieNotifications.LanguageSyncPlan(refreshChannels = true, syncServer = true, persistLang = "en"),
      VigieNotifications.languageSyncPlan(savedLang = "fr", currentLang = "en", hasServerAlerts = true),
    )
    // First start (nothing persisted yet) in EN with server alerts/routes.
    assertEquals(
      VigieNotifications.LanguageSyncPlan(refreshChannels = true, syncServer = true, persistLang = "en"),
      VigieNotifications.languageSyncPlan(savedLang = null, currentLang = "en", hasServerAlerts = true),
    )
    // Unchanged language: no redundant channel refresh or server PUT.
    assertEquals(
      VigieNotifications.LanguageSyncPlan(refreshChannels = false, syncServer = false, persistLang = null),
      VigieNotifications.languageSyncPlan(savedLang = "en", currentLang = "en", hasServerAlerts = true),
    )
    // Language changed with neither bells nor routes: refresh channels and persist, skip server PUT.
    assertEquals(
      VigieNotifications.LanguageSyncPlan(refreshChannels = true, syncServer = false, persistLang = "en"),
      VigieNotifications.languageSyncPlan(savedLang = "fr", currentLang = "en", hasServerAlerts = false),
    )

    LangRes.french()
    assertEquals("fr", VigieNotifications.currentLang())
    assertEquals(
      VigieNotifications.LanguageSyncPlan(refreshChannels = true, syncServer = true, persistLang = "fr"),
      VigieNotifications.languageSyncPlan(savedLang = "en", currentLang = "fr", hasServerAlerts = true),
    )
  }
}
