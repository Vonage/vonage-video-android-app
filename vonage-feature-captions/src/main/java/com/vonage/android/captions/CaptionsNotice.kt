package com.vonage.android.captions

/** One-shot notices surfaced to the UI through [VonageCaptions.notices]. */
enum class CaptionsNotice {
    /** The backend could not restart captions after a session migration; they were turned off locally. */
    RESTART_FAILED,
}
