package com.vonage.android.okta.data

import android.content.Context

/**
 * E2E/dev-only [BrowserSignInProvider] that signs in instantly without opening the browser,
 * so Maestro flows can exercise the sign-in / sign-out UI without a real Okta tenant.
 *
 * When [injectedAccessToken] returns a token (passed by `scripts/okta-token.sh inject`), the
 * app starts signed in with it, so real backend calls carry a real Okta token. Otherwise,
 * sign-in uses a fake token. The credential lives in memory only, so every app launch
 * starts from the launch intent again.
 */
internal class FakeBrowserSignInProvider(
    private val injectedAccessToken: () -> String? = { null },
) : BrowserSignInProvider {

    @Volatile
    private var session: SignInResult? = null

    @Volatile
    private var signedOut = false

    override suspend fun signIn(context: Context): Result<SignInResult> {
        signedOut = false
        return Result.success(injectedSession() ?: SignInResult(FAKE_ACCESS_TOKEN, FAKE_USER_NAME))
            .onSuccess { session = it }
    }

    override suspend fun currentToken(): String? = restoreSession()?.accessToken

    override suspend fun removeCredential(): Result<Unit> {
        session = null
        signedOut = true
        return Result.success(Unit)
    }

    override suspend fun restoreSession(): SignInResult? {
        if (session == null && !signedOut) session = injectedSession()
        return session
    }

    private fun injectedSession(): SignInResult? = injectedAccessToken()?.let { token ->
        SignInResult(accessToken = token, userName = IdTokenDecoder.subject(token) ?: INJECTED_USER_NAME)
    }

    companion object {
        const val FAKE_USER_NAME = "E2E Test User"
        const val FAKE_ACCESS_TOKEN = "e2e-fake-access-token"
        const val INJECTED_USER_NAME = "Injected token"
    }
}

/**
 * Routes every call to [fake] while [useFake] returns true, otherwise to [real].
 * [useFake] is evaluated per call because the E2E switch is read from the launch
 * intent, which may happen after this provider is created.
 */
internal class SwitchableBrowserSignInProvider(
    private val real: BrowserSignInProvider,
    private val fake: BrowserSignInProvider,
    private val useFake: () -> Boolean,
) : BrowserSignInProvider {

    private val delegate: BrowserSignInProvider
        get() = if (useFake()) fake else real

    override suspend fun signIn(context: Context): Result<SignInResult> = delegate.signIn(context)

    override suspend fun currentToken(): String? = delegate.currentToken()

    override suspend fun removeCredential(): Result<Unit> = delegate.removeCredential()

    override suspend fun restoreSession(): SignInResult? = delegate.restoreSession()
}
