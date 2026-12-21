package com.vonage.confighelper.service

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.EDT
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent
import com.intellij.openapi.vfs.newvfs.events.VFileCopyEvent
import com.intellij.openapi.vfs.newvfs.events.VFileCreateEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent
import com.intellij.openapi.wm.ToolWindowManager
import com.jetbrains.jsonSchema.ide.JsonSchemaService
import com.vonage.confighelper.model.JsonNode
import com.vonage.confighelper.model.LogEntry
import com.vonage.confighelper.model.WatchedFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Watches the configured `app-config.json` and `theme.json`, runs the Gradle task that
 * regenerates code from each one (debounced, one run at a time), and keeps the plugin log.
 *
 * The VFS subscription and every coroutine are tied to the service's [CoroutineScope], which the
 * platform cancels when the project closes.
 */
@Service(Service.Level.PROJECT)
class VonageConfigService(
    private val project: Project,
    private val cs: CoroutineScope,
) {
    private val settings: VonageConfigHelper
        get() = VonageConfigHelper.getInstance(project)

    private val gradle = GradleTaskRunner(project)
    private val jsonParser = JsonParserService()
    private val runQueue = GradleRunQueue()
    private val started = AtomicBoolean(false)

    private val logs = ArrayDeque<LogEntry>()
    private val debouncedFiles = sortedSetOf<WatchedFile>()
    private var debounceJob: Job? = null

    /** Starts watching files. Safe to call more than once. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        project.messageBus.connect(cs).subscribe(
            VirtualFileManager.VFS_CHANGES,
            object : BulkFileListener {
                override fun after(events: List<VFileEvent>) = onVfsEvents(events)
            },
        )
    }

    /** Runs the Gradle tasks for [files] now, skipping the debounce. */
    fun runTasks(files: Set<WatchedFile>) {
        val batch = runQueue.request(files)
        if (batch == null) {
            log("Gradle is busy, queued: ${files.joinToString { it.gradleTask }}")
        } else {
            startBatch(batch)
        }
    }

    /** Parses [file] off the EDT and hands the result to [onLoaded] on the EDT. */
    fun loadTree(file: WatchedFile, onLoaded: (JsonNode) -> Unit) {
        cs.launch(Dispatchers.IO) {
            val node = settings.resolvedPath(file)
                ?.let { jsonParser.parseFile(File(it)) }
                ?: JsonNode.ErrorNode("Error", "Project has no base path")
            withContext(Dispatchers.EDT) { onLoaded(node) }
        }
    }

    /** Applies changed settings: new paths, schema mappings and tool window availability. */
    fun onSettingsChanged() {
        JsonSchemaService.Impl.get(project).reset()
        val isVonageProject = settings.isVonageProject()
        if (isVonageProject) start()
        ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID)?.isAvailable = isVonageProject
        WatchedFile.entries.forEach { file -> publish { fileChanged(file) } }
    }

    @Synchronized
    fun logs(): List<LogEntry> = logs.toList()

    fun clearLogs() {
        synchronized(this) { logs.clear() }
        publish { logsChanged() }
    }

    fun log(message: String, level: LogEntry.LogLevel = LogEntry.LogLevel.INFO) {
        synchronized(this) {
            logs.addFirst(LogEntry(LocalTime.now(), message, level))
            while (logs.size > MAX_LOG_ENTRIES) logs.removeLast()
        }
        publish { logsChanged() }
    }

    private fun onVfsEvents(events: List<VFileEvent>) {
        val targets = WatchedFile.entries
            .mapNotNull { file -> settings.resolvedPath(file)?.let { file to it } }
            .toMap()
        val changed = WatchedFileMatcher.match(events.flatMap(::changedPaths), targets)
        if (changed.isEmpty()) return

        changed.forEach { file ->
            log("Detected ${file.displayName} change")
            publish { fileChanged(file) }
        }
        if (settings.state.autoRunGradleTasks) scheduleRun(changed)
    }

    @Synchronized
    private fun scheduleRun(files: Set<WatchedFile>) {
        debouncedFiles += files
        debounceJob?.cancel()
        debounceJob = cs.launch {
            delay(DEBOUNCE_MILLIS)
            val batch = synchronized(this@VonageConfigService) {
                debouncedFiles.toSet().also { debouncedFiles.clear() }
            }
            runTasks(batch)
        }
    }

    private fun startBatch(batch: Set<WatchedFile>) {
        val tasks = batch.map { it.gradleTask }
        val output = GradleOutput()
        log("Running ./gradlew ${tasks.joinToString(" ")}")
        gradle.run(tasks, onOutput = output::append) { success ->
            if (success) {
                log("Gradle tasks completed successfully", LogEntry.LogLevel.SUCCESS)
                if (WatchedFile.THEME in batch) gradle.refreshProjectFiles()
                if (WatchedFile.CONFIG in batch) {
                    log("Syncing Gradle project")
                    gradle.syncProject()
                }
            } else {
                // The log shows newest first: add the details bottom-up, then the header above them.
                output.failureSummary().asReversed().forEach { log(it, LogEntry.LogLevel.ERROR) }
                log("Gradle tasks failed (see the Build tool window for the full output)", LogEntry.LogLevel.ERROR)
            }
            runQueue.finished()?.let(::startBatch)
        }
    }

    private fun changedPaths(event: VFileEvent): List<String> =
        when (event) {
            is VFileContentChangeEvent, is VFileCreateEvent -> listOf(event.path)
            is VFileMoveEvent -> listOf(event.newPath)
            is VFileCopyEvent -> listOfNotNull(event.findCreatedFile()?.path)
            is VFilePropertyChangeEvent ->
                if (event.propertyName == VirtualFile.PROP_NAME) listOf(event.newPath) else emptyList()
            else -> emptyList()
        }

    private fun publish(action: VonageConfigEvents.() -> Unit) {
        ApplicationManager.getApplication().invokeLater(
            { project.messageBus.syncPublisher(VonageConfigEvents.TOPIC).action() },
            project.disposed,
        )
    }

    companion object {
        const val TOOL_WINDOW_ID = "Vonage"
        private const val MAX_LOG_ENTRIES = 200
        private const val DEBOUNCE_MILLIS = 750L

        fun getInstance(project: Project): VonageConfigService = project.service()
    }
}
