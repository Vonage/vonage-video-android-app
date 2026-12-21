package com.vonage.confighelper.service

import com.vonage.confighelper.model.WatchedFile

object WatchedFileMatcher {

    fun match(
        changedPaths: Collection<String>,
        targets: Map<WatchedFile, String>,
    ): Set<WatchedFile> {
        if (changedPaths.isEmpty()) return emptySet()
        val changed = changedPaths.toSet()
        return targets.filterValues { it in changed }.keys
    }
}
