package com.vonage.android.meetingroom.internal.service

import android.app.NotificationManager
import android.os.Build
import com.vonage.android.chat.ChatFeature
import com.vonage.android.screensharing.VonageScreenSharing

/**
 * Without these channels the screen-sharing `startForeground` crashes the host and chat
 * notifications are dropped. Uses the features' own channel IDs; safe to call repeatedly.
 */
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
