package com.vonage.android.screen.goodbye

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.vonage.android.R
import com.vonage.android.archiving.Archive
import com.vonage.android.archiving.ArchiveId
import com.vonage.android.archiving.ArchiveListStyle
import com.vonage.android.archiving.ArchiveStatus
import com.vonage.android.archiving.ui.ArchivesContainer
import com.vonage.android.compose.layout.TwoPaneScaffold
import com.vonage.android.compose.theme.VonageVideoTheme
import com.vonage.android.screen.components.TopBanner
import com.vonage.android.screen.goodbye.GoodbyeScreenTestTags.GOODBYE_ARCHIVES_CONTAINER_TAG
import com.vonage.android.screen.goodbye.GoodbyeScreenTestTags.GOODBYE_HEADER_TAG
import com.vonage.android.screen.goodbye.GoodbyeScreenTestTags.GOODBYE_REJOIN_CONTAINER_TAG
import com.vonage.android.screen.goodbye.GoodbyeScreenTestTags.GOODBYE_SCREEN_TAG
import com.vonage.android.screen.goodbye.components.GoodbyeScreenHeader
import com.vonage.android.screen.goodbye.components.RejoiningContainer
import kotlinx.collections.immutable.persistentListOf
import java.text.SimpleDateFormat

@Composable
fun GoodbyeScreen(
    actions: GoodbyeScreenActions,
    uiState: GoodbyeScreenUiState,
    modifier: Modifier = Modifier,
) {
    val locale = LocalLocale.current
    val dateFormat = remember(locale) { SimpleDateFormat("dd MMM y HH:mm", locale.platformLocale) }
    TwoPaneScaffold(
        modifier = modifier
            .testTag(GOODBYE_SCREEN_TAG)
            .fillMaxSize(),
        topBar = { TopBanner(onBack = actions.onReEnter) },
        firstPane = {
            GoodbyeScreenHeader(
                modifier = Modifier
                    .testTag(GOODBYE_HEADER_TAG)
                    .padding(VonageVideoTheme.dimens.paddingLarge)
                    .widthIn(0.dp, MAX_PANE_WIDTH.dp),
            )
        },
        secondPane = {
            Column(
                modifier = Modifier
                    .widthIn(0.dp, MAX_PANE_WIDTH.dp),
                verticalArrangement = Arrangement.spacedBy(VonageVideoTheme.dimens.spaceDefault),
            ) {
                RejoiningContainer(
                    modifier = Modifier
                        .testTag(GOODBYE_REJOIN_CONTAINER_TAG)
                        .background(VonageVideoTheme.colors.surface, VonageVideoTheme.shapes.small)
                        .padding(VonageVideoTheme.dimens.paddingLarge),
                    actions = actions,
                )
                when (uiState) {
                    is GoodbyeScreenUiState.Content -> {
                        ArchivesContainer(
                            modifier = Modifier
                                .testTag(GOODBYE_ARCHIVES_CONTAINER_TAG)
                                .background(VonageVideoTheme.colors.surface, VonageVideoTheme.shapes.small)
                                .padding(VonageVideoTheme.dimens.paddingLarge),
                            onDownloadArchive = actions.onDownloadArchive,
                            archives = uiState.archives,
                            style = ArchiveListStyle(
                                containerTitle = stringResource(R.string.recording_title),
                                emptyLabel = stringResource(R.string.recording_empty_title),
                                dateFormat = dateFormat,
                            )
                        )
                    }

                    else -> {}
                }
            }
        }
    )
}

private const val MAX_PANE_WIDTH = 550

@PreviewLightDark
@PreviewScreenSizes
@Composable
internal fun GoodbyeScreenPreview() {
    VonageVideoTheme {
        GoodbyeScreen(
            actions = GoodbyeScreenActions(),
            uiState = GoodbyeScreenUiState.Content(
                archives = persistentListOf(
                    Archive(
                        id = ArchiveId("1"),
                        name = "Recording 1",
                        url = "url",
                        status = ArchiveStatus.AVAILABLE,
                        createdAt = 1231,
                        duration = 123,
                        size = 123123,
                    ),
                    Archive(
                        id = ArchiveId("2"),
                        name = "Recording 2",
                        url = "url",
                        status = ArchiveStatus.PENDING,
                        createdAt = 1231,
                        duration = 123,
                        size = 123123,
                    ),
                    Archive(
                        id = ArchiveId("3"),
                        name = "Recording 3",
                        url = "url",
                        status = ArchiveStatus.FAILED,
                        createdAt = 1231,
                        duration = 123,
                        size = 123123,
                    ),
                )
            ),
        )
    }
}
