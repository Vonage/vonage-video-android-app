package com.vonage.android.captions

import com.vonage.android.kotlin.model.SignalStateContent
import com.vonage.android.kotlin.signal.RawSignal
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Signal plugin that restarts live captions after the backend restarts the captions job
 * following a session migration.
 *
 * Only acts on the `captions` signal sent by the server (no source connection); a signal from a
 * participant is ignored, since [handleSignal] never calls into [captions].
 *
 * @param captions The captions feature bound to the active call.
 * @param coroutineDispatcher Dispatcher for coroutine operations (defaults to Default)
 */
class EnabledCaptionsSignalPlugin(
    private val captions: VonageCaptions,
    coroutineDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : CaptionsSignalPlugin {

    private val coroutineScope = CoroutineScope(coroutineDispatcher)

    override val output: StateFlow<SignalStateContent?> = MutableStateFlow(null)

    override fun canHandle(signalType: String): Boolean = signalType == CAPTIONS_SIGNAL_TYPE

    @Suppress("EmptyFunctionBlock")
    override fun handleSignal(type: String, data: String, senderName: String, isYou: Boolean) {}

    override fun handleServerSignal(type: String, data: String) {
        if (!canHandle(type)) return

        val signal = try {
            json.decodeFromString<CaptionsSignal>(data)
        } catch (_: SerializationException) {
            return
        }

        when (signal.event) {
            "restarted" -> captions.restartOwnCaptions()
            "restartFailed" -> coroutineScope.launch { captions.onRestartFailed() }
        }
    }

    override fun sendSignal(senderName: String, message: String): RawSignal = RawSignal("", "")

    private companion object {
        const val CAPTIONS_SIGNAL_TYPE = "captions"
        val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
internal data class CaptionsSignal(
    val event: String,
)
