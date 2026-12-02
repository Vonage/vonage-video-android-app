package com.vonage.android.okta.data

import android.content.Context
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FakeBrowserSignInProviderTest {

    private val context: Context = mockk(relaxed = true)

    // Payload: {"sub":"jane@example.com"}
    private val injectedToken = "eyJhbGciOiJub25lIn0.eyJzdWIiOiJqYW5lQGV4YW1wbGUuY29tIn0.sig"

    @Test
    fun `given no injected token when restoreSession returns null`() = runTest {
        val provider = FakeBrowserSignInProvider()

        assertNull(provider.restoreSession())
        assertNull(provider.currentToken())
    }

    @Test
    fun `given no injected token when signIn returns the fake user`() = runTest {
        val provider = FakeBrowserSignInProvider()

        val result = provider.signIn(context).getOrThrow()

        assertEquals(FakeBrowserSignInProvider.FAKE_ACCESS_TOKEN, result.accessToken)
        assertEquals(FakeBrowserSignInProvider.FAKE_USER_NAME, result.userName)
    }

    @Test
    fun `given injected token when restoreSession returns it with the subject as name`() = runTest {
        val provider = FakeBrowserSignInProvider { injectedToken }

        assertEquals(SignInResult(injectedToken, "jane@example.com"), provider.restoreSession())
        assertEquals(injectedToken, provider.currentToken())
    }

    @Test
    fun `given injected token when signed out then no token until signIn`() = runTest {
        val provider = FakeBrowserSignInProvider { injectedToken }
        provider.restoreSession()

        provider.removeCredential()

        assertNull(provider.restoreSession())
        assertNull(provider.currentToken())
        assertEquals(injectedToken, provider.signIn(context).getOrThrow().accessToken)
        assertEquals(injectedToken, provider.currentToken())
    }
}
