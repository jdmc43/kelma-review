package tech.kelma.app

import androidx.compose.runtime.Composable

/** The sign-in screen as the app shows it: its account actions, and Continue with Apple / Google. */
@Composable
internal fun AccountSignInRoute(
    state: AppState,
    actions: AppContentActions,
    savedAccounts: List<LocalAccountChoice>,
    accountRegistry: LocalAccountRegistry,
    onClose: () -> Unit,
) {
    SignInScreen(
        signingIn = state.working.value,
        error = state.error.value,
        message = state.accountAccessMessage.value,
        accounts = savedAccounts,
        onSelectAccount = actions.selectAccount,
        onBack = {
            onClose()
            actions.clearAccountAccessFeedback()
        },
        onSignIn = actions.signIn,
        onRegister = actions.registerAccount,
        onRequestPasswordReset = actions.requestPasswordReset,
        onClearFeedback = actions.clearAccountAccessFeedback,
        signInAgain = accountRegistry.activeAccount()
            ?.takeIf { state.token.value == null }
            ?.let { LocalAccountChoice(it.username, it.endpoint) },
        providers = ProviderSignInUi(
            offered = state.providersOffered.value,
            pending = state.providerPending.value != null,
            actions = actions.providerSignIn,
        ),
    )
}
