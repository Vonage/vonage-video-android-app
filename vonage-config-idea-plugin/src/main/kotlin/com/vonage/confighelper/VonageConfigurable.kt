package com.vonage.confighelper

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.panel
import com.vonage.confighelper.service.ProjectPaths
import com.vonage.confighelper.service.VonageConfigHelper
import com.vonage.confighelper.service.VonageConfigService

class VonageConfigurable(
    private val project: Project,
) : BoundConfigurable("Vonage Reference App Config") {

    override fun createPanel(): DialogPanel {
        val state = VonageConfigHelper.getInstance(project).state
        return panel {
            row("Config file:") {
                jsonFileField()
                    .bindText(state::configFilePath)
                    .comment("Relative to the project root. Watched for changes; runs generateVonageConfig.")
            }
            row("Theme file:") {
                jsonFileField()
                    .bindText(state::themeFilePath)
                    .comment("Relative to the project root. Watched for changes; runs updateTheme.")
            }
            row {
                checkBox("Run Gradle tasks automatically when these files change")
                    .bindSelected(state::autoRunGradleTasks)
            }
        }
    }

    override fun apply() {
        super.apply()
        VonageConfigService.getInstance(project).onSettingsChanged()
    }

    private fun com.intellij.ui.dsl.builder.Row.jsonFileField() =
        textFieldWithBrowseButton(
            FileChooserDescriptorFactory.singleFile().withExtensionFilter("json"),
            project,
        ) { file -> project.basePath?.let { ProjectPaths.relativize(it, file.path) } ?: file.path }
            .align(AlignX.FILL)
            .validationOnApply { field ->
                ProjectPaths.validate(field.text)?.let { error(it) }
                    ?: ProjectPaths.missingFileWarning(project.basePath, field.text)?.let { warning(it) }
            }
}
