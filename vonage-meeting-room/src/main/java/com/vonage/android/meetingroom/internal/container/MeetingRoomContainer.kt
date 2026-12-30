package com.vonage.android.meetingroom.internal.container

import android.app.NotificationManager
import android.content.Context
import com.vonage.android.archiving.VonageArchiving
import com.vonage.android.archiving.di.ArchivingModule
import com.vonage.android.captions.CaptionsSignalPlugin
import com.vonage.android.captions.VonageCaptions
import com.vonage.android.chat.ChatModule
import com.vonage.android.fx.data.BackgroundEffectsRepository
import com.vonage.android.fx.data.DefaultBackgroundEffectsRepository
import com.vonage.android.fx.data.DefaultUserBackgroundRepository
import com.vonage.android.fx.data.GetBackgroundsUseCase
import com.vonage.android.fx.data.UserBackgroundRepository
import com.vonage.android.kotlin.VonageVideoClient
import com.vonage.android.kotlin.internal.PublisherFactory
import com.vonage.android.kotlin.sdk.VonageSdkFactory
import com.vonage.android.kotlin.signal.ChatSignalPlugin
import com.vonage.android.meetingroom.api.MeetingRoomFeature
import com.vonage.android.meetingroom.api.MeetingRoomPrebuilt
import com.vonage.android.meetingroom.api.SessionKeyHolder
import com.vonage.android.meetingroom.internal.factory.createCaptionsSignalPlugin
import com.vonage.android.meetingroom.internal.factory.createVonageCaptions
import com.vonage.android.meetingroom.internal.factory.createVonageScreenSharing
import com.vonage.android.meetingroom.internal.service.MeetingRoomForegroundServiceHandler
import com.vonage.android.meetingroom.internal.service.createFeatureNotificationChannels
import com.vonage.android.meetingroom.internal.util.ActivityContextHolder
import com.vonage.android.reactions.ReactionSignalPlugin
import com.vonage.android.reactions.di.ReactionsModule
import com.vonage.android.screensharing.VonageScreenSharing
import com.vonage.android.settings.CallSettingsHolder
import com.vonage.android.vera.api.AuthTokenProvider
import com.vonage.android.vera.api.VeraApiClient
import com.vonage.android.vera.api.session.SessionApi
import com.vonage.audioselector.AudioDeviceSelector
import com.vonage.audioselector.AudioDevicesHandler
import com.vonage.audioselector.VeraAudioDevice
import kotlinx.coroutines.Dispatchers

/**
 * Manual DI container for the meeting room session.
 *
 * All dependencies are created lazily and scoped to the lifetime of this container, which
 * is tied to the [MeetingRoomViewModel]. No Hilt or any other DI framework is used.
 */
internal class MeetingRoomContainer(
    private val applicationContext: Context,
    val prebuilt: MeetingRoomPrebuilt,
) {

    private val apiClient: VeraApiClient by lazy {
        VeraApiClient.Builder(prebuilt.baseUrl)
            .logBodies(prebuilt.isDebug)
            .authTokenProvider(prebuilt.authTokenProvider?.let { provider -> AuthTokenProvider(provider::currentToken) })
            .apply { prebuilt.interceptors.forEach(::addInterceptor) }
            .build()
    }

    val sessionApi: SessionApi by lazy {
        apiClient.session
    }

    val sessionKeyHolder: SessionKeyHolder by lazy {
        prebuilt.sessionKeyHolder ?: SessionKeyHolder()
    }

    private val chatSignalPlugin: ChatSignalPlugin by lazy {
        ChatModule.provideChatSignalPlugin(applicationContext)
    }

    private val reactionSignalPlugin: ReactionSignalPlugin by lazy {
        ReactionsModule.provideReactionSignalPlugin()
    }

    private val veraAudioDevice: VeraAudioDevice by lazy {
        VeraAudioDevice(applicationContext)
    }

    private val sdkFactory: VonageSdkFactory by lazy {
        VonageSdkFactory.create(baseAudioDevice = veraAudioDevice)
    }

    private val publisherFactory: PublisherFactory by lazy {
        PublisherFactory(sdkFactory = sdkFactory)
    }

    val videoClient: VonageVideoClient by lazy {
        VonageVideoClient(
            context = applicationContext,
            sdkFactory = sdkFactory,
            publisherFactory = publisherFactory,
            signalPlugins = listOfNotNull(chatSignalPlugin, reactionSignalPlugin, captionsSignalPlugin),
        )
    }

    val vonageArchiving: VonageArchiving by lazy {
        ArchivingModule.provideVonageArchiving(
            apiClient = apiClient,
            recordingEnabled = MeetingRoomFeature.ARCHIVING in prebuilt.enabledFeatures,
            transcriptionEnabled = MeetingRoomFeature.POST_CALL_TRANSCRIPTION in prebuilt.enabledFeatures,
        )
    }

    val vonageCaptions: VonageCaptions by lazy {
        createVonageCaptions(apiClient)
    }

    private val captionsSignalPlugin: CaptionsSignalPlugin by lazy {
        createCaptionsSignalPlugin(vonageCaptions)
    }

    val vonageScreenSharing: VonageScreenSharing by lazy {
        createVonageScreenSharing(applicationContext)
    }

    val callSettingsHolder: CallSettingsHolder by lazy {
        prebuilt.callSettingsHolder ?: CallSettingsHolder()
    }

    val foregroundServiceHandler: MeetingRoomForegroundServiceHandler by lazy {
        val handler = MeetingRoomForegroundServiceHandler(applicationContext)
        handler.createNotificationChannel()
        handler
    }

    val audioDevicesHandler: AudioDevicesHandler by lazy {
        val audioDeviceSelector = AudioDeviceSelector(
            context = applicationContext,
            dispatcher = Dispatchers.Default,
        )
        AudioDevicesHandler(audioDeviceSelector)
    }

    val activityContextHolder: ActivityContextHolder by lazy {
        ActivityContextHolder()
    }

    private val backgroundEffectsRepository: BackgroundEffectsRepository by lazy {
        DefaultBackgroundEffectsRepository(applicationContext)
    }

    internal val userBackgroundRepository: UserBackgroundRepository by lazy {
        DefaultUserBackgroundRepository(applicationContext)
    }

    val getBackgroundsUseCase: GetBackgroundsUseCase by lazy {
        GetBackgroundsUseCase(backgroundEffectsRepository, userBackgroundRepository)
    }

    // Must stay after the property declarations so the delegates are initialized.
    init {
        createFeatureNotificationChannels(
            manager = applicationContext.getSystemService(NotificationManager::class.java),
            chatFeature = ChatModule.provideChatFeature(applicationContext),
            screenSharing = vonageScreenSharing,
        )
    }
}
