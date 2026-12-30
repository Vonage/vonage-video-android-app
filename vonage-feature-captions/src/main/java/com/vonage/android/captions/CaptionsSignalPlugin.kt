package com.vonage.android.captions

import com.vonage.android.kotlin.signal.ServerSignalPlugin

/** Handles the `captions` signal the backend sends to restart live captions after a session migration. */
interface CaptionsSignalPlugin : ServerSignalPlugin
