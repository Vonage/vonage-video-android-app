package com.vonage.android.screen.waiting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vonage.android.compose.layout.TwoPaneScaffold
import com.vonage.android.compose.preview.buildPublisher
import com.vonage.android.compose.theme.VonageVideoTheme
import com.vonage.android.kotlin.model.VideoEffect
import com.vonage.android.meetingroom.api.PublisherSettings
import com.vonage.android.audiofx.R as AudioFxR
import com.vonage.android.compose.components.audio.AudioDevicesMenu
import com.vonage.android.fx.rememberNoiseSuppression
import com.vonage.android.fx.ui.NoiseSuppressorToggle
import com.vonage.android.fx.ui.VideoEffectsScreen
import com.vonage.android.screen.components.audio.TestSpeaker
import com.vonage.android.screen.waiting.WaitingRoomTestTags.WAITING_ROOM_SCREEN_TAG
import com.vonage.android.screen.waiting.components.DeviceSelectionPanel
import com.vonage.android.screen.waiting.components.JoinRoomSection
import com.vonage.android.screen.waiting.components.VideoControlPanel
import com.vonage.android.screen.waiting.components.VideoPreviewContainer
import com.vonage.android.screen.waiting.components.WaitingRoomTopBar
import kotlinx.coroutines.launch

@Suppress("LongMethod", "CyclomaticComplexMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaitingRoomScreen(
    uiState: WaitingRoomUiState,
    actions: WaitingRoomActions,
    modifier: Modifier = Modifier,
    navigateToRoom: (String, PublisherSettings) -> Unit = { _, _ -> },
    navigateToSettings: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val videoEffectsSheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var showAudioDeviceSelector by remember { mutableStateOf(false) }

    var showVideoEffects by remember { mutableStateOf(false) }
    var selectedEffect by remember { mutableStateOf<VideoEffect>(VideoEffect.None) }

    val effectsActions = remember(actions) {
        actions.copy(
            onOpenVideoEffects = { showVideoEffects = true },
        )
    }

    LaunchedEffect(uiState.isSuccess) {
        if (uiState.isSuccess) {
            navigateToRoom(uiState.roomName, uiState.joinSettings)
        }
    }

    if (showAudioDeviceSelector) {
        ModalBottomSheet(
            onDismissRequest = { showAudioDeviceSelector = false },
            sheetState = sheetState,
        ) {
            uiState.audioDevicesState?.let { audioDevicesState ->
                val noiseSuppression by rememberNoiseSuppression(uiState.publisher)
                    .collectAsStateWithLifecycle()

                AudioDevicesMenu(
                    audioDevicesState = audioDevicesState,
                    onDismissRequest = {
                        scope.launch {
                            sheetState.hide()
                            showAudioDeviceSelector = false
                        }
                    },
                ) {
                    NoiseSuppressorToggle(
                        title = stringResource(AudioFxR.string.advanced_noise_suppression),
                        isChecked = noiseSuppression.isEnabled(),
                        onCheckedChange = { _ -> uiState.publisher?.toggleNoiseSuppression() },
                    )
                    if (uiState.allowAudioDiagnostics) {
                        TestSpeaker()
                    }
                }
            }
        }
    }

    TwoPaneScaffold(
        modifier = modifier.testTag(WAITING_ROOM_SCREEN_TAG).fillMaxSize(),
        topBar = {
            WaitingRoomTopBar(
                actions = actions,
                navigateToSettings = navigateToSettings,
                allowSettings = uiState.allowSettings,
            )
        },
        firstPane = {
            Column(
                modifier = Modifier
                    .padding(vertical = VonageVideoTheme.dimens.paddingDefault)
                    .widthIn(0.dp, MAX_PANE_WIDTH.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(VonageVideoTheme.dimens.spaceSmall),
            ) {
                uiState.publisher?.let {
                    VideoPreviewContainer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .requiredHeight(245.dp),
                        publisher = uiState.publisher,
                        name = uiState.userName,
                    ) {
                        VideoControlPanel(
                            modifier = Modifier.padding(bottom = VonageVideoTheme.dimens.paddingSmall),
                            publisher = uiState.publisher,
                            allowMicrophoneControl = uiState.allowMicrophoneControl,
                            allowCameraControl = uiState.allowCameraControl,
                            actions = effectsActions,
                        )
                    }
                }
                if (uiState.allowDeviceSelection) {
                    DeviceSelectionPanel(
                        modifier = Modifier
                            .padding(horizontal = VonageVideoTheme.dimens.paddingDefault),
                        onMicDeviceSelect = { showAudioDeviceSelector = true },
                        onCameraDeviceSelect = actions.onCameraSwitch,
                    )
                }
            }
        },
        secondPane = {
            JoinRoomSection(
                modifier = Modifier
                    .widthIn(0.dp, MAX_PANE_WIDTH.dp),
                roomName = uiState.roomName,
                username = uiState.userName,
                isUserNameValid = uiState.isUserNameValid,
                onUsernameChange = actions.onUserNameChange,
                onJoinRoom = actions.onJoinRoom,
            )
        }
    )

    if (showVideoEffects) {
        ModalBottomSheet(
            onDismissRequest = { showVideoEffects = false },
            sheetState = videoEffectsSheetState,
        ) {
            // Sync selectedEffect to the real publisher's current effect each time the sheet
            // opens, so the grid always highlights the correct initial selection (for example a
            // background restored from storage).
            LaunchedEffect(showVideoEffects) {
                if (showVideoEffects) {
                    selectedEffect = uiState.publisher?.videoEffect?.value ?: VideoEffect.None
                }
            }
            // Reset the local selection if the active background was deleted while the sheet is open.
            // Guard with isNotEmpty() so the effect doesn't fire while the list is still
            // loading (empty initial state would otherwise clear any active selection).
            LaunchedEffect(uiState.backgrounds) {
                val current = selectedEffect
                if (current is VideoEffect.BackgroundImage &&
                    uiState.backgrounds.isNotEmpty() &&
                    uiState.backgrounds.none { it.id == current.id }
                ) {
                    selectedEffect = VideoEffect.None
                }
            }
            VideoEffectsScreen(
                backgrounds = uiState.backgrounds,
                selectedEffect = selectedEffect,
                remainingBackgroundSlots = uiState.remainingBackgroundSlots,
                onEffectSelect = { effect ->
                    selectedEffect = effect
                    actions.onApplyVideoEffect(effect)
                },
                onAddBackground = actions.onAddBackground,
                onDeleteBackground = actions.onDeleteBackground,
            )
        }
    }
}

private const val MAX_PANE_WIDTH = 550

@PreviewLightDark
@PreviewScreenSizes
@Composable
internal fun WaitingRoomScreenPreview() {
    VonageVideoTheme {
        WaitingRoomScreen(
            uiState = WaitingRoomUiState(
                roomName = "test-room-name",
                userName = "User Name",
                publisher = buildPublisher(),
                isSuccess = false,
            ),
            actions = WaitingRoomActions(),
        )
    }
}
