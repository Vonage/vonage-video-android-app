package com.vonage.android.di

import android.content.Context
import com.vonage.android.archiving.VonageArchiving
import com.vonage.android.archiving.di.ArchivingModule
import com.vonage.android.captions.VonageCaptions
import com.vonage.android.captions.di.CaptionsModule
import com.vonage.android.chat.ChatFeature
import com.vonage.android.chat.ChatModule
import com.vonage.android.config.GetConfig
import com.vonage.android.data.network.interceptor.E2eExpiredSessionKeyInterceptor
import com.vonage.android.kotlin.signal.ChatSignalPlugin
import com.vonage.android.meetingroom.api.SessionKeyHolder
import com.vonage.android.meetingroom.api.SessionKeyProvider
import com.vonage.android.reactions.ReactionSignalPlugin
import com.vonage.android.reactions.di.ReactionsModule
import com.vonage.android.screensharing.VonageScreenSharing
import com.vonage.android.screensharing.di.ScreenSharingModule
import com.vonage.android.data.storage.DataStoreCallSettingsStorage
import com.vonage.android.settings.CallSettingsHolder
import com.vonage.android.vera.api.VeraApiClient
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import dagger.hilt.EntryPoint

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CallSettingsHolderEntryPoint {
    fun callSettingsHolder(): CallSettingsHolder
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SessionKeyHolderEntryPoint {
    fun sessionKeyHolder(): SessionKeyHolder
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface E2eInterceptorsEntryPoint {
    fun e2eExpiredSessionKeyInterceptor(): E2eExpiredSessionKeyInterceptor
}

@Module
@InstallIn(SingletonComponent::class)
object FeaturesModule {

    @Singleton
    @Provides
    fun provideVonageArchiving(apiClient: VeraApiClient, getConfig: GetConfig): VonageArchiving {
        val config = getConfig()
        return ArchivingModule.provideVonageArchiving(
            apiClient = apiClient,
            recordingEnabled = config.allowArchiving,
            transcriptionEnabled = config.allowPostCallTranscription,
        )
    }

    @Singleton
    @Provides
    fun provideVonageCaptions(apiClient: VeraApiClient): VonageCaptions =
        CaptionsModule.provideVonageCaptions(apiClient)

    @Provides
    fun provideChatFeature(
        @ApplicationContext context: Context,
    ): ChatFeature =
        ChatModule.provideChatFeature(context)

    @Provides
    fun provideChatSignalPlugin(
        @ApplicationContext context: Context,
    ): ChatSignalPlugin =
        ChatModule.provideChatSignalPlugin(context)

    @Provides
    fun provideReactionSignalPlugin(): ReactionSignalPlugin =
        ReactionsModule.provideReactionSignalPlugin()

    @Singleton
    @Provides
    fun provideVonageScreenSharing(
        @ApplicationContext context: Context,
    ): VonageScreenSharing =
        ScreenSharingModule.provideVonageScreenSharing(context)

    @Singleton
    @Provides
    fun provideCallSettingsHolder(
        storage: DataStoreCallSettingsStorage,
        getConfig: GetConfig,
    ): CallSettingsHolder =
        CallSettingsHolder(
            storage = storage,
            captionsTranslationAllowed = getConfig().let { it.allowCaptions && it.allowCaptionTranslation },
        )

    /** Shared with the meeting room so the goodbye screen can list the session recordings. */
    @Singleton
    @Provides
    fun provideSessionKeyHolder(): SessionKeyHolder = SessionKeyHolder()

    @Provides
    fun provideSessionKeyProvider(holder: SessionKeyHolder): SessionKeyProvider = holder

}
