package fr.auxfilsdesidees.vigie

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.AppData
import fr.auxfilsdesidees.vigie.data.BeachReader
import fr.auxfilsdesidees.vigie.data.KeptNearby
import fr.auxfilsdesidees.vigie.data.PointGate
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.VigieRepository
import java.io.IOException
import fr.auxfilsdesidees.vigie.notify.PhoneBells
import fr.auxfilsdesidees.vigie.ui.AlertsScreen
import fr.auxfilsdesidees.vigie.ui.BellLink
import fr.auxfilsdesidees.vigie.ui.HomeViewModel
import fr.auxfilsdesidees.vigie.ui.Locator
import fr.auxfilsdesidees.vigie.ui.NearbyViewModel
import fr.auxfilsdesidees.vigie.ui.SeaViewModel
import fr.auxfilsdesidees.vigie.ui.SettingsScreen
import fr.auxfilsdesidees.vigie.ui.VigieApp
import fr.auxfilsdesidees.vigie.ui.WarningsScreen
import fr.auxfilsdesidees.vigie.ui.map.SeaMapScreen
import fr.auxfilsdesidees.vigie.ui.map.SeaMapViewModel
import fr.auxfilsdesidees.vigie.widget.WidgetRefresh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Five destinations: the tabs ([Main]), the page « Mes lieux et mes spots » ([Settings]), the official warnings of the
 * place shown ([WarningsPage]), the sea map ([MapPage]), which opens on the place shown, and « Mes alertes » ([AlertsPage]). One view model for all, held by the activity, so a choice made in the settings is
 * on the tabs when the user comes back. Instant, by taste.
 *
 * [placeAsked] is the place a widget or a notification was touched for: the tabs come back and show it (with its warnings
 * for a bell's notification, its Détails for a rain notification), then it is cleared. Each time the app comes to the front, the place « Ici » goes where the phone is
 * (with the permission already given: it is never asked here).
 */
@Composable
fun MainNavigation(baseUrl: String, siteUrl: String, placeAsked: MutableStateFlow<Asked?>) {
  val context = LocalContext.current.applicationContext
  val viewModel: HomeViewModel = viewModel {
    HomeViewModel(
      AppData.repository(context, baseUrl, siteUrl),
      AppData.places(context),
      // The widgets show what the app reads: a new read or a place removed redraws them.
      onChange = { WidgetRefresh.redraw(context) },
      bellLink = BellLink({ PhoneBells.run(context) }, { PhoneBells.test(context) }, { PhoneBells.alerts(context) }),
      phone = { if (Locator.granted(context)) Locator.locate(context)?.let { it.latitude to it.longitude } else null },
      initialForceRefresh = placeAsked.value?.fromNotification == true,
      describeError = { err ->
        when (err) {
          is ApiException -> context.getString(R.string.error_server_status, err.status)
          is IOException -> context.getString(R.string.error_network)
          else -> context.getString(R.string.error_unreadable)
        }
      },
    )
  }
  LifecycleStartEffect(viewModel) {
    viewModel.followPhone()
    if (placeAsked.value == null) viewModel.refreshIfStale()
    onStopOrDispose {}
  }

  // The beaches of the Sea page, read when it shows one.
  val sea: SeaViewModel = viewModel { SeaViewModel(AppData.beaches(context, baseUrl)) }
  // The Plages and Pistes tab, where the fourth tab is not « Mer »: its reads on a share of `/v1/point` of their own, three a minute.
  val nearby: NearbyViewModel = viewModel { NearbyViewModel(AppData.nearby(context, baseUrl), KeptNearby(AppData.settings(context))) }
  // The sea map: its base map read once, its pins again when it opens after ten minutes; its search of towns is the site's.
  // Its sheets read `/v1/point` (a town's weather, a beach's water) on a share of their own, four a minute.
  val seaMap: SeaMapViewModel = viewModel {
    val places = AppData.repository(context, baseUrl, siteUrl)
    val gate = PointGate()
    SeaMapViewModel(
      SeaMapReader(baseUrl, siteUrl, gate, styles = AppData.mapStyles(context), io = Dispatchers.IO, copies = AppData.mapCopies(context)),
      { q -> places.searchPlaces(q).first },
      BeachReader(baseUrl, fetch = gate.gated(VigieRepository::httpGet)),
      kept = AppData.settings(context),
    )
  }
  val backStack = rememberNavBackStack(Main)
  val instant = { EnterTransition.None togetherWith ExitTransition.None }
  val asked by placeAsked.collectAsStateWithLifecycle()
  LaunchedEffect(asked) {
    val place = asked ?: return@LaunchedEffect
    place.key?.let { viewModel.show(it, refresh = place.fromNotification) }
    while (backStack.size > 1) backStack.removeLastOrNull()
    if (place.warnings) backStack.add(WarningsPage)
    if (place.rain) viewModel.askDetails()
    place.spot?.let {
      sea.askSpot(it)
      viewModel.askSea()
    }
    place.area?.let {
      nearby.askArea(it)
      viewModel.askSea()
    }
    if (place.alerts) backStack.add(AlertsPage)
    placeAsked.value = null
  }

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    transitionSpec = { instant() },
    popTransitionSpec = { instant() },
    predictivePopTransitionSpec = { instant() },
    entryProvider =
      entryProvider {
        entry<Main> {
          VigieApp(
            viewModel,
            sea,
            nearby,
            onSettings = { backStack.add(Settings) },
            onWarnings = { backStack.add(WarningsPage) },
            onMap = { backStack.add(MapPage) },
            onAlerts = { backStack.add(AlertsPage) },
          )
        }
        entry<Settings> { SettingsScreen(viewModel, nearby) { backStack.removeLastOrNull() } }
        entry<WarningsPage> { WarningsScreen(viewModel) { backStack.removeLastOrNull() } }
        entry<MapPage> { SeaMapScreen(seaMap, viewModel, nearby) { backStack.removeLastOrNull() } }
        entry<AlertsPage> { AlertsScreen(viewModel, nearby) { backStack.removeLastOrNull() } }
      },
  )
}
