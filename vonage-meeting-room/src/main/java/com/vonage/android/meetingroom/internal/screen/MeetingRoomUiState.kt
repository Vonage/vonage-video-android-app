package com.vonage.android.meetingroom.internal.screen

import androidx.compose.runtime.Immutable
import com.vonage.android.archiving.ArchivingUiState
import com.vonage.android.captions.CaptionsNotice
import com.vonage.android.captions.CaptionsUiState
import com.vonage.android.fx.data.UserBackgroundRepository
import com.vonage.android.fx.ui.VideoBackgroundItem
import com.vonage.android.kotlin.model.CallFacade
import com.vonage.android.meetingroom.api.MeetingRoomFeature
import com.vonage.android.meetingroom.api.MeetingRoomLayoutMode
import com.vonage.android.screensharing.ScreenSharingState
import com.vonage.audioselector.AudioDevicesState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

@Immutable
internal data class MeetingRoomUiState(
    val roomName: String,
    val archivingUiState: ArchivingUiState = ArchivingUiState.IDLE,
    /** Post-call transcription archive, tracked separately so it can run alongside a recording. */
    val transcriptionUiState: ArchivingUiState = ArchivingUiState.IDLE,
    val captionsUiState: CaptionsUiState = CaptionsUiState.IDLE,
    val screenSharingState: ScreenSharingState = ScreenSharingState.IDLE,
    val audioDevicesState: AudioDevicesState? = null,
    val call: CallFacade? = null,
    val isLoading: Boolean = false,
    val isError: Boolean = false,
    val errorMessage: String? = null,
    /** The session key from `createSession` had already expired, so the room was never joined. */
    val isSessionKeyExpired: Boolean = false,
    val isEndCall: Boolean = false,
    val layoutType: CallLayoutType = CallLayoutType.ADAPTIVE_GRID,
    val allowMicrophoneControl: Boolean = true,
    val allowCameraControl: Boolean = true,
    val allowShowParticipantList: Boolean = true,
    val allowDeviceSelection: Boolean = true,
    val allowFeedback: Boolean = true,
    val allowSettings: Boolean = true,
    val backgrounds: ImmutableList<VideoBackgroundItem> = persistentListOf(),
    val remainingBackgroundSlots: Int = UserBackgroundRepository.MAX_USER_BACKGROUNDS,
    /** Runtime feature set — applied on top of compile-time flavor toggles. */
    val enabledFeatures: Set<MeetingRoomFeature> = MeetingRoomFeature.all,
    val recordingStartedByOthers: Boolean = false,
    /** Transient "transcription started/stopped" toast; null when nothing is shown. */
    val transcriptionNotification: TranscriptionNotification? = null,
    /** Transient "captions restart failed" toast; null when nothing is shown. */
    val captionsNotice: CaptionsNotice? = null,
)

internal enum class TranscriptionNotification {
    STARTED,
    STOPPED,
}

internal enum class CallLayoutType {
    SPEAKER_LAYOUT,
    ADAPTIVE_GRID,
}

/** Maps the public [MeetingRoomLayoutMode] onto the internal [CallLayoutType]. */
internal fun MeetingRoomLayoutMode.toCallLayoutType(): CallLayoutType = when (this) {
    MeetingRoomLayoutMode.GRID -> CallLayoutType.ADAPTIVE_GRID
    MeetingRoomLayoutMode.ACTIVE_SPEAKER -> CallLayoutType.SPEAKER_LAYOUT
}
