package com.vonage.confighelper.service

import java.io.File

object ProjectPaths {

    /** Returns the path with `/` separators, as `VirtualFile.path` does. */
    fun resolve(basePath: String, settingPath: String): String {
        val file = File(settingPath.trim())
        val absolute = if (file.isAbsolute) file else File(basePath, settingPath.trim())
        return absolute.toPath().normalize().toString().replace('\\', '/')
    }

    fun relativize(basePath: String, path: String): String {
        val base = File(basePath).toPath().normalize()
        val target = File(path).toPath().normalize()
        return if (target.startsWith(base)) {
            base.relativize(target).toString().replace('\\', '/')
        } else {
            path
        }
    }

    fun validate(settingPath: String): String? {
        val trimmed = settingPath.trim()
        return when {
            trimmed.isEmpty() -> "Path is required"
            !trimmed.endsWith(".json", ignoreCase = true) -> "Must be a .json file"
            else -> null
        }
    }

    /** Only a warning: a project may have just one of the files, which still activates the plugin. */
    fun missingFileWarning(basePath: String?, settingPath: String): String? {
        val resolved = basePath?.let { resolve(it, settingPath) } ?: return null
        return if (File(resolved).isFile) null else "File not found: $resolved"
    }
}
