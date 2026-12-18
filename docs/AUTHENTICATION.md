# Authentication

The Vonage Video Android Reference App supports optional authentication via an external identity provider (IdP). The current implementation integrates [Okta](https://developer.okta.com/) using the [okta-mobile-kotlin](https://github.com/okta/okta-mobile-kotlin) SDK for browser-based OIDC sign-in.

Authentication lives in its own optional feature module, `vonage-feature-okta`, following the repository's standard `enabled`/`disabled` flavor pattern. It is **disabled by default**: until the backend middleware enforces authentication, users can keep using the app exactly as before — requests are simply sent without an `Authorization` header when no token is available.

## Enabling / Disabling

The feature is controlled by `app-config.json`:

```json
{
  "authSettings": {
    "allowAuthentication": true
  }
}
```

| Key | Effect |
|---|---|
| `authSettings.allowAuthentication` | `true` selects the `enabled` flavor of `vonage-feature-okta`, compiles in the Okta SDK, and shows the sign-in entry point on the landing screen. `false` (default) selects the inert `disabled` flavor — no Okta code is shipped and the UI is unchanged. |

After changing the value, regenerate the build configuration:

```bash
./gradlew generateVonageConfig
```

This maps the flag to `BuildConfig.FEATURE_AUTHENTICATION_ENABLED` and the `okta` flavor dimension (`missingDimensionStrategy` in `app/build.gradle.kts`), like every other optional feature.

> **Note:** the Okta SDK requires API 26+. When `allowAuthentication` is `true`, the app's `minSdk` is raised from 24 to 26 (Android 8.0) automatically.

> **Schema note:** `authSettings` is **Android-specific** and is not part of the shared
> cross-platform config schema that `app-config.json` otherwise follows.

## Okta configuration

The OIDC client credentials are **never committed to the repository**. They are read at build time from `local.properties` (local development) or environment variables (CI/CD — environment wins when both are set):

```properties
# local.properties
OKTA_ISSUER_URL=https://your-org.okta.com
OKTA_CLIENT_ID=your_okta_client_id
OKTA_SIGN_IN_REDIRECT_URI=https://your-backend.example.com/api/auth/callback/okta
# Optional, defaults to "openid profile offline_access"
OKTA_SCOPE=openid profile offline_access
```

| Key | Description |
|---|---|
| `OKTA_ISSUER_URL` | Your Okta authorization server URL |
| `OKTA_CLIENT_ID` | The OIDC client ID registered in your Okta application |
| `OKTA_SIGN_IN_REDIRECT_URI` | The URI Okta redirects to after authentication. Must be registered in your Okta application. An `https://` value is received as an [App Link](#receiving-the-callback-app-links) — the same URI the iOS app uses; a custom-scheme value (`myapp:/callback`) also works and skips domain verification entirely. |
| `OKTA_SCOPE` | OIDC scopes (default: `openid profile offline_access`) |

The values reach the app as `BuildConfig` fields and are assembled into an `OktaConfig` in `app/src/main/java/com/vonage/android/di/AuthModule.kt`.

For CI, set the same names as environment variables (e.g. GitHub Actions secrets):

```yaml
env:
  OKTA_ISSUER_URL: ${{ secrets.OKTA_ISSUER_URL }}
  OKTA_CLIENT_ID: ${{ secrets.OKTA_CLIENT_ID }}
  OKTA_SIGN_IN_REDIRECT_URI: ${{ secrets.OKTA_SIGN_IN_REDIRECT_URI }}
```

## Receiving the callback (App Links)

After the user authenticates in the browser, Okta redirects to `OKTA_SIGN_IN_REDIRECT_URI`. Android only hands that URL to the app if an activity has registered an intent filter for it, so the app declares one for the Okta SDK's `RedirectActivity` in [`vonage-feature-okta/src/enabled/AndroidManifest.xml`](../vonage-feature-okta/src/enabled/AndroidManifest.xml), with the host and path substituted from the redirect URI at build time.

Using an `https://` redirect keeps Android and iOS on a **single redirect URI** — iOS receives the same URL through its `applinks:` entitlement — so only one URI needs registering in Okta. In exchange, Android requires the redirect host to prove it trusts this app:

1. The host must serve `https://<host>/.well-known/assetlinks.json`.
2. That file must list the app's `package_name` and the SHA-256 fingerprint of the **signing certificate for each variant you run** — debug and release are different certificates, and Play App Signing replaces the release one again.

```json
[{
  "relation": ["delegate_permission/common.handle_all_urls"],
  "target": {
    "namespace": "android_app",
    "package_name": "com.vonage.android",
    "sha256_cert_fingerprints": ["<your release fingerprint>"]
  }
}]
```

Get a fingerprint with `keytool -list -v -keystore <keystore> -alias <alias> | grep SHA256`.

Verify it worked on a device:

```bash
adb shell pm get-app-links com.vonage.android.debug
# backend.example.com: verified
```

> **If verification fails, sign-in hangs silently** — the browser simply displays the callback URL and never returns to the app. `pm get-app-links` showing anything other than `verified` (commonly after a fingerprint mismatch or no network at install time) is the first thing to check. `adb shell pm verify-app-links --re-verify <package>` retriggers it.

**Forking this app?** If you point `API_URL` at your own backend, that domain needs its own `assetlinks.json` with your fingerprints. If you would rather not host one, use a custom-scheme redirect URI instead — e.g. `com.yourcompany.app:/callback` registered in Okta. The build then wires the scheme straight into the SDK's own redirect filter, no domain verification involved, and everything else works identically.

Note that the app also claims `/room` and `/waiting-room` on `API_URL`'s host for meeting deep links. Those path prefixes are deliberately narrow: a filter without them would claim every URL on the host, including the backend's own web pages and this OIDC callback.

## Architecture

### Module layout

```
vonage-feature-okta/
├── src/main/                      # Public contract — no Okta SDK imports
│   ├── VonageOktaAuth.kt          #   isCapable, authState, signIn/signOut/currentToken
│   ├── AuthState.kt               #   NotAuthenticated / Authenticated(AuthenticatedUser)
│   ├── IdProvider.kt              #   Identity provider descriptor (id + display name)
│   ├── OktaConfig.kt              #   OIDC client configuration value type
│   └── ui/AuthTestTags.kt         #   Test tags (aligned with iOS accessibility ids)
├── src/enabled/                   # Real implementation (Okta SDK compiled in)
│   ├── AndroidManifest.xml        #   App Link filter for the OIDC callback
│   ├── EnabledVonageOktaAuth.kt   #   State machine over sign-in/sign-out results
│   ├── data/
│   │   ├── BrowserSignInProvider.kt      # SDK abstraction for testability
│   │   ├── OktaBrowserSignInProvider.kt  # okta-mobile-kotlin wrapper
│   │   └── IdTokenDecoder.kt             # Reads the `name` claim for the UI
│   ├── di/OktaModule.kt           #   provideVonageOktaAuth(context, config)
│   └── ui/SignInButton.kt         #   Top-bar button + sign-in / account sheets
├── src/disabled/                  # Inert stubs with identical signatures
│   ├── DisabledVonageOktaAuth.kt
│   ├── di/OktaModule.kt
│   └── ui/SignInButton.kt         #   Renders nothing
└── src/testEnabled/               # JUnit 5 unit tests
```

Only `src/enabled` references the Okta SDK (via `enabledImplementation` in the module's `build.gradle.kts`), so a disabled build ships without any Okta code.

### Token injection

Backend requests are made by `VeraApiClient` (`vonage-vera-api-client`), which attaches the access token through an `AuthTokenProvider`, mirroring the decorator approach used by the iOS reference app. There are two clients:

- **App client** (feedback endpoint, session probe, archiving/captions for the app's own screens): built in `NetworkModule.provideVeraApiClient()` with `OktaAuthTokenProvider` (`app/src/main/java/com/vonage/android/data/network/`).
- **Meeting-room SDK client** (session fetch, archiving, captions): `MeetingRoomBuilder.authTokenProvider { ... }` accepts an optional `MeetingRoomAuthTokenProvider`; the app supplies one backed by `VonageOktaAuth` in `AppNavHost`. `vonage-meeting-room` stays Hilt-free and Okta-free — it only sees a `() -> String?`-shaped provider.

In both places the same rule applies: **no token → no header**. Sign-in state never blocks a request, so the app remains fully usable against a backend that does not (yet) enforce authentication. Token refresh happens transparently inside the provider when the access token has expired.

### UI integration

The landing screen's top bar renders `SignInButton` from the feature module:

- Not authenticated → person icon opens a bottom sheet listing the available identity providers (currently Okta) with a "Sign in with Okta" button that launches the browser (Chrome Custom Tab) flow.
- Authenticated → highlighted icon opens an account sheet showing the user's name and a sign-out button.

The disabled flavor's `SignInButton` has an identical signature and renders nothing, so no feature-flag branching exists in `app/` UI code. All other screens are untouched.

### Sign-in required before creating or joining a room

Rather than forcing every user to sign in up front (which would break backends without the authentication middleware), the app lets the backend decide:

1. On **Create room** / **Join**, `LandingScreenViewModel` asks `RoomAccessRepository.requiresAuthentication(room)`.
2. When the okta flavor is disabled this returns `false` immediately — no extra request is made and the flow is unchanged.
3. Otherwise it calls `POST v2/createSession` + `POST v2/joinSession` through the shared `SessionApi` (`vonage-vera-api-client`, the same one the meeting room uses), on the app's `VeraApiClient` so the token, if any, is attached by `OktaAuthTokenProvider`. Only a `401 Unauthorized` (from either call) counts as "sign-in required"; success, other errors and network failures proceed to the waiting room as before.
4. On `401` the landing screen shows `AuthenticationRequiredSheet` (same sheet and test tags as the top-bar sign-in). A successful browser sign-in continues to the waiting room for the room the user picked; dismissing the sheet keeps them on the landing screen.

### Session persistence & security

- Tokens are stored by the Okta SDK in an **encrypted Room database** on device; the session is restored on app start (`restoreSession()`), so users stay signed in across restarts.
- Token storage files are excluded from Android Auto Backup and device-to-device transfer (`app/src/main/res/xml/backup_rules.xml` and `data_extraction_rules.xml`).
- Sign-out removes the stored credential.

## Getting a token from the command line

`scripts/okta-token.sh` signs in with the app's own Okta client (same `OKTA_*` values from the environment or `local.properties`) and gives you a real access token, without the app:

```bash
scripts/okta-token.sh token     # print an access token
scripts/okta-token.sh check     # POST $API_URL/v2/createSession without and with the token
scripts/okta-token.sh inject    # restart the debug app on the connected device, signed in with it
scripts/okta-token.sh logout    # delete the cached token
```

Sign-in is authorization code + PKCE against `OKTA_SIGN_IN_REDIRECT_URI`, the redirect URI the app already registers. The script opens the browser and waits up to 5 minutes for it to land on that URI with `?code=...`. On macOS it reads the URL from the open tabs of Chrome, Brave or Safari and closes that tab, so the sign-in finishes on its own. The first time, macOS asks you to allow the terminal to control the browser (System Settings > Privacy & Security > Automation). With other browsers or operating systems, copy the URL from the address bar and paste it into the terminal.

The token is cached in `~/.cache/vonage-video-android/okta-token.json` (mode `600`). When it expires, the script uses the refresh token if Okta issued one. Okta only issues one when the Refresh Token grant is enabled on the app and `offline_access` is in the scope. Otherwise it opens the browser sign-in again.

`inject` passes the token as the `e2eAccessToken` launch extra (`--package` defaults to `com.vonage.android.debug`). Like the other [E2E hooks](#testing), it only works in builds with `E2E_HOOKS_ENABLED` and `allowAuthentication: true`. The app then starts signed in, shows the token's `sub` claim as the user name, and sends the token on every backend request. The token only lives in memory: signing out drops it, and the next normal launch starts signed out. Requires `curl`, `jq` and `openssl`, plus `adb` for `inject`.

## Extending with additional providers

The contract in `src/main` is provider-agnostic (`VonageOktaAuth`, `AuthState`, `IdProvider`). To add another identity provider, create a sibling feature module implementing the same contract, register its `IdProvider` in the sign-in sheet, and provide it from `AuthModule` — no changes to the token-injection plumbing are required.

## Testing

```bash
# Feature module unit tests (enabled flavor)
./gradlew :vonage-feature-okta:testEnabledDebugUnitTest

# App-level interceptor tests
./gradlew :app:testDebugUnitTest --tests "com.vonage.android.data.network.interceptor.*"
```

The Maestro flow `.maestro/flows/auth-required-create-join-room.yaml` covers the signed-out Create / Join case and runs with the rest of the suite. It launches the app with the `e2eForceAuthRequired` argument, which makes `E2eForceUnauthorizedInterceptor` answer signed-out `POST v2/createSession` requests with a local `401` — so the flow passes whether or not the backend middleware is active, and the other flows (launched without the argument) keep hitting the real backend.

The Maestro CI workflow always builds with `allowAuthentication: true` (it overrides the committed default before generating the config), so this flow runs on every E2E run. Locally, enable the flag before running this flow.

`.maestro/flows/auth-login-logout.yaml` covers sign-in and sign-out from the top-bar button. It passes `e2eFakeSignIn`, which swaps the Okta browser step for `FakeBrowserSignInProvider` (instant success as "E2E Test User", token kept in memory), so they need no Okta tenant, credentials or App Link verification. The Okta hosted page and the redirect back to the app are therefore not covered by E2E tests.

> These launch-argument hooks are only honoured when `BuildConfig.E2E_HOOKS_ENABLED` is set: always in debug builds, and in release only when built with `-Pvonage.e2eHooks=true` (the Maestro CI build). Store release builds ignore them.

Compose test tags on the auth UI (`auth-button`, `auth-sign-in-screen`, `auth-sign-in-provider-okta`, `auth-account-menu`, `auth-sign-out-button`, …) are aligned with the iOS accessibility identifiers so Maestro E2E flows can be shared across platforms.

### CI against a backend that requires sign-in

CI has no user to sign in with Okta, so the Maestro (`maestro.yml`) and memory-profiling (`memory-profiling.yml`) jobs don't use the deployed backend. Each job runs its own VERA backend with `AUTH_ENABLED=true` on the runner, against `local-oidc`, the test OIDC provider from [vonage-video-react-app](https://github.com/Vonage/vonage-video-react-app) (the web repo's `auth-e2e` job does the same):

```
GitHub runner
 |- local-oidc     :3346   issues and introspects test tokens
 |- VERA backend   :3345   AUTH_ENABLED=true, real Vonage Video sessions
 '- Android emulator
       '- app built with API_URL=http://10.0.2.2:3345 and allowAuthentication: true,
          launched with e2eAccessToken=<local-oidc token>
```

- [`.github/actions/local-auth-backend`](../.github/actions/local-auth-backend/action.yml) checks out the backend at a pinned commit (`ref` input; bump it to pick up backend changes), installs it, starts both servers and outputs `api-url` and a masked `access-token`.
- [`scripts/local-auth-backend.sh`](../scripts/local-auth-backend.sh) does the work: `start`, `token` (authorization code + PKCE against `local-oidc`), `check` (`401` without a token, `200` with one, before any test runs) and `stop`. The secrets that sign session keys and cookies are generated per run.
- Room flows pass the token as `e2eAccessToken: ${E2E_ACCESS_TOKEN || ""}`, so they start signed in. The two auth flows above don't: they need a signed-out start. `tools/profiling/memory-cycles.sh` passes `E2E_ACCESS_TOKEN` with `am start`.
- The backend needs a Vonage application to create sessions: repository secrets `VONAGE_APP_ID` and `VONAGE_PRIVATE_KEY`.
- `android:usesCleartextTraffic` follows the `API_URL` scheme: `true` only for an `http://` URL like this one, `false` for `https://`.

The trade-off: these jobs no longer exercise the deployed dev backend. Backend logs are uploaded as artifacts when a job fails.

To run the same setup locally against an emulator (needs node 22 and pnpm):

```bash
git clone git@github.com:Vonage/vonage-video-react-app.git ../vonage-video-react-app
(cd ../vonage-video-react-app && pnpm install --ignore-scripts --frozen-lockfile)
export VERA_DIR=../vonage-video-react-app VONAGE_APP_ID=... VONAGE_PRIVATE_KEY="$(cat private.key)"
scripts/local-auth-backend.sh start && scripts/local-auth-backend.sh check
# Build with API_URL=http://10.0.2.2:3345 and authSettings.allowAuthentication = true, install, then:
maestro test --env APP_ID=com.vonage.android.debug --env ROOM_NAME=my-room \
  --env E2E_ACCESS_TOKEN="$(scripts/local-auth-backend.sh token)" .maestro/flows
scripts/local-auth-backend.sh stop
```
