package fr.auxfilsdesidees.vigie.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Bell
import fr.auxfilsdesidees.vigie.notify.AccountProfile
import fr.auxfilsdesidees.vigie.notify.AccountState
import fr.auxfilsdesidees.vigie.notify.AccountSubscription
import fr.auxfilsdesidees.vigie.notify.AndroidCredentials
import fr.auxfilsdesidees.vigie.notify.PhoneAccount
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * The "Compte Vigie" card inside Settings:
 * - Signed out: unified Credential Manager button (Google + passkeys on API 28+) and 6-digit e-mail code flow.
 * - Signed in: account summary, subscription entitlement + gift code redemption, followed zones, optional passkey add,
 *   test notification (when FCM is active), web account shortcut, and sign out.
 */
@Composable
internal fun AccountSection(
  ui: AccountUi,
  canNotify: Boolean,
  onCredentialSignIn: (Context) -> Unit,
  onStartEmailCode: (String) -> Unit,
  onVerifyEmailCode: (String) -> Unit,
  onCancelEmailStep: () -> Unit,
  onAddPasskey: (Context) -> Unit,
  onRedeemCode: (String) -> Unit,
  onSyncPlaces: () -> Unit,
  onTestPush: () -> Unit,
  onSignOut: () -> Unit,
) {
  val context = LocalContext.current
  Section(stringResource(R.string.account_header))
  Glass {
    when (val state = ui.state) {
      AccountState.SignedOut -> SignedOutContent(
        ui = ui,
        context = context,
        onCredentialSignIn = onCredentialSignIn,
        onStartEmailCode = onStartEmailCode,
        onVerifyEmailCode = onVerifyEmailCode,
        onCancelEmailStep = onCancelEmailStep,
      )
      is AccountState.SignedIn -> SignedInContent(
        ui = ui,
        account = state.account,
        canNotify = canNotify,
        context = context,
        onAddPasskey = onAddPasskey,
        onRedeemCode = onRedeemCode,
        onSyncPlaces = onSyncPlaces,
        onTestPush = onTestPush,
        onSignOut = onSignOut,
      )
    }
  }
  Credits(stringResource(R.string.account_privacy))
}

@Composable
private fun SignedOutContent(
  ui: AccountUi,
  context: Context,
  onCredentialSignIn: (Context) -> Unit,
  onStartEmailCode: (String) -> Unit,
  onVerifyEmailCode: (String) -> Unit,
  onCancelEmailStep: () -> Unit,
) {
  var email by rememberSaveable { mutableStateOf("") }
  var code by rememberSaveable { mutableStateOf("") }
  val cfg = ui.config
  val hasGoogle = !cfg?.googleClientId.isNullOrBlank()
  val hasPasskey = AndroidCredentials.supportsPasskeys && (cfg?.passkey == true)
  val hasEmail = cfg == null || cfg.email

  Line(stringResource(R.string.account_intro), VigieColors.Text2)

  if (ui.emailStep != null) {
    Line(stringResource(R.string.account_code_sent, ui.emailStep.email), VigieColors.Text)
    VigieInput(
      value = code,
      onValueChange = { code = it.take(8) },
      label = stringResource(R.string.account_code_label),
      placeholder = "123456",
      keyboardType = KeyboardType.Number,
      enabled = !ui.busy,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      GhostButton(
        label = stringResource(R.string.account_code_verify),
        enabled = !ui.busy && code.filter(Char::isDigit).length == 6,
        modifier = Modifier.weight(1f),
      ) {
        onVerifyEmailCode(code)
      }
      GhostButton(
        label = stringResource(R.string.account_cancel),
        enabled = !ui.busy,
        modifier = Modifier.weight(1f),
        onClick = {
          code = ""
          onCancelEmailStep()
        },
      )
    }
  } else {
    if (hasGoogle || hasPasskey || cfg == null) {
      val primaryLabel =
        when {
          hasGoogle && hasPasskey -> stringResource(R.string.account_signin_google_or_passkey)
          hasGoogle -> stringResource(R.string.account_signin_google)
          hasPasskey -> stringResource(R.string.account_signin_passkey)
          else -> stringResource(R.string.account_signin_google)
        }
      GhostButton(
        label = primaryLabel,
        enabled = !ui.busy,
        onClick = { onCredentialSignIn(context) },
      )
    }
    if (hasEmail) {
      VigieInput(
        value = email,
        onValueChange = { email = it.take(254) },
        label = stringResource(R.string.account_email_label),
        placeholder = "nom@exemple.fr",
        keyboardType = KeyboardType.Email,
        enabled = !ui.busy,
      )
      GhostButton(
        label = stringResource(R.string.account_email_send),
        enabled = !ui.busy && email.contains('@'),
        onClick = {
          code = ""
          onStartEmailCode(email)
        },
      )
    }
  }
  Notes(ui)
}

@Composable
private fun SignedInContent(
  ui: AccountUi,
  account: AccountProfile?,
  canNotify: Boolean,
  context: Context,
  onAddPasskey: (Context) -> Unit,
  onRedeemCode: (String) -> Unit,
  onSyncPlaces: () -> Unit,
  onTestPush: () -> Unit,
  onSignOut: () -> Unit,
) {
  var showCodeField by rememberSaveable { mutableStateOf(false) }
  var giftCode by rememberSaveable { mutableStateOf("") }

  if (account == null) {
    Line(stringResource(R.string.account_signed_in_unknown), VigieColors.Text)
  } else {
    Text(
      account.name,
      color = VigieColors.Text,
      style = MaterialTheme.typography.titleMedium,
      fontWeight = FontWeight.SemiBold,
    )
    account.email?.let { Line(it, VigieColors.Text2) }

    SubscriptionSummary(account.subscription)

    if (!showCodeField) {
      GhostButton(
        label = stringResource(R.string.account_sub_have_code),
        enabled = !ui.busy,
        onClick = { showCodeField = true },
      )
    } else {
      VigieInput(
        value = giftCode,
        onValueChange = { giftCode = it.take(40) },
        label = stringResource(R.string.account_sub_code_label),
        placeholder = "XXXX-XXXX-XXXX",
        keyboardType = KeyboardType.Ascii,
        capitalization = KeyboardCapitalization.Characters,
        enabled = !ui.busy,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GhostButton(
          label = stringResource(R.string.account_sub_code_submit),
          enabled = !ui.busy && giftCode.trim().length >= 12,
          modifier = Modifier.weight(1f),
        ) {
          onRedeemCode(giftCode)
          giftCode = ""
          showCodeField = false
        }
        GhostButton(
          label = stringResource(R.string.account_cancel),
          enabled = !ui.busy,
          modifier = Modifier.weight(1f),
          onClick = {
            giftCode = ""
            showCodeField = false
          },
        )
      }
    }

    if (account.places.isEmpty()) {
      Line(stringResource(R.string.account_places_empty), VigieColors.Text2)
    } else {
      Line(
        pluralStringResource(R.plurals.account_places_synced, account.places.size, account.places.size),
        VigieColors.Text2,
      )
    }
    GhostButton(
      label = stringResource(R.string.account_places_sync_now),
      enabled = !ui.busy,
      onClick = onSyncPlaces,
    )

    if (account.zones.isEmpty()) {
      Line(stringResource(R.string.account_no_zone), VigieColors.Text2)
    } else {
      Line(pluralStringResource(R.plurals.account_zones, account.zones.size, account.zones.size), VigieColors.Text2)
      account.zones.forEach { z ->
        Line(stringResource(R.string.account_zone, z.name, stringResource(bellLabel(levelOf(z.minLevel)))), VigieColors.Text)
      }
    }
    if (account.quietHours) Line(stringResource(R.string.account_quiet), VigieColors.Text2)

    if (AndroidCredentials.supportsPasskeys && ui.config?.passkey == true && account.passkeysCount == 0) {
      GhostButton(
        label = stringResource(R.string.account_add_passkey),
        enabled = !ui.busy,
        onClick = { onAddPasskey(context) },
      )
    }
  }

  Notes(ui)

  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    if (canNotify) {
      GhostButton(stringResource(R.string.notify_test), enabled = !ui.busy, Modifier.weight(1f), onTestPush)
    }
    GhostButton(
      stringResource(R.string.account_open),
      enabled = !ui.busy,
      Modifier.weight(1f),
    ) {
      openPage(context, PhoneAccount.pageUrl(context))
    }
  }
  GhostButton(stringResource(R.string.account_sign_out), enabled = !ui.busy, onClick = onSignOut)
}

@Composable
private fun SubscriptionSummary(sub: AccountSubscription) {
  val planName =
    when (sub.plan) {
      "free" -> stringResource(R.string.account_sub_plan_free)
      "member" -> stringResource(R.string.account_sub_plan_member)
      else -> sub.plan
    }
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(
      stringResource(R.string.account_sub_header, planName),
      color = VigieColors.Accent,
      style = MaterialTheme.typography.titleSmall,
      fontWeight = FontWeight.SemiBold,
    )
    if (sub.untilEpochSeconds != null) {
      val dateText = formatEpochDate(sub.untilEpochSeconds)
      val daysText =
        sub.daysLeft?.let { d ->
          pluralStringResource(R.plurals.account_sub_days_left, d, d)
        }
      Line(
        if (daysText != null) stringResource(R.string.account_sub_until_days, dateText, daysText)
        else stringResource(R.string.account_sub_until, dateText),
        VigieColors.Text,
      )
    }
    if (!sub.enforced) {
      Line(stringResource(R.string.account_sub_free_period), VigieColors.Text2)
    }
    val limits = buildList {
      sub.placesLimit?.let { add(stringResource(R.string.account_sub_limit_places, it)) }
      sub.beachesLimit?.let { add(stringResource(R.string.account_sub_limit_beaches, it)) }
      sub.skiAreasLimit?.let { add(stringResource(R.string.account_sub_limit_ski, it)) }
    }
    if (limits.isNotEmpty()) {
      Line(limits.joinToString(" · "), VigieColors.Text2)
    } else {
      Line(stringResource(R.string.account_sub_unlimited), VigieColors.Text2)
    }
  }
}

@Composable
private fun VigieInput(
  value: String,
  onValueChange: (String) -> Unit,
  label: String,
  placeholder: String,
  keyboardType: KeyboardType,
  capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
  enabled: Boolean = true,
) {
  OutlinedTextField(
    value = value,
    onValueChange = onValueChange,
    enabled = enabled,
    singleLine = true,
    modifier = Modifier.fillMaxWidth(),
    label = { Text(label, color = VigieColors.Text2) },
    placeholder = { Text(placeholder, color = VigieColors.Text3) },
    keyboardOptions = KeyboardOptions(keyboardType = keyboardType, capitalization = capitalization),
    colors =
      OutlinedTextFieldDefaults.colors(
        focusedTextColor = VigieColors.Text,
        unfocusedTextColor = VigieColors.Text,
        focusedBorderColor = VigieColors.Accent,
        unfocusedBorderColor = VigieColors.GlassBorder,
        cursorColor = VigieColors.Accent,
      ),
  )
}

@Composable
private fun Notes(ui: AccountUi) {
  if (ui.busy) Line(stringResource(R.string.account_busy), VigieColors.Text2)
  when (ui.note) {
    AccountNote.SIGNED_IN -> Line(stringResource(R.string.account_note_signed_in), VigieColors.Good)
    AccountNote.ACCOUNT_CREATED -> Line(stringResource(R.string.account_note_created), VigieColors.Good)
    AccountNote.SIGNED_OUT -> Line(stringResource(R.string.account_note_signed_out), VigieColors.Text2)
    AccountNote.REVOKED -> Line(stringResource(R.string.account_note_revoked), VigieColors.Warning)
    AccountNote.PASSKEY_ADDED -> Line(stringResource(R.string.account_note_passkey_added), VigieColors.Good)
    AccountNote.CODE_REDEEMED -> Line(stringResource(R.string.account_note_code_redeemed), VigieColors.Good)
    AccountNote.TEST_SENT -> Line(stringResource(R.string.notify_test_sent), VigieColors.Good)
    AccountNote.TEST_NONE -> Line(stringResource(R.string.notify_test_none), VigieColors.Warning)
    AccountNote.CREDENTIAL_UNAVAILABLE -> Line(stringResource(R.string.account_note_credential_unavailable), VigieColors.Text2)
    AccountNote.PLACES_SYNCED -> Line(stringResource(R.string.account_note_places_synced), VigieColors.Good)
    AccountNote.PLACES_LIMIT_REACHED -> Line(stringResource(R.string.account_note_places_limit), VigieColors.Warning)
    null -> Unit
  }
  ui.error?.let { Line(it, VigieColors.Warning) }
}

private fun formatEpochDate(epochSeconds: Long): String {
  val date = Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).toLocalDate()
  return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault()).format(date)
}

private fun levelOf(name: String): Bell =
  when (name) {
    "RED" -> Bell.RED
    "ORANGE" -> Bell.ORANGE
    else -> Bell.YELLOW
  }

private fun openPage(context: Context, url: String): Boolean {
  val uri = url.toUri()
  if (uri.scheme != "https" && uri.scheme != "http") return false
  val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  return runCatching { context.startActivity(intent) }.isSuccess
}
