#!/usr/bin/env bash
# Get an Okta access token for the app's OIDC client and use it against BASE_API_URL
# or inject it into a running debug build. See docs/AUTHENTICATION.md.
#
# Usage: scripts/okta-token.sh <command> [options]
#   token              Print a valid access token (cached, refreshed, or via browser sign-in)
#   check              Call POST $BASE_API_URL/v2/createSession with and without the token
#   inject             Restart the app on the connected device signed in with the token
#   logout             Delete the cached token
#
# Options:
#   --room <name>      Room used by `check` (default: okta-token-check)
#   --package <id>     App package used by `inject` (default: com.vonage.android.debug)
#
# Config (environment wins over local.properties, as in the Gradle build):
#   OKTA_ISSUER_URL, OKTA_CLIENT_ID, OKTA_SIGN_IN_REDIRECT_URI, OKTA_SCOPE, BASE_API_URL
#   OKTA_CLI_REDIRECT_URI  Loopback redirect URI registered in the Okta app, e.g.
#                          http://127.0.0.1:8765/callback. When set, the sign-in completes
#                          on its own; otherwise you paste the redirect URL.
#
# Requires: curl, jq, openssl (python3 for OKTA_CLI_REDIRECT_URI, adb for `inject`).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CACHE="${XDG_CACHE_HOME:-$HOME/.cache}/vonage-video-android/okta-token.json"
ROOM="okta-token-check"
PACKAGE="com.vonage.android.debug"

log() { echo "$*" >&2; }
die() { log "error: $*"; exit 1; }

prop() {
    local value="${!1:-}"
    if [[ -z "$value" && -f "$ROOT/local.properties" ]]; then
        value="$(grep -E "^$1=" "$ROOT/local.properties" | tail -n1 | cut -d= -f2- || true)"
    fi
    printf '%s' "$value"
}

require() { [[ -n "$2" ]] || die "$1 is not set (environment or local.properties)"; }

b64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }

urlencode() { jq -rn --arg v "$1" '$v|@uri'; }

# Extracts a query parameter from a URL (value is URL-decoded).
query_param() {
    local query="${1#*\?}"
    query="${query%%#*}"
    local pair
    for pair in ${query//&/ }; do
        if [[ "${pair%%=*}" == "$2" ]]; then
            printf '%b' "$(printf '%s' "${pair#*=}" | sed 's/+/ /g; s/%/\\x/g')"
            return
        fi
    done
}

load_config() {
    ISSUER="$(prop OKTA_ISSUER_URL)"
    CLIENT_ID="$(prop OKTA_CLIENT_ID)"
    REDIRECT_URI="$(prop OKTA_SIGN_IN_REDIRECT_URI)"
    SCOPE="$(prop OKTA_SCOPE)"
    SCOPE="${SCOPE:-openid profile offline_access}"
    require OKTA_ISSUER_URL "$ISSUER"
    require OKTA_CLIENT_ID "$CLIENT_ID"
    require OKTA_SIGN_IN_REDIRECT_URI "$REDIRECT_URI"
    CLI_REDIRECT_URI="$(prop OKTA_CLI_REDIRECT_URI)"
    if [[ -n "$CLI_REDIRECT_URI" ]]; then
        [[ "$CLI_REDIRECT_URI" =~ ^http://(127\.0\.0\.1|localhost):[0-9]+/ ]] ||
            die "OKTA_CLI_REDIRECT_URI must look like http://127.0.0.1:<port>/<path>"
        command -v python3 >/dev/null || die "python3 is required for OKTA_CLI_REDIRECT_URI"
    fi

    local discovery
    discovery="$(curl -fsS "${ISSUER%/}/.well-known/openid-configuration")" ||
        die "cannot read OIDC discovery from $ISSUER"
    AUTHORIZE_URL="$(jq -r .authorization_endpoint <<<"$discovery")"
    TOKEN_URL="$(jq -r .token_endpoint <<<"$discovery")"
}

# Stores a token endpoint response, adding an absolute expiry and keeping the old refresh token.
save_token() {
    local previous_refresh=""
    [[ -s "$CACHE" ]] && previous_refresh="$(jq -r '.refresh_token // empty' "$CACHE" 2>/dev/null || true)"
    mkdir -p "$(dirname "$CACHE")"
    local tmp
    tmp="$(umask 077 && mktemp "$CACHE.XXXXXX")"
    if jq -e --argjson now "$(date +%s)" --arg rt "$previous_refresh" \
        '.expires_at = $now + (.expires_in // 0)
         | if .refresh_token == null and $rt != "" then .refresh_token = $rt else . end' >"$tmp" &&
        [[ -s "$tmp" ]]; then
        mv "$tmp" "$CACHE"
    else
        rm -f "$tmp"
        die "cannot write token cache $CACHE"
    fi
}

token_request() {
    local response
    response="$(curl -sS -X POST "$TOKEN_URL" -H 'Accept: application/json' "$@")"
    if jq -e .access_token >/dev/null <<<"$response"; then
        save_token <<<"$response"
    else
        log "token endpoint: $(jq -r '[.error, .error_description] | map(select(.)) | join(": ")' <<<"$response" 2>/dev/null || echo "$response")"
        return 1
    fi
}

refresh() {
    local refresh_token
    refresh_token="$(jq -r '.refresh_token // empty' "$CACHE" 2>/dev/null || true)"
    [[ -n "$refresh_token" ]] || return 1
    log "Refreshing access token..."
    token_request -d grant_type=refresh_token -d "client_id=$CLIENT_ID" \
        --data-urlencode "refresh_token=$refresh_token" --data-urlencode "scope=$SCOPE"
}

# Serves one request on the loopback redirect URI, opens the browser once listening, and
# prints the callback URL. Binds to 127.0.0.1 only, so nothing outside this machine can reach it.
await_loopback_redirect() {
    python3 - "$1" "$2" <<'PY'
import http.server, subprocess, sys, urllib.parse

redirect, url = sys.argv[1], sys.argv[2]
target = urllib.parse.urlsplit(redirect)
callback = None

class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        global callback
        path = urllib.parse.urlsplit(self.path).path
        if path != target.path:
            self.send_error(404)
            return
        callback = f"{target.scheme}://{target.netloc}{self.path}"
        body = b"<h3>Signed in. You can close this tab and return to the terminal.</h3>"
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass

class Server(http.server.HTTPServer):
    timeout = 300

    def handle_timeout(self):
        sys.exit("error: timed out waiting for the Okta redirect")

try:
    server = Server(("127.0.0.1", target.port), Handler)
except OSError as e:
    sys.exit(f"error: cannot listen on 127.0.0.1:{target.port}: {e.strerror}")
for opener in ("open", "xdg-open"):
    try:
        subprocess.Popen([opener, url], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        break
    except FileNotFoundError:
        pass
while callback is None:
    server.handle_request()
print(callback)
PY
}

# Authorization code + PKCE. Uses the loopback OKTA_CLI_REDIRECT_URI when set, otherwise the
# app's own redirect URI with the callback URL pasted by hand.
browser_sign_in() {
    local redirect_uri="${CLI_REDIRECT_URI:-$REDIRECT_URI}"
    local verifier challenge state url callback code
    verifier="$(openssl rand 32 | b64url)"
    challenge="$(printf '%s' "$verifier" | openssl dgst -sha256 -binary | b64url)"
    state="$(openssl rand 16 | b64url)"
    url="$AUTHORIZE_URL?response_type=code&client_id=$(urlencode "$CLIENT_ID")"
    url+="&redirect_uri=$(urlencode "$redirect_uri")&scope=$(urlencode "$SCOPE")"
    url+="&state=$state&code_challenge=$challenge&code_challenge_method=S256"

    log "Sign in with Okta in the browser:"
    log "  $url"
    if [[ -n "$CLI_REDIRECT_URI" ]]; then
        log "Waiting for the redirect to $redirect_uri ..."
        callback="$(await_loopback_redirect "$redirect_uri" "$url")" || exit 1
    else
        if command -v open >/dev/null; then open "$url"; elif command -v xdg-open >/dev/null; then xdg-open "$url" >/dev/null 2>&1; fi
        log ""
        log "After signing in the browser lands on ${redirect_uri}?code=..."
        log "Copy that full URL from the address bar and paste it here:"
        read -r callback </dev/tty
    fi

    [[ "$(query_param "$callback" state)" == "$state" ]] || die "state mismatch, use the URL from this sign-in"
    code="$(query_param "$callback" code)"
    [[ -n "$code" ]] || die "no code in URL ($(query_param "$callback" error_description))"

    token_request -d grant_type=authorization_code -d "client_id=$CLIENT_ID" \
        --data-urlencode "redirect_uri=$redirect_uri" --data-urlencode "code=$code" \
        --data-urlencode "code_verifier=$verifier" || die "code exchange failed"
}

# Prints a valid access token, signing in only when the cache cannot be used or refreshed.
access_token() {
    load_config
    local expires_at
    expires_at="$(jq -r '.expires_at // 0' "$CACHE" 2>/dev/null || true)"
    if [[ "$expires_at" =~ ^[0-9]+$ ]] && ((expires_at > $(date +%s) + 60)); then
        :
    elif ! refresh; then
        browser_sign_in
    fi
    jq -r .access_token "$CACHE"
}

create_session_status() {
    curl -sS -o /dev/null -w '%{http_code}' -X POST "${BASE_API_URL%/}/v2/createSession" \
        -H 'Content-Type: application/json' -d "$(jq -cn --arg r "$ROOM" '{roomName: $r}')" "$@"
}

cmd_check() {
    BASE_API_URL="$(prop BASE_API_URL)"
    require BASE_API_URL "$BASE_API_URL"
    local token
    token="$(access_token)"
    log "POST ${BASE_API_URL%/}/v2/createSession (room: $ROOM)"
    log "  without token: $(create_session_status)"
    log "  with token:    $(create_session_status -H "Authorization: Bearer $token")"
}

cmd_inject() {
    command -v adb >/dev/null || die "adb not found"
    local token
    token="$(access_token)"
    # A JWT only contains base64url characters and dots, so it is safe inside the adb shell command.
    [[ "$token" =~ ^[A-Za-z0-9._-]+$ ]] || die "unexpected access token format"
    log "Restarting $PACKAGE signed in with the token..."
    adb shell am start -S -n "$PACKAGE/com.vonage.android.MainActivity" --es e2eAccessToken "$token" >/dev/null
    log "Done. The token is kept in memory for this launch only (debug builds)."
}

command="${1:-}"
shift || true
while (($#)); do
    case "$1" in
        --room) ROOM="${2:?}"; shift 2 ;;
        --package) PACKAGE="${2:?}"; shift 2 ;;
        *) die "unknown option: $1" ;;
    esac
done

case "$command" in
    token) access_token ;;
    check) cmd_check ;;
    inject) cmd_inject ;;
    logout) rm -f "$CACHE" && log "Removed $CACHE" ;;
    *) sed -n '2,21p' "$0" | sed 's/^# \{0,1\}//' >&2; exit 1 ;;
esac
