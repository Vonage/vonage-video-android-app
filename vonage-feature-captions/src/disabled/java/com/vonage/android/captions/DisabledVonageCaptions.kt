package com.vonage.android.captions

import com.vonage.android.kotlin.model.CallFacade
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@Suppress("EmptyFunctionBlock")
class DisabledVonageCaptions : VonageCaptions {

    override val isCapable: Boolean = false

    override val notices: Flow<CaptionsNotice> = emptyFlow()

    override fun init(
        callFacade: CallFacade,
        sessionKey: String,
    ) {

    }

    override suspend fun enable(): Result<Unit> =
        Result.failure(Exception("Captions feature is disabled"))

    override suspend fun disable(): Result<Unit> =
        Result.failure(Exception("Captions feature is disabled"))

    override fun restartOwnCaptions() {}

    override suspend fun onRestartFailed() {}
}
