package com.vonage.confighelper.service

import java.io.File

/** Path helpers kept free of IntelliJ APIs so they can be unit tested. */
object ProjectPaths {

    /**
     * Resolves [settingPath] (relative to [basePath], or absolute) to a normalized,
     * system-independent path, the format IntelliJ's VFS uses for `VirtualFile.path`.
     */
    fun resolve(basePath: String, settingPath: String): String {
        val file = File(settingPath.trim())
        val absolute = if (file.isAbsolute) file else File(basePath, settingPath.trim())
        return absolute.toPath().normalize().toString().replace('\\', '/')
    }

    /** Returns [path] relative to [basePath] when it is inside it, otherwise [path] unchanged. */
    fun relativize(basePath: String, path: String): String {
        val base = File(basePath).toPath().normalize()
        val target = File(path).toPath().normalize()
        return if (target.startsWith(base)) {
            base.relativize(target).toString().replace('\\', '/')
        } else {
            path
        }
    }

    /** Validation message for a settings path, or null when it points to an existing JSON file. */
    fun validate(basePath: String?, settingPath: String): String? {
        val trimmed = settingPath.trim()
        return when {
            trimmed.isEmpty() -> "Path is required"
            !trimmed.endsWith(".json", ignoreCase = true) -> "Must be a .json file"
            basePath == null -> null
            !File(resolve(basePath, trimmed)).isFile -> "File not found: ${resolve(basePath, trimmed)}"
            else -> null
        }
    }
}
