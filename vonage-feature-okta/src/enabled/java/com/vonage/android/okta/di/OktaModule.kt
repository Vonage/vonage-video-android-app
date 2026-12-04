package com.vonage.android.okta.di

import android.content.Context
import com.vonage.android.okta.EnabledVonageOktaAuth
import com.vonage.android.okta.OktaConfig
import com.vonage.android.okta.VonageOktaAuth
import com.vonage.android.okta.data.FakeBrowserSignInProvider
import com.vonage.android.okta.data.OktaBrowserSignInProvider
import com.vonage.android.okta.data.SwitchableBrowserSignInProvider

object OktaModule {

    /**
     * @param isFakeSignInEnabled E2E-only: while it returns true, sign-in succeeds instantly
     *   with a fake user instead of opening the Okta browser flow.
     * @param injectedAccessToken Dev/E2E-only: when it returns a token, the app starts signed
     *   in with it instead of using the Okta SDK (see `scripts/okta-token.sh inject`).
     */
    fun provideVonageOktaAuth(
        context: Context,
        config: OktaConfig,
        isFakeSignInEnabled: () -> Boolean = { false },
        injectedAccessToken: () -> String? = { null },
    ): VonageOktaAuth =
        EnabledVonageOktaAuth(
            browserSignIn = SwitchableBrowserSignInProvider(
                real = OktaBrowserSignInProvider(
                    applicationContext = context.applicationContext,
                    config = config,
                ),
                fake = FakeBrowserSignInProvider(injectedAccessToken),
                useFake = { isFakeSignInEnabled() || injectedAccessToken() != null },
            ),
        )
}
