package com.vonage.android.meetingroom.internal.screen.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import com.vonage.android.compose.components.NotificationToast
import com.vonage.android.compose.theme.VonageVideoTheme
import com.vonage.android.captions.CaptionsNotice
import com.vonage.android.compose.vivid.icons.VividIcons
import com.vonage.android.compose.vivid.icons.solid.ClosedCaptioningOff
import com.vonage.android.compose.vivid.icons.solid.Rec
import com.vonage.android.compose.vivid.icons.solid.VoicemailTranscript
import com.vonage.android.meetingroom.R
import com.vonage.android.meetingroom.internal.screen.TranscriptionNotification
import kotlinx.coroutines.delay

private const val OVERLAY_ZINDEX = 11F
private const val OVERLAY_DURATION_MS = 4000L

/**
 * Recording, transcription and captions-restart-failed toasts, stacked so they stay readable
 * when more than one fires together.
 */
@Composable
internal fun ArchiveNotificationOverlay(
    isRecordingStartedByOthers: Boolean,
    transcriptionNotification: TranscriptionNotification?,
    captionsNotice: CaptionsNotice?,
    modifier: Modifier = Modifier,
) {
    var showRecordingToast by remember { mutableStateOf(false) }

    // Show overlay when recording starts, auto-dismiss after duration
    LaunchedEffect(isRecordingStartedByOthers) {
        if (isRecordingStartedByOthers) {
            showRecordingToast = true
            delay(OVERLAY_DURATION_MS)
            showRecordingToast = false
        }
    }

    Column(
        modifier = modifier
            .zIndex(OVERLAY_ZINDEX)
            .fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(VonageVideoTheme.dimens.spaceSmall, Alignment.Bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            visible = showRecordingToast,
            enter = toastEnter,
            exit = toastExit,
        ) {
            NotificationToast(
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                icon = VividIcons.Solid.Rec,
                text = stringResource(R.string.recording_started_notification),
            )
        }
        // The view model clears the notification after its duration; AnimatedContent keeps the
        // previous toast on screen while it animates out.
        AnimatedContent(
            targetState = transcriptionNotification,
            transitionSpec = { toastEnter togetherWith toastExit },
            label = "transcription-notification",
        ) { notification ->
            if (notification != null) {
                NotificationToast(
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    icon = VividIcons.Solid.VoicemailTranscript,
                    text = stringResource(
                        when (notification) {
                            TranscriptionNotification.STARTED -> R.string.transcription_started_notification
                            TranscriptionNotification.STOPPED -> R.string.transcription_stopped_notification
                        },
                    ),
                )
            }
        }
        // The view model clears the notice after its duration; AnimatedContent keeps the
        // previous toast on screen while it animates out.
        AnimatedContent(
            targetState = captionsNotice,
            transitionSpec = { toastEnter togetherWith toastExit },
            label = "captions-notice",
        ) { notice ->
            if (notice != null) {
                NotificationToast(
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    icon = VividIcons.Solid.ClosedCaptioningOff,
                    text = stringResource(
                        when (notice) {
                            CaptionsNotice.RESTART_FAILED -> R.string.captions_restart_failed
                        },
                    ),
                )
            }
        }
    }
}

private val toastEnter = slideInVertically { -it } + fadeIn()
private val toastExit = slideOutVertically { -it } + fadeOut()
