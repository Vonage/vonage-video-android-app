package com.vonage.android.meetingroom.internal.factory

import com.vonage.android.captions.CaptionsSignalPlugin
import com.vonage.android.captions.VonageCaptions
import com.vonage.android.captions.di.CaptionsModule
import com.vonage.android.vera.api.VeraApiClient

@Suppress("UNUSED_PARAMETER")
internal fun createVonageCaptions(apiClient: VeraApiClient): VonageCaptions =
    CaptionsModule.provideVonageCaptions(apiClient)

@Suppress("UNUSED_PARAMETER")
internal fun createCaptionsSignalPlugin(captions: VonageCaptions): CaptionsSignalPlugin =
    CaptionsModule.provideCaptionsSignalPlugin(captions)
