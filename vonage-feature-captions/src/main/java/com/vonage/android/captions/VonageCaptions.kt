package com.vonage.android.captions

import com.vonage.android.kotlin.model.CallFacade
import kotlinx.coroutines.flow.Flow

interface VonageCaptions {

    /** True when the captions feature is compiled in (captionsEnabled flavor). */
    val isCapable: Boolean

    /** One-shot notices for the UI; no replay, so an old notice is never shown again. */
    val notices: Flow<CaptionsNotice>

    /**
     * Binds captions to the active call.
     *
     * @param callFacade The connected call.
     * @param sessionKey The session key JWT returned by the backend when the session was created.
     */
    fun init(callFacade: CallFacade, sessionKey: String)

    suspend fun enable(): Result<Unit>

    suspend fun disable(): Result<Unit>

    /** Rebuilds the own hidden captions subscriber after the backend restarts captions; no-op when off. */
    fun restartOwnCaptions()

    /** Turns captions off locally and emits [CaptionsNotice.RESTART_FAILED], only if they were on. */
    suspend fun onRestartFailed()

}
