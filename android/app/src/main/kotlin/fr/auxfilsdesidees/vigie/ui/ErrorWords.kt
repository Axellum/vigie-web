package fr.auxfilsdesidees.vigie.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.RouteApiException
import java.io.IOException

/** What a read that failed says, the same on every page: [text], with the [status] the server answered when it did. */
internal data class ErrorWords(@param:StringRes val text: Int, val status: Int? = null) {
  companion object {
    fun of(err: Exception): ErrorWords =
      when (err) {
        is ApiException -> ErrorWords(R.string.error_server_status, err.status)
        is RouteApiException -> ErrorWords(R.string.error_server_status, err.status)
        is IOException -> ErrorWords(R.string.error_network)
        else -> ErrorWords(R.string.error_unreadable)
      }
  }
}

/** The words of [err] in the language of the page. */
@Composable
internal fun errorText(err: Exception): String = ErrorWords.of(err).let { if (it.status != null) stringResource(it.text, it.status) else stringResource(it.text) }
