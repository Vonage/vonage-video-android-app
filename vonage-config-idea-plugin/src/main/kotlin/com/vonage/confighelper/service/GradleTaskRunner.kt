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
import com.intellij.util.execution.ParametersListUtil
import org.jetbrains.plugins.gradle.util.GradleConstants

class GradleTaskRunner(
    private val project: Project,
) {

    fun run(
        tasks: List<String>,
        arguments: List<String>,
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
            scriptParameters = gradleScriptParameters(arguments)
            externalSystemIdString = GradleConstants.SYSTEM_ID.id
        }

        // runTask returns without calling back when this is null, which would leave the run queue busy.
        val environment = ExternalSystemUtil.createExecutionEnvironment(
            project,
            GradleConstants.SYSTEM_ID,
            settings,
            DefaultRunExecutor.EXECUTOR_ID,
        )
        if (environment == null) {
            onOutput("* What went wrong:\nThe IDE cannot run Gradle tasks for this project\n")
            onFinished(false)
            return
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

        // Setup errors are thrown instead of reported through the callback.
        runCatching { ExternalSystemUtil.runTask(spec) }
            .onFailure { error ->
                onOutput("* What went wrong:\n${error.message ?: error.javaClass.name}\n")
                onFinished(false)
            }
    }

    fun syncProject() {
        val basePath = project.basePath ?: return
        ExternalSystemUtil.refreshProject(
            basePath,
            ImportSpecBuilder(project, GradleConstants.SYSTEM_ID)
                .use(ProgressExecutionMode.IN_BACKGROUND_ASYNC),
        )
    }

    fun refreshProjectFiles() {
        val basePath = project.basePath ?: return
        val root = LocalFileSystem.getInstance().findFileByPath(basePath) ?: return
        VfsUtil.markDirtyAndRefresh(true, true, true, root)
    }
}

internal fun gradleScriptParameters(arguments: List<String>): String =
    ParametersListUtil.join(arguments)
