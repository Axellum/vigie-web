package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.util.Locale
import java.util.TimeZone

/**
 * The banner of the Accueil (sketch A, chosen by the author): the highest official warning of the place, the names of its
 * phenomena, until when, « +1 » when others are in force; touched, it opens [WarningsScreen]. Without a warning, one
 * discreet line, in the words of the site's widget. When data is stale or offline, never claims green all-clear. [unfolded]: the
 * details show under the banner ([TownWarnings]) and a touch folds them. [onOpen] null: there is nothing more to see.
 */
@Composable
internal fun WarningBanner(
  report: Vigil.Report,
  nowUtc: Long,
  offsetS: Int,
  readTime: String? = null,
  unfolded: Boolean = false,
  onOpen: (() -> Unit)?,
) {
  val view = report.view
  when (report.status) {
    Vigil.Status.None -> {
      StatusLine(R.drawable.ic_check, VigieColors.Good, stringResource(R.string.vigil_none))
      return
    }
    Vigil.Status.NoSource -> {
      StatusLine(R.drawable.ic_check, VigieColors.Text3, stringResource(R.string.vigil_nosource))
      return
    }
    Vigil.Status.Unread -> {
      StatusLine(R.drawable.ic_warning, VigieColors.Text3, stringResource(R.string.vigil_unread))
      return
    }
    Vigil.Status.ExpiredUnknown,
    Vigil.Status.StatusUnknown -> {
      val text =
        when {
          report.status == Vigil.Status.ExpiredUnknown && readTime != null ->
            stringResource(R.string.vigil_expired_unknown, readTime)
          report.status == Vigil.Status.StatusUnknown && readTime != null ->
            stringResource(R.string.vigil_stale_unknown, readTime)
          else -> stringResource(R.string.vigil_unknown_short)
        }
      val shape = RoundedCornerShape(22.dp)
      val label = stringResource(if (unfolded) R.string.vigil_hide else R.string.vigil_open)
      Column(
        Modifier.fillMaxWidth()
          .clip(shape)
          .background(VigieColors.Glass)
          .border(1.5.dp, VigieColors.GlassBorder, shape)
          .then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClick = onOpen).semantics { contentDescription = label } else Modifier)
          .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.size(20.dp))
          Spacer(Modifier.width(8.dp))
          Text(text, color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
          if (onOpen != null) Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.padding(start = 6.dp).size(18.dp).rotate(if (unfolded) 90f else 0f))
        }
        if (report.expired.isNotEmpty()) {
          val labels = report.expired.map(Vigil::bannerLabel).distinct().joinToString(" · ")
          Text(
            labels,
            color = VigieColors.Text3,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 28.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      return
    }
    Vigil.Status.Warnings,
    Vigil.Status.LastKnownWarnings -> Unit
  }
  val color = VigieColors.warning(view.level)
  val shape = RoundedCornerShape(22.dp)
  val until = Vigil.moment(view, nowUtc, offsetS) ?: stringResource(R.string.vigil_no_end)
  val label = stringResource(if (unfolded) R.string.vigil_hide else R.string.vigil_open)
  Column(
    Modifier.fillMaxWidth()
      .clip(shape)
      .background(VigieColors.Glass)
      .background(color.copy(alpha = 0.16f))
      .border(1.5.dp, color, shape)
      .clickable(enabled = onOpen != null, role = Role.Button) { onOpen?.invoke() }
      .semantics { contentDescription = label }
      .padding(horizontal = 14.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
      Spacer(Modifier.width(8.dp))
      Text(Vigil.levelTitle(view.level), color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
      Spacer(Modifier.width(8.dp))
      // The end of the warning goes on a second line rather than losing its hour (« until tomorrow 16:00 » on a 360 dp phone).
      Text(
        until,
        color = VigieColors.Text2,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.End,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
    }
    Row(Modifier.padding(start = 28.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(
        view.labels.joinToString(" · "),
        color = VigieColors.Text,
        style = MaterialTheme.typography.bodyLarge,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (view.more > 0) {
        Spacer(Modifier.width(8.dp))
        Text(
          "+${view.more}",
          color = VigieColors.Text,
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
          modifier = Modifier.background(VigieColors.Ink.copy(alpha = 0.14f), RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 2.dp),
        )
      }
      Spacer(Modifier.width(6.dp))
      Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.size(18.dp).rotate(if (unfolded) 90f else 0f))
    }
    if (report.status == Vigil.Status.LastKnownWarnings) {
      val note = if (readTime != null) stringResource(R.string.vigil_last_known, readTime) else stringResource(R.string.vigil_last_known_short)
      Text(note, color = VigieColors.Text2, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 28.dp))
    }
  }
}

/**
 * The official warnings of a town, over its weather in the sheet of the map: the banner of the Accueil ([WarningBanner]). The town is not
 * a place followed, so it has no page of its own: a touch unfolds the warnings under the banner, with their sources. [warnings] null: they
 * could not be read. [weatherUtc]: the server's time of the weather they came with, for warnings it did not date (0: none).
 * [fetchedAtUtc]: the phone's clock at the read.
 */
@Composable
internal fun TownWarnings(key: String, warnings: Vigilances?, weatherUtc: Long, offsetS: Int, fetchedAtUtc: Long) {
  val ref = warnings?.serverUtc?.takeIf { it > 0L } ?: weatherUtc
  val now = Vigil.effectiveNowUtc(rememberWallNowUtc(), ref, fetchedAtUtc)
  val off = offsetS
  val read = Vigil.readUtc(warnings, ref, now)
  val report = Vigil.report(warnings, now, Vigil.isStale(read, now, warnings?.kept == true))
  val cards = Vigil.credited(report)
  var open by rememberSaveable(key) { mutableStateOf(false) }
  val told = Vigil.toldUtc(report, read)
  val readTime = if (told > 0L) Words.readTime(told, now, off) else null
  WarningBanner(report, now, off, readTime, unfolded = open && cards.isNotEmpty(), onOpen = if (cards.isEmpty()) null else ({ open = !open }))
  if (!open || cards.isEmpty()) return
  cards.forEach { WarningCard(it, now, off, expired = report.status == Vigil.Status.ExpiredUnknown) }
  Credits(stringResource(R.string.vigil_credit_short, Vigil.issuers(cards)))
  Vigil.fullCredits(cards, warnings?.disclaimer, off).forEach { Credits(it) }
}

/**
 * Under the words of a read that failed, on the pages of a place without any weather to show: « Réessayer », or that it is read again,
 * then its official warnings when they were read all the same ([WarningsAlone]).
 */
@Composable
internal fun FailedFoot(state: HomeState.Failed, onRetry: () -> Unit) {
  if (state.refreshing) Text(stringResource(R.string.refreshing), color = VigieColors.Text3)
  else TextButton(onClick = onRetry) { Text(stringResource(R.string.retry), color = VigieColors.Accent) }
  state.warnings?.let { WarningsAlone(state.at?.pointKey.orEmpty(), it, it.fetchedAtUtc ?: 0L) }
}

/**
 * [TownWarnings] of a place whose weather could not be read. The weather gives the clock of the place: without it their hours are those of
 * the phone, and a line says so.
 */
@Composable
internal fun WarningsAlone(key: String, warnings: Vigilances?, fetchedAtUtc: Long) {
  val offsetS = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    TownWarnings(key, warnings, 0L, offsetS, fetchedAtUtc)
    if (!warnings?.items.isNullOrEmpty()) Credits(stringResource(R.string.vigil_phone_time))
  }
}

/** When the weather of [state] was read, or why it is not of now ([read]), with « Réessayer » once a read failed. */
@Composable
private fun ReadLine(state: HomeState.Ready, read: ReadNote, onRetry: () -> Unit) {
  if (read.text.isNotEmpty() || (state.error != null && !state.refreshing)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      if (read.text.isNotEmpty()) {
        Text(read.text, color = read.color, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
      } else {
        Spacer(Modifier.weight(1f))
      }
      if (state.error != null && !state.refreshing) {
        TextButton(onClick = onRetry) { Text(stringResource(R.string.retry), color = VigieColors.Accent) }
      }
    }
  }
}

/** « Dernière vigilance connue (données de 14 h 05) · état actuel non vérifié »; [inset] as [StatusLine]. */
@Composable
internal fun LastKnownLine(readTime: String?, inset: Dp = 4.dp) =
  StatusLine(R.drawable.ic_warning, VigieColors.Warning, if (readTime != null) stringResource(R.string.vigil_last_known, readTime) else stringResource(R.string.vigil_last_known_short), inset)

@Composable
private fun StatusLine(icon: Int, tint: Color, text: String, inset: Dp = 4.dp) {
  Row(Modifier.padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically) {
    Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(8.dp))
    Text(text, color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
  }
}

/**
 * « Vigilances à X »: every official warning of the place shown, the strongest first, each with its period, where it
 * applies, the issuer's bulletin (folded) and its advice, then the sources as the issuers word them.
 */
@Composable
internal fun WarningsScreen(viewModel: HomeViewModel, onBack: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val followed = app.choices.currentPlace
  SkyPage {
    Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), tint = VigieColors.Text) }
      Text(
        followed?.place?.name?.ifBlank { null }?.let { stringResource(R.string.vigil_title, Words.at(it)) } ?: stringResource(R.string.vigil_title_here),
        color = VigieColors.Text,
        style = MaterialTheme.typography.headlineSmall,
      )
    }
    val state = followed?.let { app.stateOf(it) } ?: HomeState.Loading
    when (state) {
      HomeState.Loading -> {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          CircularProgressIndicator(color = VigieColors.Accent, modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
          Text(stringResource(R.string.loading), color = VigieColors.Text2)
        }
        return@SkyPage
      }
      is HomeState.Failed -> {
        Text(state.message, color = VigieColors.Warning, style = MaterialTheme.typography.bodyMedium)
        FailedFoot(state, viewModel::refresh)
        return@SkyPage
      }
      is HomeState.Ready -> Unit
    }
    val snap = state.snapshot
    val wallNowUtc = rememberWallNowUtc()
    val now = Vigil.nowUtc(snap, wallNowUtc)
    val off = snap.point.utcOffsetS
    val stale = Vigil.isStale(snap, now, state.warningsFailed)
    val report = Vigil.report(snap.vigilances, now, stale)
    val view = report.view
    val ref = Vigil.readUtc(snap, now)
    val readTime = if (ref > 0L) Words.readTime(ref, now, off) else null
    val read = readNote(state, wallNowUtc)
    // Read without the weather, the warnings have their own time; that of the weather, and why it is not of now, go with the dangers it told of.
    val alone = state.failed && !state.warningsFailed
    if (!alone) ReadLine(state, read, viewModel::refresh)
    else if (ref > 0L) Text(stringResource(R.string.read_at, Words.clock(ref, off)), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
    when (report.status) {
      Vigil.Status.Warnings -> Unit
      // In an answer of now, each warning only still known says so itself ([WarningCard]).
      Vigil.Status.LastKnownWarnings -> if (stale) LastKnownLine(readTime)
      Vigil.Status.ExpiredUnknown -> {
        val note = if (readTime != null) stringResource(R.string.vigil_expired_unknown, readTime) else stringResource(R.string.vigil_unknown_short)
        StatusLine(R.drawable.ic_warning, VigieColors.Text3, note)
      }
      Vigil.Status.StatusUnknown -> {
        val note = if (readTime != null) stringResource(R.string.vigil_stale_unknown, readTime) else stringResource(R.string.vigil_unknown_short)
        StatusLine(R.drawable.ic_warning, VigieColors.Text3, note)
      }
      Vigil.Status.None,
      Vigil.Status.NoSource,
      Vigil.Status.Unread -> WarningBanner(report, now, off, readTime) {}
    }
    if (report.status == Vigil.Status.Warnings) PageSentence(PageWords.warnings(view.live.filter { it.keptUtc == null }, view.level, now))
    view.live.forEach { WarningCard(it, now, off) }
    if (report.status == Vigil.Status.ExpiredUnknown) {
      report.expired.forEach { WarningCard(it, now, off, expired = true) }
    }
    val hazardReport = HazardCoverage.assess(snap.point)
    BlockTitle(stringResource(R.string.hazard_section_title))
    if (alone) ReadLine(state, read, viewModel::refresh)
    val hazardView = hazardPresentation(hazardReport)
    StatusLine(hazardView.icon, hazardView.tint, hazardView.text)
    val shown = Vigil.credited(report)
    if (shown.isNotEmpty()) {
      // One short French line, as the Home Assistant card writes it; the issuers' own credits (in English, with the date of
      // their last update) stay one touch away, word for word but for that date.
      BlockTitle(stringResource(R.string.vigil_sources))
      Credits(stringResource(R.string.vigil_credit_short, Vigil.issuers(shown)))
      val full = Vigil.fullCredits(shown, snap.vigilances?.disclaimer, off)
      if (full.isNotEmpty()) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        TextLink(stringResource(if (expanded) R.string.vigil_credit_fold else R.string.vigil_credit_full)) { expanded = !expanded }
        if (expanded) full.forEach { Credits(it) }
      }
    }
  }
}

/**
 * One warning: its level and phenomenon, its period, where, that it is only the last known when its source is silent, the bulletin folded under « Lire le bulletin », in the app's
 * language when the issuer published it ([Vigilance.inAppLanguage]).
 */
@Composable
private fun WarningCard(warning: Vigilance, nowUtc: Long, offsetS: Int, expired: Boolean = false) {
  val w = warning.inAppLanguage()
  val color = VigieColors.warning(w.level)
  val barColor = if (expired) VigieColors.Text3 else color
  var open by rememberSaveable(w.id) { mutableStateOf(false) }
  Glass {
    Row(Modifier.height(IntrinsicSize.Min)) {
      Box(Modifier.width(4.dp).fillMaxHeight().background(barColor, RoundedCornerShape(2.dp)))
      Spacer(Modifier.width(12.dp))
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            Vigil.levelShort(w.level),
            color = VigieColors.OnPill,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.background(color, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
          )
          Spacer(Modifier.width(10.dp))
          Text(Vigil.label(w), color = VigieColors.Text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
          if (expired) {
            Spacer(Modifier.width(8.dp))
            Text(
              stringResource(R.string.vigil_expired_tag),
              color = VigieColors.Text2,
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
              modifier = Modifier.background(VigieColors.Ink.copy(alpha = 0.12f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
          }
        }
        Text(Vigil.period(w, nowUtc, offsetS), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
        Vigil.where(w)?.let { Text(it, color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium) }
        w.keptUtc?.let { LastKnownLine(Words.readTime(it, nowUtc, offsetS), inset = 0.dp) }
        val description = w.description?.trim()?.takeIf { it.isNotEmpty() }
        if (description != null) {
          Text(
            if (open) description else excerpt(description),
            color = VigieColors.Text2,
            style = MaterialTheme.typography.bodyMedium,
          )
          if (open && !w.instruction.isNullOrBlank()) {
            Text(stringResource(R.string.vigil_advice), color = VigieColors.Text, style = MaterialTheme.typography.titleSmall)
            Text(w.instruction.trim(), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
          }
          if (description.length > EXCERPT || !w.instruction.isNullOrBlank()) {
            TextLink(stringResource(if (open) R.string.vigil_fold else R.string.vigil_read)) { open = !open }
          }
        }
        w.web?.takeIf(::isSafeHttpsUri)?.let { url ->
          val uri = LocalUriHandler.current
          TextLink(url.substringAfter("://").substringBefore('/')) { openHttpsUri(uri, url) }
        }
      }
    }
  }
}

private const val EXCERPT = 220

/** The start of a bulletin, cut at a word. */
private fun excerpt(s: String): String {
  if (s.length <= EXCERPT) return s
  val cut = s.lastIndexOf(' ', EXCERPT).takeIf { it > EXCERPT / 2 } ?: EXCERPT
  return s.substring(0, cut).trimEnd(',', ';', ':', ' ') + "…"
}

@Composable
private fun TextLink(text: String, onClick: () -> Unit) {
  Text(
    text,
    color = VigieColors.Accent,
    style = MaterialTheme.typography.titleSmall,
    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 40.dp).padding(vertical = 10.dp),
  )
}

internal class HazardCoveragePresentation(val icon: Int, val tint: Color, val text: String)

@Composable
internal fun hazardPresentation(report: HazardCoverage.Report): HazardCoveragePresentation {
  val levelWord =
    when (report.alertLevel) {
      "YELLOW" -> stringResource(R.string.hazard_level_yellow)
      "ORANGE" -> stringResource(R.string.hazard_level_orange)
      "RED" -> stringResource(R.string.hazard_level_red)
      else -> report.alertLevel.orEmpty()
    }
  val ok = report.sourcesOk
  val total = report.sourcesTotal
  val hasCounts = ok != null && total != null
  return when (report.status) {
    HazardCoverage.Status.Complete ->
      when {
        report.isAllClear ->
          HazardCoveragePresentation(
            icon = R.drawable.ic_check,
            tint = VigieColors.Good,
            text =
              if (hasCounts) stringResource(R.string.hazard_complete_clear_counts, ok, total)
              else stringResource(R.string.hazard_complete_clear),
          )
        report.hasElevatedAlert ->
          HazardCoveragePresentation(
            icon = R.drawable.ic_warning,
            tint = VigieColors.warning(report.alertLevel),
            text =
              if (hasCounts) stringResource(R.string.hazard_complete_level_counts, levelWord, ok, total)
              else stringResource(R.string.hazard_complete_level, levelWord),
          )
        else -> HazardCoveragePresentation(R.drawable.ic_warning, VigieColors.Text3, stringResource(R.string.hazard_unverified))
      }
    HazardCoverage.Status.Partial -> {
      val base =
        if (hasCounts) stringResource(R.string.hazard_partial_counts, ok, total)
        else stringResource(R.string.hazard_partial)
      val text = if (report.hasElevatedAlert) stringResource(R.string.hazard_with_level, base, levelWord) else base
      val tint = if (report.hasElevatedAlert) VigieColors.warning(report.alertLevel) else VigieColors.Warning
      HazardCoveragePresentation(R.drawable.ic_warning, tint, text)
    }
    HazardCoverage.Status.Unavailable -> {
      val text =
        when {
          report.hasElevatedAlert && hasCounts ->
            stringResource(R.string.hazard_unavailable_alert_counts, ok, total, levelWord)
          report.hasElevatedAlert ->
            stringResource(R.string.hazard_unavailable_alert, levelWord)
          hasCounts ->
            stringResource(R.string.hazard_unavailable_counts, ok, total)
          else ->
            stringResource(R.string.hazard_unavailable)
        }
      val tint = if (report.hasElevatedAlert) VigieColors.warning(report.alertLevel) else VigieColors.Text3
      HazardCoveragePresentation(R.drawable.ic_warning, tint, text)
    }
    HazardCoverage.Status.Unknown -> {
      val base = stringResource(R.string.hazard_unverified)
      val text = if (report.hasElevatedAlert) stringResource(R.string.hazard_with_level, base, levelWord) else base
      val tint = if (report.hasElevatedAlert) VigieColors.warning(report.alertLevel) else VigieColors.Text3
      HazardCoveragePresentation(R.drawable.ic_warning, tint, text)
    }
  }
}

@Composable
internal fun HazardNotice(report: HazardCoverage.Report, onClick: () -> Unit) {
  val view = hazardPresentation(report)
  val shape = RoundedCornerShape(12.dp)
  Row(
    Modifier.fillMaxWidth()
      .clip(shape)
      .background(VigieColors.Glass)
      .border(1.dp, VigieColors.GlassBorder, shape)
      .clickable(role = Role.Button, onClick = onClick)
      .padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(view.icon), contentDescription = null, tint = view.tint, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(8.dp))
    Text(view.text, color = VigieColors.Text2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    Spacer(Modifier.width(6.dp))
    Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.size(16.dp))
  }
}

/** The title of a block outside the boards: their grey capitals ([fr.auxfilsdesidees.vigie.ui.board.SectionHeader]). */
@Composable
internal fun BlockTitle(text: String) {
  Text(text.uppercase(Lang.pick(Locale.FRENCH, Locale.ENGLISH)), color = VigieColors.Text3, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.06.em, modifier = Modifier.padding(top = 6.dp))
}
