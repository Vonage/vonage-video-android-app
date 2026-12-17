package com.vonage.android.chat

import android.content.Context
import com.vonage.android.kotlin.signal.ChatSignalPlugin

object ChatModule {

    @Suppress("UnusedParameter")
    fun provideChatFeature(context: Context): ChatFeature =
        DisabledChatFeature()

    @Suppress("UnusedParameter")
    fun provideChatSignalPlugin(context: Context): ChatSignalPlugin =
        DisabledChatSignalPlugin()
}
