# Vonage Reference App Config

An Android Studio / IntelliJ IDEA plugin for working with `app-config.json` and `theme.json` in the Vonage Video Android Reference App.

## Features

- **Vonage tool window** (View → Tool Windows → Vonage, or the icon in the right sidebar). It only appears in projects that contain the configured files.
  - **Config** tab: `app-config.json` as a tree. Double-click a boolean, or select it and press Enter, to toggle it. The change is made through the editor, so it keeps the file's formatting and can be undone.
  - **Theme** tab: `theme.json` as a tree with a swatch next to each color.
  - Log panel: detected changes and Gradle runs, colored by result. If a run fails, it shows Gradle's `What went wrong` section.
  - Toolbar: reload both trees, run `generateVonageConfig` or `updateTheme` by hand, clear the log, open settings.
- **Automatic regeneration.** Saving `app-config.json` runs `generateVonageConfig` and then syncs the Gradle project. Saving `theme.json` runs `updateTheme`. Tasks run through the IDE's Gradle support, so they use the project's Gradle JDK and appear in the Build tool window. Saves within 750 ms are merged into one run, and a change made during a run starts one follow-up run when the current one finishes.
- **Theme colors in the editor.** `theme.json` gets a color swatch in the gutter for every `#RRGGBB` / `#RRGGBBAA` value. Click a swatch to pick a new color.
- **Schema support.** Both files are mapped to the shared cross-platform schemas in [`vonage-video-react-app/specs`](https://github.com/Vonage/vonage-video-react-app/tree/develop/specs), giving completion, documentation and validation. The IDE downloads and caches them; this needs *Allow downloading JSON Schemas from remote sources* (Settings → Languages & Frameworks → Schemas and DTDs → Remote JSON Schemas), which is on by default.

## Settings

Settings → Tools → Vonage Reference App Config:

- Paths to the config and theme files, relative to the project root (defaults: `app-config.json`, `theme.json`).
- Whether to run the Gradle tasks automatically on change (default: on).

## Building the Plugin

Needs a JDK 21 toolchain.

```bash
./gradlew :vonage-config-idea-plugin:buildPlugin
```

The plugin will be built in `build/distributions/`.

## Running in Development

```bash
./gradlew :vonage-config-idea-plugin:runIde
```

This will launch a new instance of IntelliJ IDEA with your plugin installed.

## Testing

```bash
./gradlew :vonage-config-idea-plugin:test           # unit tests + light IDE tests
./gradlew :vonage-config-idea-plugin:verifyPlugin   # binary compatibility against recommended IDE builds
```

## Installing

1. Build the plugin using `./gradlew :vonage-config-idea-plugin:buildPlugin`
2. In Android Studio/IntelliJ IDEA, go to Settings → Plugins → ⚙ → Install Plugin from Disk
3. Select the ZIP file from `build/distributions/`
