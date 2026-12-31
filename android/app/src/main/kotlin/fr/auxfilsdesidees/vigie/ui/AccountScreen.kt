package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.crash.CrashAnswer
import fr.auxfilsdesidees.vigie.crash.CrashReports
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.notify.PhoneAccount
import fr.auxfilsdesidees.vigie.notify.PhoneBells
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/**
 * The Vigie account of the phone, the same for every page of the settings that needs it (held by the activity) and read again by the first
 * of them opened: it syncs the token of the notifications, the places and the trips when signed in, without notifications too.
 */
@Composable
internal fun phoneAccount(viewModel: HomeViewModel, routeStore: RouteStore): AccountViewModel {
  val context = LocalContext.current.applicationContext
  val account: AccountViewModel = viewModel {
    AccountViewModel(
      session = PhoneAccount.session(context),
      describe = { err -> PhoneAccount.describe(context, err) },
      localPlaces = viewModel::savedPlaces,
      applyPlaces = viewModel::applyAccountPlaces,
      deviceSecret = { PhoneBells.secret(context) },
      onRemoteRoutes = { list -> routeStore.replaceAll(list) },
    )
  }
  LaunchedEffect(account) { account.open() }
  return account
}

/** « Compte et confidentialité », in the settings: the account, the crash reports where the app has any to send, and the privacy page of the site. */
@Composable
internal fun AccountScreen(viewModel: HomeViewModel, routeStore: RouteStore, onBack: () -> Unit) {
  val context = LocalContext.current
  val account = phoneAccount(viewModel, routeStore)
  val ui by account.ui.collectAsStateWithLifecycle()
  val canNotify = remember { VigieNotifications.available(context) }
  SettingsPage(R.string.settings_account, onBack) {
    AccountSection(
      ui = ui,
      canNotify = canNotify,
      onCredentialSignIn = account::signInWithCredentialManager,
      onStartEmailCode = account::startEmailCode,
      onVerifyEmailCode = account::verifyEmailCode,
      onCancelEmailStep = account::cancelEmailStep,
      onAddPasskey = account::addPasskey,
      onRedeemCode = account::redeemCode,
      onSyncPlaces = account::syncPlacesNow,
      onTestPush = account::testPush,
      onSignOut = account::signOut,
    )

    Section(stringResource(R.string.privacy_title))
    Glass(padding = 4.dp) {
      val uri = LocalUriHandler.current
      val crash = CrashReports.of(context)
      if (crash.offered) {
        val answer by crash.answer.collectAsStateWithLifecycle()
        SwitchRow(stringResource(R.string.crash_send), answer == CrashAnswer.Yes, onChange = crash::answer)
        for (line in listOf(R.string.crash_hint, R.string.crash_what, R.string.crash_settings)) {
          Text(stringResource(line), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp))
        }
        RowRule()
      }
      LinkRow(stringResource(R.string.privacy_page)) { openHttpsUri(uri, PRIVACY_URL) }
    }
  }
}
