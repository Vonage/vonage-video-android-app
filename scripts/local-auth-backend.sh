#!/usr/bin/env bash
# Run a VERA backend with authentication enabled against local-oidc, the test OIDC provider in
# Vonage/vonage-video-react-app, and get access tokens it accepts. Used by the Maestro and
# memory-profiling CI jobs; also works locally.
#
# Usage: scripts/local-auth-backend.sh <command>
#   start   Start local-oidc and the backend in the background, wait until both answer
#   token   Print an access token issued by local-oidc (authorization code + PKCE)
#   check   Fail unless POST /v2/createSession answers 401 without a token and 200 with one
#   stop    Stop the processes started by `start`
#
# Environment:
#   VERA_DIR             Checkout of vonage-video-react-app, dependencies installed (required)
#   VONAGE_APP_ID        Vonage application the backend creates sessions with (start)
#   VONAGE_PRIVATE_KEY   Private key of that application (start)
#   BACKEND_PORT         Default 3345
#   OIDC_PORT            Default 3346
#   TOKEN_TTL_SECONDS    Access token lifetime, default 14400 (4 h, longer than any CI job)
#   STATE_DIR            Logs and pids, default ${RUNNER_TEMP:-${TMPDIR:-/tmp}}/local-auth-backend
#
# The secrets that sign session keys and auth cookies are generated per run: nothing outlives it.
# Requires bash, curl, jq, openssl and node/pnpm (for the backend).

set -euo pipefail

BACKEND_PORT="${BACKEND_PORT:-3345}"
OIDC_PORT="${OIDC_PORT:-3346}"
TOKEN_TTL_SECONDS="${TOKEN_TTL_SECONDS:-14400}"
STATE_DIR="${STATE_DIR:-${RUNNER_TEMP:-${TMPDIR:-/tmp}}/local-auth-backend}"
BACKEND_URL="http://127.0.0.1:$BACKEND_PORT"
OIDC_URL="http://localhost:$OIDC_PORT"
# local-oidc ignores the client ID and accepts any loopback redirect URI.
CLIENT_ID="vera-local"
REDIRECT_URI="$BACKEND_URL/api/auth/callback/okta"

log() { echo "$*" >&2; }
die() { log "error: $*"; exit 1; }
require() { [[ -n "${!1:-}" ]] || die "$1 is not set"; }

wait_for() {
    local url="$1" name="$2" log_file="$3" pid_file="$4" deadline=$((SECONDS + 240))
    until curl -fsS -o /dev/null "$url" 2>/dev/null; do
        if ((SECONDS > deadline)) || ! kill -0 "$(cat "$pid_file")" 2>/dev/null; then
            log "$name did not start, last log lines:"
            tail -n 50 "$log_file" >&2 || true
            exit 1
        fi
        sleep 2
    done
    log "$name is up on $url"
}

cmd_start() {
    require VERA_DIR
    require VONAGE_APP_ID
    require VONAGE_PRIVATE_KEY
    [[ -d "$VERA_DIR/apps/local-oidc" ]] || die "$VERA_DIR is not a vonage-video-react-app checkout"
    mkdir -p "$STATE_DIR"

    (
        cd "$VERA_DIR"
        export LOCAL_OIDC_PORT="$OIDC_PORT"
        export LOCAL_OIDC_ACCESS_TOKEN_TTL_SECONDS="$TOKEN_TTL_SECONDS"
        nohup npx nx run local-oidc:start >"$STATE_DIR/local-oidc.log" 2>&1 &
        echo $! >"$STATE_DIR/local-oidc.pid"
    )
    wait_for "$OIDC_URL/logout" "local-oidc" "$STATE_DIR/local-oidc.log" "$STATE_DIR/local-oidc.pid"

    (
        cd "$VERA_DIR"
        # Do not set VCR_PORT: it switches the backend to VCR storage.
        export VIDEO_SERVICE_PROVIDER="vonage"
        export SESSION_KEY_SECRET AUTH_COOKIE_SECRET
        SESSION_KEY_SECRET="$(openssl rand -base64 32)"
        AUTH_COOKIE_SECRET="$(openssl rand -base64 32)"
        export AUTH_ENABLED="true"
        export OIDC_CLIENT_ID="$CLIENT_ID"
        export OIDC_WEB_REDIRECT_URI="$REDIRECT_URI"
        export OIDC_AUTHORIZATION_ENDPOINT="$OIDC_URL/authorize"
        export OIDC_TOKEN_ENDPOINT="$OIDC_URL/token"
        export OIDC_INTROSPECTION_ENDPOINT="$OIDC_URL/introspect"
        export OIDC_REVOCATION_ENDPOINT="$OIDC_URL/revoke"
        export OIDC_END_SESSION_ENDPOINT="$OIDC_URL/logout"
        export OIDC_POST_LOGOUT_REDIRECT_URI="$BACKEND_URL/"
        # Required by the backend. The app is native and sends no Origin header, so it is unaffected.
        export CORS_ALLOWED_ORIGINS="$BACKEND_URL"
        # Every request comes from the same emulator, so the default per-IP limit is too low.
        export RATE_LIMIT_MAX_REQUESTS="5000"
        export BYPASS_WAITING_ROOM="false"
        nohup npx nx run backend:start >"$STATE_DIR/backend.log" 2>&1 &
        echo $! >"$STATE_DIR/backend.pid"
    )
    wait_for "$BACKEND_URL/_/health" "VERA backend" "$STATE_DIR/backend.log" "$STATE_DIR/backend.pid"
}

query_param() {
    local url="$1" name="$2"
    local query="${url#*\?}"
    tr '&' '\n' <<<"$query" | sed -n "s/^$name=//p" | head -n 1
}

cmd_token() {
    local verifier challenge location code response token
    verifier="$(openssl rand -base64 48 | tr '+/' '-_' | tr -d '=\n')"
    challenge="$(printf '%s' "$verifier" | openssl dgst -sha256 -binary | openssl base64 | tr '+/' '-_' | tr -d '=\n')"

    location="$(curl -fsS -o /dev/null -w '%{redirect_url}' -G "$OIDC_URL/authorize" \
        --data-urlencode response_type=code \
        --data-urlencode "client_id=$CLIENT_ID" \
        --data-urlencode "redirect_uri=$REDIRECT_URI" \
        --data-urlencode "scope=openid profile email" \
        --data-urlencode state=ci \
        --data-urlencode code_challenge="$challenge" \
        --data-urlencode code_challenge_method=S256)"
    code="$(query_param "$location" code)"
    [[ -n "$code" ]] || die "local-oidc did not return an authorization code"

    response="$(curl -fsS -X POST "$OIDC_URL/token" \
        --data-urlencode grant_type=authorization_code \
        --data-urlencode "client_id=$CLIENT_ID" \
        --data-urlencode "code=$code" \
        --data-urlencode "redirect_uri=$REDIRECT_URI" \
        --data-urlencode "code_verifier=$verifier")"
    token="$(jq -r '.access_token // empty' <<<"$response")"
    [[ -n "$token" ]] || die "local-oidc did not return an access token"
    printf '%s\n' "$token"
}

create_session() {
    curl -sS -o "$STATE_DIR/create-session.json" -w '%{http_code}' -X POST "$BACKEND_URL/v2/createSession" \
        -H 'Content-Type: application/json' -d '{}' "$@"
}

# The token alone passes the auth middleware; a 200 also proves the Vonage credentials work.
cmd_check() {
    local without with token
    mkdir -p "$STATE_DIR"
    without="$(create_session)"
    token="$(cmd_token)"
    with="$(create_session -H "Authorization: Bearer $token")"
    log "POST /v2/createSession: $without without a token, $with with a local-oidc token"
    [[ "$without" == "401" ]] || die "expected 401 without a token: is authentication enabled?"
    if [[ "$with" != "200" ]]; then
        log "$(jq -c '.error | {message, issues}' "$STATE_DIR/create-session.json" 2>/dev/null || true)"
        die "expected 200 with a local-oidc token: check the token and VONAGE_APP_ID / VONAGE_PRIVATE_KEY"
    fi
}

kill_tree() {
    local child
    for child in $(pgrep -P "$1" 2>/dev/null); do kill_tree "$child"; done
    kill "$1" 2>/dev/null || true
}

cmd_stop() {
    local name
    for name in backend local-oidc; do
        [[ -f "$STATE_DIR/$name.pid" ]] || continue
        # npx -> nx -> bash -> node: stop the whole tree.
        kill_tree "$(cat "$STATE_DIR/$name.pid")"
        rm -f "$STATE_DIR/$name.pid"
    done
}

case "${1:-}" in
    start) cmd_start ;;
    token) cmd_token ;;
    check) cmd_check ;;
    stop) cmd_stop ;;
    *) sed -n '2,23p' "$0" | sed 's/^# \{0,1\}//' >&2; exit 2 ;;
esac
