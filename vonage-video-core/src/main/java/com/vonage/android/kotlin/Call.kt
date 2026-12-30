package com.vonage.android.kotlin

import android.content.Context
import android.media.projection.MediaProjection
import androidx.compose.runtime.Stable
import com.vonage.android.kotlin.ext.extractSenderName
import com.vonage.android.kotlin.ext.firstScreenSharing
import com.vonage.android.kotlin.ext.sorted
import com.vonage.android.kotlin.internal.ActiveSpeakerTracker
import com.vonage.android.kotlin.internal.CaptionsHideScheduler
import com.vonage.android.kotlin.internal.PublisherFactory
import com.vonage.android.kotlin.model.CallFacade
import com.vonage.android.kotlin.model.CaptionLine
import com.vonage.android.kotlin.model.ChatState
import com.vonage.android.kotlin.model.DegradationPreference
import com.vonage.android.kotlin.model.EmojiState
import com.vonage.android.kotlin.model.Participant
import com.vonage.android.kotlin.model.ParticipantState
import com.vonage.android.kotlin.model.PublisherState
import com.vonage.android.kotlin.model.SessionEvent
import com.vonage.android.kotlin.model.SignalType
import com.vonage.android.kotlin.model.VideoBitrateConfig
import com.vonage.android.kotlin.model.VideoEffect
import com.vonage.android.kotlin.sdk.VonageArchiveListener
import com.vonage.android.kotlin.sdk.VonageCaptionsListener
import com.vonage.android.kotlin.sdk.VonageError
import com.vonage.android.kotlin.sdk.VonagePublisherKitListener
import com.vonage.android.kotlin.sdk.VonageSession
import com.vonage.android.kotlin.sdk.VonageSessionListener
import com.vonage.android.kotlin.sdk.VonageStream
import com.vonage.android.kotlin.sdk.VonageSubscriber
import com.vonage.android.kotlin.signal.ChatSignalPlugin
import com.vonage.android.kotlin.signal.ServerSignalPlugin
import com.vonage.android.kotlin.signal.SignalPlugin
import com.vonage.logger.vonageLogger
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.SharingStarted.Companion.WhileSubscribed
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Main implementation of CallFacade managing a Vonage video call session.
 *
 * Handles:
 * - Session lifecycle (connect, disconnect, pause, resume)
 * - Participant management (subscribers, publishers, screen sharing)
 * - Active speaker detection with audio level tracking
 * - Signal handling (chat, reactions) via plugins
 * - Captions support
 * - Video visibility optimization based on UI state
 *
 * @param token Authentication token for the session
 * @param session Vonage session wrapper
 * @param publisherFactory Publisher factory
 * @param signalPlugins List of plugins for handling custom signals
 * @param coroutineDispatcher Dispatcher for coroutine operations (defaults to IO)
 * @param activeSpeakerTrackerOverride Optional override for [ActiveSpeakerTracker]; when null
 *   a default instance is created. Intended for testing only.
 */
@OptIn(FlowPreview::class)
@Stable
class Call internal constructor(
    private val token: String,
    private val session: VonageSession,
    private val publisherFactory: PublisherFactory,
    private val signalPlugins: List<SignalPlugin>,
    private val coroutineDispatcher: CoroutineDispatcher = Dispatchers.IO,
    activeSpeakerTrackerOverride: ActiveSpeakerTracker? = null,
) : CallFacade {

    private lateinit var context: Context

    private val coroutineScope = CoroutineScope(SupervisorJob() + coroutineDispatcher)

    // Subscriber lifecycles and tracker state share one lane so they never run concurrently.
    private val callStateDispatcher = coroutineDispatcher.limitedParallelism(1)

    private var participantsOnScreenJob: Job? = null
    private var activeSpeakerTrackerJob: Job? = null
    private var screenSharingJob: Job? = null

    /** Tracks active speaker based on audio levels across all participants */
    private val activeSpeakerTracker = activeSpeakerTrackerOverride
        ?: ActiveSpeakerTracker(coroutineScope = coroutineScope, dispatcher = callStateDispatcher)

    /** Thread-safe map of all participants (publishers and subscribers) keyed by stream ID */
    private val participants = ConcurrentHashMap<String, Participant>()

    // Each job owns its subscriber from creation to release, so cancelling it covers a creation in flight.
    private val subscriberJobs = ConcurrentHashMap<String, Job>()

    /** Internal flow that emits on every participant change, throttled before exposing */
    private val _participantsInternalFlow =
        MutableStateFlow<ImmutableList<Participant>>(persistentListOf())

    private val _pinnedParticipantIds = MutableStateFlow<Set<String>>(emptySet())
    override val pinnedParticipantIds: StateFlow<Set<String>> = _pinnedParticipantIds
        .map { ids -> ids.filter { participants.containsKey(it) }.toSet() }
        .stateIn(
            scope = coroutineScope,
            started = SharingStarted.Eagerly,
            initialValue = emptySet(),
        )

    override fun togglePinParticipant(participantId: String) {
        _pinnedParticipantIds.update { current ->
            if (participantId in current) current - participantId else current + participantId
        }
    }

    override fun forceMuteParticipant(participantId: String) {
        (participants[participantId] as? ParticipantState)?.let {
            session.forceMuteStream(it.stream)
        }
    }

    /**
     * StateFlow of all participants sorted with screen sharing first, then pinned, then by creation time (newest first).
     * Throttled to reduce UI updates and improve performance.
     */
    override val participantsStateFlow: StateFlow<ImmutableList<Participant>> = combine(
        _participantsInternalFlow
            .sample(PARTICIPANTS_DEBOUNCE_MILLIS)
            .distinctUntilChanged(),
        _pinnedParticipantIds,
    ) { participants, pinnedIds ->
        participants.sorted(pinnedIds)
    }.stateIn(
        scope = coroutineScope,
        started = WhileSubscribed(SUBSCRIBE_TIMEOUT_MILLIS),
        initialValue = persistentListOf(),
    )

    /**
     * StateFlow of the local publisher (the current user's camera/screen).
     * Extracted from the participants list for convenient access.
     */
    override val publisher: StateFlow<PublisherState?> = _participantsInternalFlow
        .map { participants ->
            participants.firstOrNull { it.id == PUBLISHER_ID }?.let { it as PublisherState }
        }
        .stateIn(
            scope = coroutineScope,
            started = WhileSubscribed(SUBSCRIBE_TIMEOUT_MILLIS),
            initialValue = null,
        )

    private val _activeSpeaker = MutableStateFlow<Participant?>(null)

    /**
     * StateFlow of the currently active speaker based on audio level analysis.
     *
     * Structural join/leave changes (written by [updateParticipants]) are immediate so that the
     * new joiner's tile reaches the spotlight in the same recomposition that adds them to the
     * participants list. Audio-driven speaker switches are debounced inside
     * [startActiveSpeakerTracker] to prevent rapid spotlight flickering.
     */
    override val activeSpeaker: StateFlow<Participant?> = _activeSpeaker
        .stateIn(
            scope = coroutineScope,
            started = SharingStarted.Eagerly,
            initialValue = null,
        )

    private val _participantsCount = MutableStateFlow(0)
    override val participantsCount: StateFlow<Int> = _participantsCount

    private val _captionsStateFlow =
        MutableStateFlow<ImmutableList<CaptionLine>>(persistentListOf())
    override val captionsStateFlow: StateFlow<ImmutableList<CaptionLine>> = _captionsStateFlow

    private val captionsHideScheduler = CaptionsHideScheduler(
        coroutineScope = coroutineScope,
    ) { streamId ->
        _captionsStateFlow.update { lines ->
            lines.filter { it.streamId != streamId }.toImmutableList()
        }
    }

    /** Hidden subscriber for receiving captions from the publisher's own stream */
    private var selfCaptionsSubscriber: VonageSubscriber? = null

    /** In-flight rebuild of [selfCaptionsSubscriber]; a newer one cancels it. */
    private var selfCaptionsRebuildJob: Job? = null

    /** Guards the read-check-replace of [selfCaptionsSubscriber]: coroutineScope is IO-dispatched. */
    private val selfCaptionsLock = Any()
    
    /** Tracks whether captions are currently enabled */
    @Volatile
    private var captionsEnabled: Boolean = false
    
    /** Flag for deferred self-captions subscription when publisher stream not yet available */
    private var pendingSelfCaptionsSubscription: Boolean = false

    /** Target language for received captions; `null` keeps the spoken language. */
    @Volatile
    private var captionsTranslationLanguage: String? = null

    private val _activeArchives = MutableStateFlow<Map<String, String?>>(emptyMap())
    override val activeArchives: StateFlow<Map<String, String?>> = _activeArchives

    override val chatSignalState: StateFlow<ChatState?> =
        signalPlugins
            .filter { it.canHandle(SignalType.CHAT.signal) }
            .map { it.output }
            .firstOrNull()
            ?.map { it as? ChatState }
            ?.stateIn(scope = coroutineScope, started = SharingStarted.Lazily, initialValue = null)
            ?: MutableStateFlow(null)

    override val emojiSignalState: StateFlow<EmojiState?> =
        signalPlugins
            .filter { it.canHandle(SignalType.REACTION.signal) }
            .map { it.output }
            .firstOrNull()
            ?.map { it as? EmojiState }
            ?.stateIn(scope = coroutineScope, started = SharingStarted.Lazily, initialValue = null)
            ?: MutableStateFlow(null)

    //region Session lifecycle

    /**
     * Connects to the video session and returns a flow of session events.
     *
     * Establishes the session connection, publishes the local camera stream, and starts
     * listening for remote streams and signals. The returned flow emits events for
     * connection, stream changes, and errors.
     *
     * @param context Android context needed for subscriber creation
     * @return Flow of SessionEvent indicating connection state and stream changes
     */
    override fun connect(context: Context): Flow<SessionEvent> = callbackFlow {
        this@Call.context = context
        session.setSessionListener(object : VonageSessionListener {
            override fun onConnected() {
                publishToSession()
                startActiveSpeakerTracker()
                trySend(SessionEvent.Connected)
            }

            override fun onDisconnected() {
                trySend(SessionEvent.Disconnected)
            }

            override fun onStreamReceived(stream: VonageStream) {
                addSubscriber(stream)
                trySend(SessionEvent.StreamReceived(stream.streamId))
            }

            override fun onStreamDropped(stream: VonageStream) {
                removeSubscriber(stream)
                trySend(SessionEvent.StreamDropped(stream.streamId))
            }

            override fun onError(error: VonageError) {
                trySend(SessionEvent.Error(error))
            }

            override fun onStreamPropertyChanged(streamId: String, hasVideo: Boolean, hasAudio: Boolean) {
                (participants[streamId] as? ParticipantState)?.updateStreamProperties(hasVideo, hasAudio)
            }
        })
        session.setSignalListener { type, data, conn ->
            signalPlugins.forEach { plugin ->
                val isYou = publisher()?.connectionId == conn?.connectionId
                val senderName = if (!isYou && conn != null) {
                    conn.extractSenderName(participants.values)
                } else {
                    ""
                }
                plugin.handleSignal(type.orEmpty(), data.orEmpty(), senderName, isYou)
                if (conn == null && plugin is ServerSignalPlugin) {
                    plugin.handleServerSignal(type.orEmpty(), data.orEmpty())
                }
            }
        }
        session.setArchiveListener(object : VonageArchiveListener {
            override fun onArchiveStarted(id: String, name: String?) {
                _activeArchives.update { it + (id to name) }
            }

            override fun onArchiveStopped(id: String) {
                _activeArchives.update { it - id }
            }
        })
        session.connect(token)
        awaitClose { session.setSessionListener(null) }
    }

    /**
     * Pauses the session when the app goes to background.
     * Reduces resource usage while maintaining the connection.
     */
    override fun pauseSession() {
        vonageLogger.d(TAG, "Session paused")
        session.pause()
    }

    /**
     * Resumes the session when the app returns to foreground.
     * Restores full video and audio functionality.
     */
    override fun resumeSession() {
        vonageLogger.d(TAG, "Session resumed")
        session.resume()
    }

    /**
     * Ends the session and cleans up all resources.
     * Unpublishes the local stream and disconnects from the session.
     */
    override fun endSession() {
        // Defensive cleanup of hidden self-captions subscriber
        cleanupHiddenSelfSubscriber()
        
        publisher()?.vonagePublisher?.let { 
            it.setPublisherListener(null)
            session.unpublish(it)
            it.destroy()
        }

        session.setSessionListener(null)
        session.setSignalListener(null)
        session.disconnect()

        coroutineScope.cancel()
        participantsOnScreenJob?.cancel()
        activeSpeakerTrackerJob?.cancel()
    }
    //endregion

    //region Signals

    /**
     * Sends an emoji reaction that will be displayed to all participants.
     *
     * @param emoji The emoji character to send
     */
    override fun sendEmoji(emoji: String) {
        sendSignal(SignalType.REACTION, emoji)
    }

    /**
     * Sends a chat message to all participants.
     *
     * @param message The text message to send
     */
    override fun sendChatMessage(message: String) {
        sendSignal(SignalType.CHAT, message)
    }

    /**
     * Internal helper to route signals to appropriate plugins and send to session.
     */
    private fun sendSignal(signalType: SignalType, data: String) {
        signalPlugins
            .filter { it.canHandle(signalType.signal) }
            .forEach { plugin ->
                plugin.sendSignal(
                    senderName = publisher()?.vonagePublisher?.name.orEmpty(),
                    message = data
                ).let {
                    session.sendSignal(it.type, it.data)
                }
            }
    }

    /**
     * Enables or disables tracking of unread chat messages.
     *
     * @param enable True to start tracking unread messages, false to stop
     */
    override fun listenUnreadChatMessages(enable: Boolean) {
        signalPlugins
            .filterIsInstance<ChatSignalPlugin>()
            .forEach { chatPlugin -> chatPlugin.listenUnread(enable) }
    }

    //endregion

    //region Publisher

    /**
     * Helper to get the current publisher from participants map.
     */
    private fun publisher(): PublisherState? = (participants[PUBLISHER_ID] as? PublisherState)

    /**
     * Toggles the local video on/off.
     */
    override fun toggleLocalVideo() {
        publisher()?.toggleVideo()
    }

    /**
     * Switches between front and back camera.
     */
    override fun toggleLocalCamera() {
        publisher()?.cycleCamera()
    }

    /**
     * Toggles the local audio (microphone) on/off.
     */
    override fun toggleLocalAudio() {
        publisher()?.toggleAudio()
    }

    /**
     * Applies a video effect to the local publisher.
     */
    override fun applyLocalVideoEffect(effect: VideoEffect) {
        publisher()?.applyVideoEffect(effect)
    }

    /**
     * Applies a video bitrate configuration to the publisher at runtime.
     */
    override fun setVideoBitrate(config: VideoBitrateConfig) {
        publisher()?.applyVideoBitrate(config)
    }

    /**
     * Applies a degradation preference to the publisher at runtime.
     * Cycles publishVideo off/on with a brief delay to force the encoder to
     * reinitialize cleanly and avoid a video freeze.
     */
    override fun setDegradationPreference(preference: DegradationPreference) {
        val pub = publisher() ?: return
        val wasVideoOn = pub.vonagePublisher.publishVideo
        pub.applyDegradationPreference(preference)
        if (wasVideoOn) {
            coroutineScope.launch(Dispatchers.Main) {
                pub.vonagePublisher.publishVideo = false
                delay(DEGRADATION_PREF_RESTART_DELAY_MS)
                pub.vonagePublisher.publishVideo = true
            }
        }
    }

    /**
     * Publishes the local camera stream to the session.
     * Called automatically when connecting to the session.
     */
    private fun publishToSession() {
        coroutineScope.launch {
            val newPublisher = withContext(Dispatchers.Main) {
                val publisherState = publisherFactory.createPublisherState(context)
                session.publish(publisherState.vonagePublisher)
                
                // Attach listener to detect when publisher stream becomes available
                publisherState.vonagePublisher.setPublisherListener(object : VonagePublisherKitListener {
                    override fun onStreamCreated(stream: VonageStream) {
                        // Register publisher stream in session's streamMap for self-subscription
                        session.registerPublisherStream(publisherState.vonagePublisher)
                        
                        if (pendingSelfCaptionsSubscription && captionsEnabled) {
                            createHiddenSelfSubscriber(stream)
                            pendingSelfCaptionsSubscription = false
                        }
                    }
                    
                    override fun onStreamDestroyed(stream: VonageStream) {
                        // Unregister publisher stream from session's streamMap
                        session.unregisterPublisherStream(publisherState.vonagePublisher)
                    }
                    
                    override fun onError(error: VonageError) {
                        vonageLogger.e(TAG, "Publisher error: ${error.message}")
                    }
                })
                
                publisherState
            }
            participants[PUBLISHER_ID] = newPublisher
            coroutineScope.launch { newPublisher.setup() }
            updateParticipants()
        }
    }
    //endregion

    //region Screen sharing

    /**
     * Starts screen sharing using the provided MediaProjection.
     *
     * Creates a separate publisher for the screen stream with video only (no audio).
     * The stream is named after the sharer as-is; each receiving client localizes the
     * "<name>'s screen" label in its own UI (as the web client does), so no
     * locale-specific text goes over the wire.
     *
     * @param mediaProjection Android MediaProjection for capturing screen content
     */
    override fun startCapturingScreen(mediaProjection: MediaProjection) {
        screenSharingJob = coroutineScope.launch {
            val name = publisher()?.vonagePublisher?.name.orEmpty()
            // Publish and register in one main-thread block: stopCapturingScreen runs on the
            // main thread too, so it either cancels this before it starts or sees the publisher.
            withContext(Dispatchers.Main) {
                val screenPublisherState = publisherFactory.createScreenSharePublisherState(
                    context = context,
                    mediaProjection = mediaProjection,
                    name = name,
                )
                session.publish(screenPublisherState.vonagePublisher)
                participants[PUBLISHER_SCREEN_ID] = screenPublisherState
                updateParticipants()
            }
        }
    }

    /**
     * Stops screen sharing and removes the screen publisher.
     *
     * Safe to call when nothing is being shared or before [startCapturingScreen] has published.
     */
    override fun stopCapturingScreen() {
        screenSharingJob?.cancel()
        screenSharingJob = null
        (participants.remove(PUBLISHER_SCREEN_ID) as? PublisherState)?.let {
            session.unpublish(it.vonagePublisher)
            updateParticipants()
        }
    }
    //endregion

    //region Captions

    /**
     * Creates a [VonageCaptionsListener] that upserts a [CaptionLine] into [_captionsStateFlow]
     * and drives the hide-cooldown scheduler.
     *
     * @param isMe `true` for the local publisher's hidden self-subscriber so the UI can
     *              render the "You" label instead of the stream name.
     */
    private fun captionsListenerFor(isMe: Boolean): VonageCaptionsListener =
        VonageCaptionsListener { name, streamId, text, isFinal ->
            // Cancel any pending hide — the stream is either still active or
            // about to schedule a fresh cooldown.
            captionsHideScheduler.cancel(streamId)
            _captionsStateFlow.update { lines ->
                val line = CaptionLine(streamId = streamId, subscriberName = name, isMe = isMe, text = text)
                lines.filter { it.streamId != streamId }.plus(line).toImmutableList()
            }
            if (isFinal) {
                captionsHideScheduler.schedule(streamId)
            }
        }

    /** Captions listener for remote participants ([isMe] = `false`). */
    private val captionsDelegate: VonageCaptionsListener = captionsListenerFor(isMe = false)

    /** Captions listener for the local publisher's hidden self-subscriber ([isMe] = `true`). */
    private val selfCaptionsDelegate: VonageCaptionsListener = captionsListenerFor(isMe = true)

    /**
     * Enables captions.
     */
    override fun enableCaptions() {
        setCaptions(true)
    }

    /**
     * Disables captions.
     */
    override fun disableCaptions() {
        captionsHideScheduler.cancelAll()
        _captionsStateFlow.update { persistentListOf() }
        setCaptions(false)
    }

    /**
     * Rebuilds the hidden own-captions subscriber, e.g. after the backend restarts the captions
     * job on a session migration. No-op when captions are off; remote subscribers and the
     * publisher are not touched.
     */
    override fun restartOwnCaptions() {
        coroutineScope.launch {
            if (captionsEnabled) subscribeOwnCaptions()
        }
    }

    /**
     * Translates captions from every current and future subscriber, including the hidden
     * self-subscriber, into [languageCode]; `null` restores the spoken language.
     */
    override fun setCaptionsTranslationLanguage(languageCode: String?) {
        val previousLanguageCode = captionsTranslationLanguage
        captionsTranslationLanguage = languageCode
        // Subscribers keep the spoken language until a translation is applied: nothing to restore.
        if (languageCode == null && previousLanguageCode == null) return
        coroutineScope.launch {
            participants.values.filterIsInstance<ParticipantState>()
                .forEach { participant -> applyCaptionsTranslation(participant.vonageSubscriber) }
            selfCaptionsSubscriber?.let(::applyCaptionsTranslation)
        }
    }

    /** New subscribers start in the spoken language, so only a selected translation is applied. */
    private fun applyCaptionsTranslationIfSet(subscriber: VonageSubscriber) {
        if (captionsTranslationLanguage != null) applyCaptionsTranslation(subscriber)
    }

    private fun applyCaptionsTranslation(subscriber: VonageSubscriber) {
        val languageCode = captionsTranslationLanguage
        try {
            subscriber.setCaptionsTranslationLanguage(languageCode)
        } catch (e: IllegalArgumentException) {
            vonageLogger.e(TAG, "Unsupported captions translation language $languageCode", e)
        }
    }

    private fun setCaptions(enable: Boolean) {
        coroutineScope.launch {
            captionsEnabled = enable
            
            if (enable) {
                // Enable captions on all existing remote subscribers
                participants.values.filterIsInstance<ParticipantState>()
                    .forEach { participant -> 
                        participant.vonageSubscriber.subscribeToCaptions = true 
                    }
                
                subscribeOwnCaptions()
            } else {
                // Disable captions on all remote subscribers
                participants.values.filterIsInstance<ParticipantState>()
                    .forEach { participant -> 
                        participant.vonageSubscriber.subscribeToCaptions = false 
                    }
                
                // Clean up hidden self-subscriber
                cleanupHiddenSelfSubscriber()
                pendingSelfCaptionsSubscription = false
            }
        }
    }

    /**
     * Registers the publisher stream and creates the hidden self-captions subscriber, or defers
     * to [onStreamCreated] when the publisher stream isn't available yet. Used both by
     * [setCaptions] and by [restartOwnCaptions].
     */
    private fun subscribeOwnCaptions() {
        val publisherVonagePublisher = publisher()?.vonagePublisher
        val publisherStream = publisherVonagePublisher?.stream
        if (publisherStream != null) {
            // Ensure publisher stream is registered before subscribing
            session.registerPublisherStream(publisherVonagePublisher)
            createHiddenSelfSubscriber(publisherStream)
        } else {
            pendingSelfCaptionsSubscription = true
        }
    }

    /**
     * Creates a hidden subscriber for the publisher's own stream to receive self-captions.
     * Confirmed on device: unsubscribing from audio stops caption delivery, so it stays
     * subscribed muted via [VonageSubscriber.audioVolume] instead; video stays off.
     * Cancels any pending rebuild, and installs or discards the subscriber under
     * [selfCaptionsLock] so a concurrent rebuild or cleanup can't race the replacement.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun createHiddenSelfSubscriber(stream: VonageStream) {
        selfCaptionsRebuildJob?.cancel()
        selfCaptionsRebuildJob = coroutineScope.launch {
            if (!this@Call.coroutineScope.isActive || !captionsEnabled) return@launch
            try {
                // NonCancellable must be the sole context here, not combined with
                // Dispatchers.Main, or a cancellation can still discard the subscribe result.
                val subscriber = withContext(NonCancellable) {
                    withContext(Dispatchers.Main) {
                        session.subscribe(context, stream)
                    }
                }
                subscriber.subscribeToAudio = true
                subscriber.audioVolume = HIDDEN_SELF_SUBSCRIBER_MUTED_VOLUME
                subscriber.subscribeToVideo = false
                subscriber.subscribeToCaptions = true
                subscriber.setCaptionsListener(selfCaptionsDelegate)
                applyCaptionsTranslationIfSet(subscriber)
                // Re-checked (and replaced) under selfCaptionsLock: captionsEnabled or isActive
                // may have flipped, on another thread, between this check and the write below.
                synchronized(selfCaptionsLock) {
                    if (!captionsEnabled || !isActive) {
                        unsubscribeHiddenSelfSubscriber(subscriber)
                    } else {
                        val previousSubscriber = selfCaptionsSubscriber
                        selfCaptionsSubscriber = subscriber
                        previousSubscriber?.let(::unsubscribeHiddenSelfSubscriber)
                        vonageLogger.d(TAG, "Created hidden self-captions subscriber for stream ${stream.streamId}")
                    }
                }
            } catch (e: Exception) {
                vonageLogger.e(TAG, "Failed to create hidden self-captions subscriber", e)
            }
        }
    }

    /** Removes listeners and unsubscribes the hidden self-captions subscriber. */
    private fun cleanupHiddenSelfSubscriber() {
        synchronized(selfCaptionsLock) {
            selfCaptionsSubscriber?.let { subscriber ->
                selfCaptionsSubscriber = null
                unsubscribeHiddenSelfSubscriber(subscriber)
            }
        }
    }

    /**
     * Unsubscribes [subscriber] from the session. The server may have already destroyed it
     * (e.g. during a session migration), so a failing `unsubscribe` is logged and never prevents
     * creating a new hidden subscriber.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun unsubscribeHiddenSelfSubscriber(subscriber: VonageSubscriber) {
        subscriber.setCaptionsListener(null)
        try {
            session.unsubscribe(subscriber)
            vonageLogger.d(TAG, "Cleaned up hidden self-captions subscriber")
        } catch (e: Exception) {
            vonageLogger.e(TAG, "Failed to unsubscribe hidden self-captions subscriber", e)
        }
    }
    //endregion

    //region Subscribers

    /**
     * Creates and subscribes to a remote participant's stream.
     */
    private fun addSubscriber(stream: VonageStream) {
        vonageLogger.d(TAG, "Add subscriber ${stream.name} [${stream.streamId}]")
        val onFailure = CoroutineExceptionHandler { _, e ->
            vonageLogger.e(TAG, "Subscriber ${stream.streamId} failed", e)
        }
        val previous = subscriberJobs[stream.streamId]?.apply { cancel() }
        val job = coroutineScope.launch(callStateDispatcher + onFailure) {
            // Two live subscribers to the same stream must never overlap.
            previous?.join()
            runSubscriber(stream)
        }
        subscriberJobs[stream.streamId] = job
        job.invokeOnCompletion { subscriberJobs.remove(stream.streamId, job) }
    }

    /**
     * Removes a subscriber when their stream is dropped.
     */
    private fun removeSubscriber(stream: VonageStream) {
        // Left in the map until it completes, so a re-add can wait for the release.
        subscriberJobs[stream.streamId]?.cancel()
    }

    private suspend fun runSubscriber(stream: VonageStream) {
        var created: ParticipantState? = null
        try {
            // The block can complete after cancellation; `created` lets finally release it.
            withContext(Dispatchers.Main) { created = createParticipantOrNull(stream) }
            val participant = created ?: return
            participant.registerListeners()
            participants[stream.streamId] = participant
            updateParticipants()
            coroutineScope {
                launch(coroutineDispatcher) { participant.setup() }
                participant.audioLevel.collect { movingAvg ->
                    activeSpeakerTracker.onSubscriberAudioLevelUpdated(
                        streamId = participant.id,
                        movingAvg = movingAvg,
                    )
                }
            }
        } finally {
            val participant = created
            // On endSession, session.disconnect() tears the subscribers down instead.
            if (participant != null && this@Call.coroutineScope.isActive) {
                withContext(NonCancellable) { releaseSubscriber(participant) }
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun createParticipantOrNull(stream: VonageStream): ParticipantState? {
        var subscriber: VonageSubscriber? = null
        return try {
            subscriber = session.subscribe(context, stream)
            subscriber.setCaptionsListener(captionsDelegate)
            subscriber.subscribeToCaptions = captionsEnabled
            applyCaptionsTranslationIfSet(subscriber)
            ParticipantState(vonageSubscriber = subscriber)
        } catch (e: Exception) {
            vonageLogger.e(TAG, "Failed to add subscriber ${stream.streamId}", e)
            subscriber?.let { session.unsubscribe(it) }
            null
        }
    }

    private suspend fun releaseSubscriber(participant: ParticipantState) {
        if (participants.remove(participant.id, participant)) {
            activeSpeakerTracker.onSubscriberDestroyed(participant.id)
            updateParticipants()
        }
        withContext(Dispatchers.Main) {
            if (this@Call.coroutineScope.isActive) participant.clean(session)
        }
    }
    //endregion

    /**
     * Updates participant visibility based on UI snapshot state.
     *
     * Optimizes bandwidth by disabling video for off-screen participants while
     * ensuring the active speaker always has video enabled.
     *
     * @param snapshotFlow Flow emitting lists of currently visible participant IDs
     */
    override fun updateParticipantVisibilityFlow(snapshotFlow: Flow<List<String>>) {
        if (!VISIBILITY_MONITOR_ENABLED) return
        participantsOnScreenJob?.cancel()
        participantsOnScreenJob = coroutineScope.launch {
            snapshotFlow
                .distinctUntilChanged()
                .collectLatest { visibleParticipants ->
                    if (visibleParticipants.isEmpty()) return@collectLatest
                    val activeSpeakerId = activeSpeaker.value?.id
                    participants.forEach { (key, participantState) ->
                        if (participantState.isPublisher) return@forEach
                        val isVisible =
                            visibleParticipants.contains(key) || (key == activeSpeakerId)
                        participantState.changeVisibility(isVisible)
                    }
                }
        }
    }

    /**
     * Starts monitoring active speaker changes and updates visibility accordingly.
     * Ensures the active speaker is always visible even if scrolled off-screen.
     * Screen sharing participants are automatically set as the active speaker.
     * Audio-only participants are also promotable to the spotlight.
     *
     * Also observes [ActiveSpeakerTracker.currentActiveSpeaker] to detect when audio goes
     * silent (streamId becomes null) and restores the latest-joiner fallback in that case.
     */
    private fun startActiveSpeakerTracker() {
        activeSpeakerTrackerJob?.cancel()
        // Debounce audio-driven speaker switches here so rapid level changes don't cause
        // spotlight flickering. Join/leave writes in updateParticipants() bypass this by
        // writing directly to _activeSpeaker, which is now undebounced on the public flow.
        activeSpeakerTrackerJob = activeSpeakerTracker.activeSpeakerChanges
            .debounce(ACTIVE_SPEAKER_DEBOUNCE_MILLIS)
            .onEach { payload ->
                participants[payload.newActiveSpeaker.streamId]?.let { mainSpeaker ->
                    // Screen share always wins regardless of camera state.
                    val screenSharingParticipant = participants.values.firstScreenSharing()
                    when {
                        screenSharingParticipant != null -> {
                            _activeSpeaker.update { screenSharingParticipant }
                        }
                        // Do not promote a participant whose camera is off to active speaker —
                        // placing a blank tile in the spotlight is worse than keeping the current
                        // speaker or the latest-joiner fallback.
                        !mainSpeaker.isCameraEnabled.value -> Unit
                        else -> {
                            _activeSpeaker.update { mainSpeaker }
                        }
                    }
                }
            }
            .launchIn(coroutineScope)

        // When the tracker resets to silence (streamId == null — triggered by
        // onSubscriberDestroyed), revert the spotlight to the latest joiner instead of
        // keeping the departed speaker or going blank.
        activeSpeakerTracker.currentActiveSpeaker
            .onEach { info ->
                if (info.streamId == null) {
                    _activeSpeaker.update { latestJoinerFallback() }
                }
            }
            .launchIn(coroutineScope)
    }

    /**
     * Returns the participant with the highest [Participant.creationTime] across all current
     * participants (including the local publisher), or `null` when the call has no participants.
     *
     * Used as the spotlight fallback when no one is actively speaking.
     */
    private fun latestJoinerFallback(): Participant? =
        participants.values.maxByOrNull { it.creationTime }

    /**
     * Updates the participants flow and count whenever the participants map changes.
     * Also updates active speaker if a screen sharing participant is present.
     * If the current active speaker left, falls back to the latest joiner.
     */
    private fun updateParticipants() {
        _participantsInternalFlow.update { participants.values.toImmutableList() }
        _participantsCount.update { participants.size }

        // Set screen sharing participant as active speaker
        val screenSharingParticipant = participants.values.firstScreenSharing()
        // Update active speaker: prioritize screen sharing, keep current speaker if still present,
        // otherwise fall back to the latest joiner (or null if the call is empty).
        _activeSpeaker.update { currentSpeaker ->
            val hasRealSpeaker = activeSpeakerTracker.currentActiveSpeaker.value.streamId != null
            when {
                screenSharingParticipant != null -> screenSharingParticipant
                // Keep a real (audio-detected) active speaker if they're still in the call.
                hasRealSpeaker && currentSpeaker != null && participants.containsKey(currentSpeaker.id) -> currentSpeaker
                // No real speaker — always show the latest joiner as fallback.
                else -> latestJoinerFallback()
            }
        }
    }

    companion object {
        private const val TAG: String = "CallFacade"
        private const val SUBSCRIBE_TIMEOUT_MILLIS = 10000L
        const val PUBLISHER_ID: String = "publisher"
        const val PUBLISHER_SCREEN_ID: String = "publisher-screen"

        private const val PARTICIPANTS_DEBOUNCE_MILLIS = 100L
        private const val ACTIVE_SPEAKER_DEBOUNCE_MILLIS = 250L
        private const val VISIBILITY_MONITOR_ENABLED = false
        private const val DEGRADATION_PREF_RESTART_DELAY_MS = 200L
        private const val HIDDEN_SELF_SUBSCRIBER_MUTED_VOLUME = 0.0
    }
}
