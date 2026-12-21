package com.metalbear.mirrord

import com.intellij.openapi.util.io.OSAgnosticPathUtil
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension

/**
 * The extensions that the config dialog accepts in a path.
 *
 * The mirrord CLI reads files with these extensions, and it also reads a file without an extension, as JSON. The dialog
 * rejects such a file to keep its rule simple.
 *
 * [MirrordConfigAPI.isValidConfigExt] has no `yml`. It decides which files the plugin finds on its own, so adding `yml`
 * there could change the default config of a project.
 */
internal val CONFIG_FILE_EXTENSIONS = listOf("json", "toml", "yaml", "yml")

/**
 * The path that the user entered does not lead to a usable config file.
 *
 * The config dialog shows [message] as its error text. The message must not contain the path, for two reasons. The dialog
 * wraps the text only at spaces, so a long path would make the text wider than the dialog and cut it off. It also renders
 * the text as HTML, so a path with `<` or `&` would be shown wrongly.
 */
internal class InvalidConfigPathException(override val message: String) : Exception(message)

/**
 * Reads the text of the config dialog as a path, or returns null when it is text to filter the list with.
 *
 * Relative paths count as filter text, because the labels in the list are relative paths too.
 */
internal fun configPathFrom(text: String): String? {
    // Windows Explorer puts quotes around the path that "Copy as path" copies.
    val path = text.trim().removeSurrounding("\"")

    val isPath = path.startsWith("/") || // Also on Windows, where it can be a path in the project's WSL distribution.
        path == "~" || path.startsWith("~/") || path.startsWith("~\\") ||
        runCatching { Path.of(path).isAbsolute }.getOrDefault(false)

    return path.takeIf { isPath }
}

/**
 * Finds the config file at [path], which comes from [configPathFrom].
 *
 * It looks on the IDE host first, then in the project's target environment, such as a WSL distribution or a dev
 * container. A path with `~` is only looked up on the IDE host, because `~` is the home directory there, as in the IDE's
 * other path fields. The file system calls can be slow for a target environment, so this must not run on the UI thread.
 *
 * The file can still be one that mirrord cannot see, such as `C:\mirrord.json` when the project is in WSL. The mirrord CLI
 * reports that when it starts.
 *
 * @param targetToHostPath turns a path in the target environment into one that the IDE host can open. It can throw when
 * there is no such path.
 * @throws InvalidConfigPathException when the IDE host cannot read a file at [path], or the file does not have one of the
 * [CONFIG_FILE_EXTENSIONS].
 */
internal fun findConfigFile(path: String, targetToHostPath: (String) -> Path): Path {
    val hostFile = existingPath("file system of the IDE host") { Path.of(OSAgnosticPathUtil.expandUserHome(path)) }

    val file = hostFile
        ?: (if (path.startsWith("~")) null else existingPath("target environment") { targetToHostPath(path) })
        ?: throw InvalidConfigPathException("Cannot find a file at this path. Enter the absolute path of a mirrord config file, or use Browse.")

    if (Files.isDirectory(file)) {
        throw InvalidConfigPathException("This path is a directory. Choose a mirrord config file inside it.")
    }
    if (!Files.isReadable(file)) {
        throw InvalidConfigPathException("Cannot read this file. Check that you have permission to read it.")
    }
    if (file.extension !in CONFIG_FILE_EXTENSIONS) {
        throw InvalidConfigPathException("This is not a mirrord config file. The name must end in .json, .toml, .yaml or .yml.")
    }

    return file
}

/** The path from [resolvePath], or null when nothing exists there or the lookup in [place] fails. */
private fun existingPath(place: String, resolvePath: () -> Path): Path? =
    runCatching { resolvePath().takeIf { Files.exists(it) } }
        // The dialog shows the same error as for a mistyped path, so only the log tells that the lookup itself failed.
        .onFailure { MirrordLogger.logger.info("mirrord.config: lookup of the entered config file failed in the $place: $it") }
        .getOrNull()
