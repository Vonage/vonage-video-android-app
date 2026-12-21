package com.vonage.android.data

import com.vonage.android.data.storage.UserStorage
import com.vonage.android.okta.AuthState
import com.vonage.android.okta.AuthenticatedUser
import com.vonage.android.okta.VonageOktaAuth
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class UserRepositoryTest {

    private val authState = MutableStateFlow<AuthState>(AuthState.NotAuthenticated)
    val userStorage: UserStorage = mockk()
    val oktaAuth: VonageOktaAuth = mockk {
        every { authState } returns this@UserRepositoryTest.authState
        coEvery { restoreSession() } returns Unit
    }
    val sut = UserRepository(
        userStorage = userStorage,
        oktaAuth = oktaAuth,
    )

    @Test
    fun `given stored name when getUserName then returns value from storage`() = runTest {
        coEvery { userStorage.getUserName() } returns "sample"
        assertEquals("sample", sut.getUserName())
    }

    @Test
    fun `given no stored name and not authenticated when getUserName then returns empty`() = runTest {
        coEvery { userStorage.getUserName() } returns null
        assertEquals("", sut.getUserName())
    }

    @Test
    fun `given stored name and authenticated okta user when getUserName then returns stored name`() = runTest {
        authState.value = AuthState.Authenticated(AuthenticatedUser(name = "Jane Doe"))
        coEvery { userStorage.getUserName() } returns "sample"

        assertEquals("sample", sut.getUserName())
        coVerify(exactly = 0) { oktaAuth.restoreSession() }
    }

    @Test
    fun `given no stored name and authenticated okta user when getUserName then returns okta name`() = runTest {
        authState.value = AuthState.Authenticated(AuthenticatedUser(name = "  Jane   Doe "))
        coEvery { userStorage.getUserName() } returns null

        assertEquals("Jane Doe", sut.getUserName())
        coVerify(exactly = 0) { oktaAuth.restoreSession() }
    }

    @Test
    fun `given blank stored name and authenticated okta user when getUserName then returns okta name`() = runTest {
        authState.value = AuthState.Authenticated(AuthenticatedUser(name = "Jane Doe"))
        coEvery { userStorage.getUserName() } returns " "

        assertEquals("Jane Doe", sut.getUserName())
    }

    @Test
    fun `given okta session not yet restored when getUserName then restores and returns okta name`() = runTest {
        coEvery { oktaAuth.restoreSession() } answers {
            authState.value = AuthState.Authenticated(AuthenticatedUser(name = "Jane Doe"))
        }
        coEvery { userStorage.getUserName() } returns null

        assertEquals("Jane Doe", sut.getUserName())
    }

    @Test
    fun `given authenticated okta user without name when getUserName then returns empty`() = runTest {
        authState.value = AuthState.Authenticated(AuthenticatedUser(name = null))
        coEvery { userStorage.getUserName() } returns null

        assertEquals("", sut.getUserName())
    }

    @Test
    fun `given okta name too long when getUserName then returns empty`() = runTest {
        authState.value = AuthState.Authenticated(AuthenticatedUser(name = "a".repeat(61)))
        coEvery { userStorage.getUserName() } returns null

        assertEquals("", sut.getUserName())
    }

    @Test
    fun `given repository when saveUserName then saves value to storage`() = runTest {
        coEvery { userStorage.saveUserName("saved") } returns Unit
        sut.saveUserName("saved")
        coVerify { userStorage.saveUserName("saved") }
    }
}
