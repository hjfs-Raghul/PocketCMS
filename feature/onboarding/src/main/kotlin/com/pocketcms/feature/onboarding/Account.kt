package com.pocketcms.feature.onboarding

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketcms.core.designsystem.SectionCard
import com.pocketcms.domain.model.Account
import com.pocketcms.domain.model.DeviceCode
import com.pocketcms.domain.model.GithubAppConfig
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.AuthenticationProvider
import com.pocketcms.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SignInProgress(val busy: Boolean = false, val code: DeviceCode? = null, val error: String? = null)

data class AccountUi(val account: Account?, val progress: SignInProgress)

@HiltViewModel
class AccountViewModel @Inject constructor(
    private val auth: AuthenticationProvider,
    private val settings: SettingsRepository,
    private val config: GithubAppConfig,
) : ViewModel() {
    private val progress = MutableStateFlow(SignInProgress())
    private var job: Job? = null

    /** null while loading. */
    val state = combine(auth.account, progress) { account, p -> AccountUi(account, p) }
        .stateIn<AccountUi?>(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun signIn() {
        job?.cancel()
        job = viewModelScope.launch {
            progress.value = SignInProgress(busy = true)
            try {
                val clientId = config.clientId.ifEmpty { settings.settings.first().githubClientId }
                if (clientId.isEmpty()) {
                    throw RepoError.Failed("This build has no GitHub client ID. Add one in Settings.")
                }
                val code = auth.requestDeviceCode(clientId)
                progress.value = SignInProgress(busy = true, code = code)
                auth.awaitAuthorization(clientId, code)
                progress.value = SignInProgress()
            } catch (e: RepoError) {
                progress.value = SignInProgress(error = e.message)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        progress.value = SignInProgress()
    }

    fun signOut() {
        cancel()
        viewModelScope.launch { auth.disconnect() }
    }
}

private fun openBrowser(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        // The address is also printed on screen, so the user can type it elsewhere.
    }
}

/** Sign-in, device code and account status. Used on Home and in Settings. */
@Composable
fun AccountCard(viewModel: AccountViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ui = state ?: return
    val context = LocalContext.current
    SectionCard("GitHub account") {
        val account = ui.account
        val code = ui.progress.code
        when {
            account != null -> {
                Text("Signed in as ${account.login}")
                TextButton(onClick = viewModel::signOut) { Text("Disconnect") }
            }
            code != null -> {
                Text("Enter this code on GitHub:")
                Text(code.userCode, style = MaterialTheme.typography.headlineMedium)
                Text(code.verificationUrl)
                Button(onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(ClipData.newPlainText("GitHub code", code.userCode))
                    openBrowser(context, code.verificationUrl)
                }) { Text("Copy code and open GitHub") }
                Text("Waiting for approval. Come back here afterwards.")
                TextButton(onClick = viewModel::cancel) { Text("Cancel") }
            }
            else -> {
                Text("Connect GitHub to edit and publish your website.")
                ui.progress.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(onClick = viewModel::signIn, enabled = !ui.progress.busy) { Text("Sign in with GitHub") }
            }
        }
    }
}
