package com.vonage.confighelper.service

import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.openapi.externalSystem.importing.ImportSpecBuilder
import com.intellij.openapi.externalSystem.model.execution.ExternalSystemTaskExecutionSettings
import com.intellij.openapi.externalSystem.model.task.ExternalSystemTaskId
import com.intellij.openapi.externalSystem.model.task.ExternalSystemTaskNotificationListener
import com.intellij.openapi.externalSystem.service.execution.ProgressExecutionMode
import com.intellij.openapi.externalSystem.task.TaskCallback
import com.intellij.openapi.externalSystem.util.ExternalSystemUtil
import com.intellij.openapi.externalSystem.util.task.TaskExecutionSpec
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import org.jetbrains.plugins.gradle.util.GradleConstants

/**
 * Runs Gradle tasks through the IDE's Gradle integration, so they use the project's Gradle JDK
 * and settings and show up in the Build/Run tool window like any other Gradle run.
 */
class GradleTaskRunner(
    private val project: Project,
) {

    fun run(
        tasks: List<String>,
        onOutput: (String) -> Unit,
        onFinished: (success: Boolean) -> Unit,
    ) {
        val basePath = project.basePath ?: run {
            onFinished(false)
            return
        }

        val settings = ExternalSystemTaskExecutionSettings().apply {
            externalProjectPath = basePath
            taskNames = tasks
            externalSystemIdString = GradleConstants.SYSTEM_ID.id
        }

        val spec = TaskExecutionSpec.create()
            .withProject(project)
            .withSystemId(GradleConstants.SYSTEM_ID)
            .withExecutorId(DefaultRunExecutor.EXECUTOR_ID)
            .withSettings(settings)
            .withProgressExecutionMode(ProgressExecutionMode.IN_BACKGROUND_ASYNC)
            .withActivateToolWindowBeforeRun(false)
            .withActivateToolWindowOnFailure(true)
            .withListener(object : ExternalSystemTaskNotificationListener {
                override fun onTaskOutput(id: ExternalSystemTaskId, text: String, stdOut: Boolean) {
                    onOutput(text)
                }
            })
            .withCallback(object : TaskCallback {
                override fun onSuccess() = onFinished(true)
                override fun onFailure() = onFinished(false)
            })
            .build()

        // A run that fails to start must still report back, or the run queue stays busy forever.
        runCatching { ExternalSystemUtil.runTask(spec) }
            .onFailure { error ->
                onOutput("* What went wrong:\n${error.message ?: error.javaClass.name}\n")
                onFinished(false)
            }
    }

    /** Re-imports the Gradle project so changed flavors and `BuildConfig` fields are picked up. */
    fun syncProject() {
        val basePath = project.basePath ?: return
        ExternalSystemUtil.refreshProject(
            basePath,
            ImportSpecBuilder(project, GradleConstants.SYSTEM_ID)
                .use(ProgressExecutionMode.IN_BACKGROUND_ASYNC),
        )
    }

    /** Makes the IDE see source files a task wrote outside the VFS (for example the theme). */
    fun refreshProjectFiles() {
        val basePath = project.basePath ?: return
        val root = LocalFileSystem.getInstance().findFileByPath(basePath) ?: return
        VfsUtil.markDirtyAndRefresh(true, true, true, root)
    }
}
