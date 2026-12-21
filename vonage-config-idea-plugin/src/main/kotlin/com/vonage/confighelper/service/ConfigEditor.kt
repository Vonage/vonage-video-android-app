package com.vonage.confighelper.service

import com.intellij.json.psi.JsonBooleanLiteral
import com.intellij.json.psi.JsonElementGenerator
import com.intellij.json.psi.JsonFile
import com.intellij.json.psi.JsonObject
import com.intellij.json.psi.JsonValue
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiManager

object ConfigEditor {

    /** Must be called on the EDT. */
    fun toggleBoolean(project: Project, file: VirtualFile, path: List<String>): Boolean {
        val psiFile = PsiManager.getInstance(project).findFile(file) as? JsonFile
        val documentManager = PsiDocumentManager.getInstance(project)
        val document = psiFile?.let(documentManager::getDocument) ?: return false
        documentManager.commitDocument(document)

        val literal = findValue(psiFile, path) as? JsonBooleanLiteral ?: return false
        val newValue = !literal.value
        WriteCommandAction.writeCommandAction(project, psiFile)
            .withName("Set ${path.joinToString(".")} to $newValue")
            .run<RuntimeException> {
                literal.replace(JsonElementGenerator(project).createValue<JsonValue>(newValue.toString()))
            }
        FileDocumentManager.getInstance().saveDocument(document)
        return true
    }

    fun findValue(file: JsonFile, path: List<String>): JsonValue? =
        path.fold(file.topLevelValue) { current, key ->
            (current as? JsonObject)?.findProperty(key)?.value ?: return null
        }
}
