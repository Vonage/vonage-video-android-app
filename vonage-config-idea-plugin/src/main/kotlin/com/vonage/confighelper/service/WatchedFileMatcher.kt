package com.vonage.confighelper.service

import com.vonage.confighelper.model.WatchedFile

/** Matches changed file paths against the resolved path of each watched file. */
object WatchedFileMatcher {

    /**
     * Returns the watched files whose resolved path appears in [changedPaths]. Matching is by full
     * path, so a copy of `app-config.json` under a `build/` directory never matches.
     */
    fun match(
        changedPaths: Collection<String>,
        targets: Map<WatchedFile, String>,
    ): Set<WatchedFile> {
        if (changedPaths.isEmpty()) return emptySet()
        val changed = changedPaths.toSet()
        return targets.filterValues { it in changed }.keys
    }
}
