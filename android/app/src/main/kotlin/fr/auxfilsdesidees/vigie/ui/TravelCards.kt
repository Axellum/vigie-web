package fr.auxfilsdesidees.vigie.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Catalogue
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Travel
import fr.auxfilsdesidees.vigie.data.TravelCard
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.util.Locale

/**
 * The card of a journey of « Ici » at the top of its Accueil (sketch B of the voyage plan): « Bienvenue en Martinique » on
 * arriving, with the time there, the official warnings and what there is around, and a button that gives « Ici » its bell
 * (Android's permission first, as in « Mes lieux »); back home, « Vous êtes rentrés ? » to take that bell away. Nothing
 * when [travel] has no card.
 */
@Composable
internal fun TravelCardView(
  travel: Travel,
  here: FollowedPlace,
  snap: Snapshot,
  nearby: NearbyViewModel,
  viewModel: HomeViewModel,
  hasError: Boolean = false,
) {
  when (travel.card) {
    TravelCard.NONE -> Unit
    TravelCard.WELCOME -> WelcomeCard(travel, here, snap, nearby, viewModel, hasError)
    TravelCard.BACK -> BackCard(travel, viewModel)
  }
}

@Composable
private fun WelcomeCard(
  travel: Travel,
  here: FollowedPlace,
  snap: Snapshot,
  nearby: NearbyViewModel,
  viewModel: HomeViewModel,
  hasError: Boolean,
) {
  val there = travel.there ?: return
  val context = LocalContext.current
  // A build without a Firebase config (the CI's) has no bell at all.
  val canNotify = remember { VigieNotifications.available(context) }
  var denied by rememberSaveable { mutableStateOf(false) }
  val ask =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
      denied = !ok
      if (ok) viewModel.welcomeBell()
    }
  fun alerts() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !VigieNotifications.allowed(context)) {
      ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      denied = false
      viewModel.welcomeBell()
    }
  }
  val p = snap.point
  val now = rememberWallNowUtc()
  val vigilNow = Vigil.effectiveNowUtc(now, Vigil.referenceServerUtc(snap), snap.fetchedAtUtc)
  val stale = Vigil.isStale(snap, vigilNow, hasError)
  val report = Vigil.report(snap.vigilances, vigilNow, stale)
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val place = here.place
  val beaches = reads[NearbyReader.beaches(nearby.baseUrl, place.lat, place.lon).first].of<Catalogue<NearBeach>>()?.items
  val areas = reads[NearbyReader.areas(nearby.baseUrl, place.lat, place.lon).first].of<Catalogue<SkiArea>>()?.items
  val fourth = NearbyBoard.fourth(here.spots.isNotEmpty(), beaches, areas)
  CardFrame {
    Text(Welcome.title(there), color = VigieColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Line(R.drawable.ic_clock, VigieColors.Accent, Welcome.clock(now, p.utcOffsetS, travel.home))
    welcomeVigilText(report)?.let { words ->
      val (icon, tint) =
        when (report.status) {
          Vigil.Status.Warnings -> R.drawable.ic_warning to VigieColors.warning(report.view.level)
          Vigil.Status.LastKnownWarnings ->
            R.drawable.ic_warning to if (report.view.level == "GREEN") VigieColors.Warning else VigieColors.warning(report.view.level)
          Vigil.Status.ExpiredUnknown,
          Vigil.Status.StatusUnknown -> R.drawable.ic_warning to VigieColors.Text3
          Vigil.Status.None -> R.drawable.ic_check to VigieColors.Good
          Vigil.Status.NoSource -> R.drawable.ic_check to VigieColors.Text3
          Vigil.Status.Unread -> R.drawable.ic_warning to VigieColors.Text3
        }
      Line(icon, tint, words)
    }
    Welcome.near(fourth, beaches, areas)?.let { words ->
      Line(if (fourth == NearbyBoard.Fourth.Ski) R.drawable.ic_mountain else R.drawable.ic_umbrella, VigieColors.Accent, words)
    }
    when {
      here.bell != null -> {
        Text(Welcome.alreadyBelled(there), color = VigieColors.Text2, fontSize = 15.sp)
        Quiet(stringResource(R.string.travel_ok), viewModel::welcomeLater)
      }
      canNotify -> {
        Pill(Welcome.alerts(there), ::alerts)
        if (denied) Text(stringResource(R.string.travel_denied), color = VigieColors.Warning, fontSize = 14.sp)
        Quiet(stringResource(R.string.travel_later), viewModel::welcomeLater)
      }
      else -> Quiet(stringResource(R.string.travel_ok), viewModel::welcomeLater)
    }
  }
}

@Composable
private fun BackCard(travel: Travel, viewModel: HomeViewModel) {
  CardFrame {
    Text(stringResource(R.string.travel_back_title), color = VigieColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Text(Welcome.backLine(travel.belled), color = VigieColors.Text2, fontSize = 15.sp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Box(Modifier.weight(1f)) { Pill(stringResource(R.string.travel_back_stop), viewModel::backStop) }
      Box(Modifier.weight(1f)) { Quiet(stringResource(R.string.travel_back_keep), viewModel::backKeep) }
    }
  }
}

@Composable
private fun welcomeVigilText(report: Vigil.Report): String? {
  val english = Locale.getDefault().language == "en"
  return when (report.status) {
    Vigil.Status.None -> stringResource(R.string.welcome_vigil_none)
    Vigil.Status.NoSource -> stringResource(R.string.welcome_vigil_nosource)
    Vigil.Status.Unread -> null
    Vigil.Status.Warnings -> Welcome.vigil(report, english = english)
    Vigil.Status.LastKnownWarnings -> {
      val summary = Welcome.vigil(Vigil.Report(report.view, Vigil.Status.Warnings, emptyList()), english = english).orEmpty()
      stringResource(R.string.welcome_vigil_last_known, summary)
    }
    Vigil.Status.ExpiredUnknown -> stringResource(R.string.welcome_vigil_expired_unknown)
    Vigil.Status.StatusUnknown -> stringResource(R.string.welcome_vigil_status_unknown)
  }
}

/** The amber frame of the sketch, inside the glass card of the head. */
@Composable
private fun CardFrame(content: @Composable () -> Unit) {
  val shape = RoundedCornerShape(16.dp)
  Column(
    Modifier.fillMaxWidth().background(VigieColors.Accent.copy(alpha = 0.08f), shape).border(1.5.dp, VigieColors.Accent, shape).padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    content()
  }
}

@Composable
private fun Line(@DrawableRes icon: Int, tint: Color, text: String) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(8.dp))
    Text(text, color = VigieColors.Text2, fontSize = 15.sp)
  }
}

/** The amber button of the sketch. */
@Composable
private fun Pill(label: String, onClick: () -> Unit) {
  Box(
    Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(22.dp)).background(VigieColors.Accent)
      .clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 10.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, color = VigieColors.OnPill, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
  }
}

/** « Plus tard », « Garder »: the words in amber, no frame. */
@Composable
private fun Quiet(label: String, onClick: () -> Unit) {
  Box(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, color = VigieColors.Accent, fontSize = 15.sp, textAlign = TextAlign.Center)
  }
}
