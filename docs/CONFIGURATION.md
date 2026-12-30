# Configuration

## Feature configuration

You can fork the repository and start modifying it for your needs, or configure features via the JSON files at the root of the repository without touching source code.

### `app-config.json`

Controls feature flags and application settings:

- Enable or disable features such as chat, captions, screen sharing, background blur, reactions, archiving, and more.
- The custom Gradle plugin (`JsonConfigPlugin`) reads this file at build time and generates both:
  - **`AppConfig.kt`** — runtime-accessible Kotlin constants
  - **`gradle/generated-config.properties`** — build properties used to select product flavor variants

After editing this file, always regenerate the configuration:

```bash
./gradlew generateVonageConfig
```

> **Never hand-edit** `gradle/generated-config.properties` — it is always overwritten by `generateVonageConfig`.

Every settings key Android reads has a default in
`build-tools/gradle-config-plugin/src/main/resources/android-config-defaults.json`. Because the file is shared
with iOS and React, it may omit keys Android needs: a missing key falls back to that default and the build logs
`jsonConfig: app-config.json: '<group>.<key>' is missing, using default <value>`. A key with the wrong type (for
example a string where a boolean is expected) fails the build with the key's path.

### Feature flavor variants

Some features use product flavors with `enabled`/`disabled` variants (for example, the `vonage-feature-chat` module). The correct variant is selected automatically based on the value in `app-config.json`; no manual flavor selection is needed.

For a deep dive into the full configuration plugin system (JSON schema, generated constants, multi-config setups, and troubleshooting), see [CONFIG-SYSTEM.md](CONFIG-SYSTEM.md).

> **Prefer a form editor?** Two editors write to the same files and run the regeneration task for you:
> - The config TUI in [`tools/config-tui-py`](../tools/config-tui-py/README.md) edits `app-config.json` and `theme.json`, validates them against the shared cross-platform schemas, and regenerates after each save.
> - The Android Studio plugin in [`vonage-config-idea-plugin`](../vonage-config-idea-plugin/README.md) shows both files in a **Vonage** tool window, where booleans in `app-config.json` can be toggled. It runs `generateVonageConfig` when `app-config.json` changes and `updateTheme` when `theme.json` changes, and adds theme color swatches and schema validation in the editor.

### Field reference

`app-config.json` follows a **shared cross-platform schema** that is also used by the React app, so
it contains a few fields that no Android code reads. These are kept deliberately, to keep the file
valid against the shared schema and interchangeable between platforms — they are **not** oversights,
and setting them has no effect on Android.

| Field | Effect on Android |
|---|---|
| `videoSettings.allowBackgroundEffects` | Background blur / virtual backgrounds |
| `videoSettings.allowCameraControl` | Camera toggle in waiting room and call |
| `videoSettings.allowVideoOnJoin` | Whether video starts enabled |
| `videoSettings.defaultResolution` | Capture resolution until the user picks one in the settings panel (a saved choice, including "Auto", wins). Must be one of `352x288`, `640x480`, `1280x720`, `1920x1080`; any other value falls back to `640x480` (the build logs a warning), as on iOS. |
| `audioSettings.allowAdvancedNoiseSuppression` | Noise suppression toggle |
| `audioSettings.allowAudioOnJoin` | Whether audio starts enabled |
| `audioSettings.allowMicrophoneControl` | Mic toggle in waiting room and call |
| `audioSettings.allowAudioDiagnostics` | "Test speakers" control in the audio device selector |
| `authSettings.allowAuthentication` | Okta sign-in — see [AUTHENTICATION.md](AUTHENTICATION.md). Android-specific; not part of the shared schema. |
| `waitingRoomSettings.allowDeviceSelection` | Device selection panel in the waiting room |
| `waitingRoomSettings.allowSettings` | Settings entry point in the waiting room top bar |
| `waitingRoomSettings.bypassWaitingRoom` | **Not implemented — parity only.** The waiting room also captures the display name, publisher preferences and permissions, so it is always shown. |
| `meetingRoomSettings.allowSettings` | In-call settings panel |
| `meetingRoomSettings.allowArchiving` | Session recording. Independent of `allowPostCallTranscription`. |
| `meetingRoomSettings.allowCaptions` | Live captions |
| `meetingRoomSettings.allowCaptionTranslation` | Captions translation language picker in the settings screen (Captions section); shown only when `allowCaptions` is also `true` (defaults to `false` when the key is missing). Translation runs per viewer through the Video SDK; the Vonage project must have caption translation enabled (private beta), and the backend's `CAPTIONS_TRANSLATION_LEVEL` controls how partial captions are translated. |
| `meetingRoomSettings.allowChat` | In-call chat |
| `meetingRoomSettings.allowDeviceSelection` | Audio output selector in the call |
| `meetingRoomSettings.allowEmojis` | Emoji reactions |
| `meetingRoomSettings.allowFeedback` | "Report an issue" control |
| `meetingRoomSettings.allowPictureInPicture` | Enter picture-in-picture when leaving the app mid-call |
| `meetingRoomSettings.allowPostCallTranscription` | Start/Stop transcription button in the meeting room (defaults to `false` when the key is missing). Starts a transcription archive that runs alongside any recording. Independent of `allowArchiving`: either one can be on without the other. |
| `meetingRoomSettings.allowScreenShare` | Screen sharing |
| `meetingRoomSettings.defaultLayoutMode` | Layout on entering the room: `grid` or `activespeaker` |
| `meetingRoomSettings.showParticipantList` | Participant list button |
| `metadata` | Describes the config document itself; generates nothing |

### Post-call transcription

`meetingRoomSettings.allowPostCallTranscription` adds a Start/Stop Transcription button to the meeting room. Starting asks for confirmation, with an "Include AI summary" option that is on by default, then starts a transcription archive through the backend (`withTranscription: true`, and `withSummary` set from that option). While it runs, every participant sees a transcription indicator. After the call, the transcript appears on the goodbye page next to any recordings and can be downloaded once the Video API has finished processing it.

The transcription is a separate archive from the recording, so `allowArchiving` and `allowPostCallTranscription` can be turned on independently, and stopping one leaves the other running. The backend must support `withTranscription` on its start-archive endpoint. On the Video API side, transcriptions are produced from individual-stream archives and are billed per minute; see [Post-Call Transcriptions](https://developer.vonage.com/en/video/guides/transcription) and the [Post-Call Transcription FAQ](https://api.support.vonage.com/hc/en-us/articles/19209594357276-Video-Post-Call-Transcription-FAQ) for limits, supported languages, and pricing.

### Authentication (Okta)

`authSettings.allowAuthentication` (default `false`) compiles in the optional `vonage-feature-okta` module and shows a sign-in entry point on the landing screen. It additionally requires Okta OIDC credentials from `local.properties` or environment variables — see [AUTHENTICATION.md](AUTHENTICATION.md).

## Theme customization

The app's visual theme is driven by `theme.json`. Edit this file with your desired color scheme values:

```bash
# Edit the theme
vim theme.json

# Regenerate theme resources
./gradlew updateTheme
```

The `ThemeGeneratorPlugin` Gradle plugin reads `theme.json` and generates the theme sources into `vonage-video-ui-compose/src/main/java/com/vonage/android/compose/theme/`. It does **not** run as part of a normal build or `generateVonageConfig`; run `updateTheme` after every `theme.json` change and commit the regenerated files.

> Do **not** edit the generated theme files directly — they are overwritten every time `updateTheme` runs.

## Base API URL

The backend URL can be set in three ways (evaluated in priority order):

1. `local.properties` key `API_URL` (recommended for local development)
2. Environment variable `API_URL` (recommended for CI/CD)
3. Direct placeholder replacement in `app-config.json`

See [GETTING_STARTED.md](GETTING_STARTED.md) for full setup instructions.

## Updating the Vonage Video SDK Version

The SDK version is declared once, as `opentokAndroidSdk` in `gradle/libs.versions.toml`. Both `com.vonage:client-sdk-video` and `com.vonage:client-sdk-video-transformers` reference it, so the two always stay on the same version. Do not pin the SDK version anywhere else.

1. Edit `opentokAndroidSdk` in `gradle/libs.versions.toml`.
2. Sync Gradle and run `./gradlew test` to confirm the project builds and tests pass.

The app uses the latest available Vonage Video SDK, currently **2.36.0**. Keep it on the latest release when updating.
