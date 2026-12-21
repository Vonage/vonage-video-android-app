package com.vonage.android.data

import com.vonage.android.data.storage.UserStorage
import com.vonage.android.okta.VonageOktaAuth
import com.vonage.android.util.isValidUserName
import com.vonage.android.util.sanitizeUserName
import javax.inject.Inject

class UserRepository @Inject constructor(
    private val userStorage: UserStorage,
    private val oktaAuth: VonageOktaAuth,
) {
    suspend fun saveUserName(userName: String) {
        userStorage.saveUserName(userName)
    }

    /**
     * Returns the default user name: the last name the user joined with,
     * otherwise the signed-in Okta user's name when available.
     */
    suspend fun getUserName(): String =
        userStorage.getUserName()?.takeIf { it.isNotBlank() } ?: oktaUserName().orEmpty()

    private suspend fun oktaUserName(): String? {
        // A deep link can open the waiting room before the landing screen restored the session.
        if (!oktaAuth.authState.value.isAuthenticated) oktaAuth.restoreSession()
        return oktaAuth.authState.value.user?.name
            ?.sanitizeUserName()
            ?.takeIf { it.isValidUserName() }
    }
}
