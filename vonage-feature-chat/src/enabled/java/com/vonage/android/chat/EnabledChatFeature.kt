package com.vonage.android.chat

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.vonage.android.chat.EnabledChatNotifications.Companion.NOTIFICATION_CHANNEL_ID

class EnabledChatFeature(
    private val context: Context,
) : ChatFeature {

    override fun createNotificationChannel(manager: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val chatChannel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                context.getString(R.string.chat_notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            manager.createNotificationChannel(chatChannel)
        }
    }
}
