package com.vonage.confighelper

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.vonage.confighelper.service.VonageConfigHelper
import com.vonage.confighelper.service.VonageConfigService

/** Starts the file watcher only in projects that contain the Vonage config files. */
class VonageStartupActivity : ProjectActivity {

    override suspend fun execute(project: Project) {
        if (VonageConfigHelper.getInstance(project).isVonageProject()) {
            VonageConfigService.getInstance(project).start()
        }
    }
}
