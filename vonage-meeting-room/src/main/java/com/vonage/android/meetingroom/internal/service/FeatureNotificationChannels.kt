package com.vonage.android.meetingroom.internal.service

import android.app.NotificationManager
import android.os.Build
import com.vonage.android.chat.ChatFeature
import com.vonage.android.screensharing.VonageScreenSharing

internal fun createFeatureNotificationChannels(
    manager: NotificationManager,
    chatFeature: ChatFeature,
    screenSharing: VonageScreenSharing,
    sdkInt: Int = Build.VERSION.SDK_INT,
) {
    if (sdkInt < Build.VERSION_CODES.O) return
    chatFeature.createNotificationChannel(manager)
    screenSharing.createNotificationChannel(manager)
}
