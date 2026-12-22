package com.metalbear.mirrord

import com.intellij.openapi.diagnostic.ControlFlowException
import com.intellij.openapi.util.io.OSAgnosticPathUtil
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * The path that the user entered does not lead to a usable config file.
 *
 * The config dialog shows [message] as its error text. The message must not contain the path, for two reasons. The dialog
 * wraps the text only at spaces, so a long path would make the text wider than the dialog and cut it off. It also renders
 * the text as HTML, so a path with `<` or `&` would be shown wrongly.
 */
internal class InvalidConfigPathException(override val message: String) : Exception(message)

/**
 * Finds the config file at the path in [text], which the user entered in the config dialog.
 *
 * The path must be absolute after `~` is expanded. A relative path would be resolved against the working directory of
 * the IDE, which the user doesn't know. [OSAgnosticPathUtil.isAbsolute] also counts `C:\` and UNC paths, so a Windows
 * path reaches the target environment from an IDE on Linux or macOS. `isAbsolute` only recognizes UNC paths written
 * with `/`, such as `//wsl.localhost/Ubuntu`. Browse fills in `\\wsl.localhost\Ubuntu` for a file in WSL, so the check
 * gets the path with each `\` replaced by `/`.
 *
 * It looks on the IDE host first, then in the project's target environment, such as a WSL distribution or a dev
 * container. A path with `~` is only looked up on the IDE host, because `~` is the home directory there, as in the IDE's
 * other path fields. The file system calls can be slow for a target environment, so this must not run on the UI thread.
 *
 * Any regular file is accepted, whatever its name or content. The mirrord CLI reads a file without an extension as JSON,
 * and `mirrord verify-config` reports a file that it cannot use when the next run starts. The file can also be one that
 * mirrord cannot see, such as `C:\mirrord.json` when the project is in WSL, which the CLI reports too.
 *
 * @param targetToHostPath turns a path in the target environment into one that the IDE host can open. It can throw when
 * there is no such path.
 * @throws InvalidConfigPathException when the path is not absolute, or does not lead to a regular file.
 */
internal fun findConfigFile(text: String, targetToHostPath: (String) -> Path): Path {
    // Windows Explorer puts quotes around the path that "Copy as path" copies.
    val path = text.trim().removeSurrounding("\"")
    val hostPath = OSAgnosticPathUtil.expandUserHome(path)
    if (!OSAgnosticPathUtil.isAbsolute(hostPath.replace('\\', '/'))) {
        throw InvalidConfigPathException("Enter an absolute path, or use Browse. To use a config from the list, select it.")
    }

    // The IDE host cannot represent some paths that a target environment can, such as a path with `:` in an IDE on
    // Windows.
    val onHost = try {
        Path.of(hostPath)
    } catch (e: InvalidPathException) {
        null
    }

    val hostFile = onHost?.let { existingPath("file system of the IDE host") { it } }

    val targetFile = if (hostFile != null || path.startsWith("~")) {
        null
    } else {
        existingPath("target environment") {
            // In a local project, the target environment is the IDE host, so this is the path that the host lookup just
            // checked. Checking it again would double the wait on a slow file system.
            targetToHostPath(path).takeIf { it != onHost }
        }
    }

    val file = hostFile ?: targetFile
        ?: throw InvalidConfigPathException("Cannot find a file at this path. Enter the absolute path of a mirrord config file, or use Browse.")

    if (Files.isDirectory(file)) {
        throw InvalidConfigPathException("This path is a directory. Choose a mirrord config file inside it.")
    }
    // mirrord would wait forever to read a named pipe.
    if (!Files.isRegularFile(file)) {
        throw InvalidConfigPathException("This path is not a regular file. Choose a mirrord config file.")
    }

    return file
}

/**
 * The path from [resolvePath], or null when it has no path to check, nothing exists there, or the lookup in [place]
 * fails.
 */
private fun existingPath(place: String, resolvePath: () -> Path?): Path? = try {
    resolvePath()?.takeIf { Files.exists(it) }
} catch (e: Throwable) {
    // Cancellation is control flow. Swallowing it would turn it into the error for a mistyped path.
    if (e is ControlFlowException) throw e

    // The dialog shows the same error as for a mistyped path, so only the log tells that the lookup itself failed.
    MirrordLogger.logger.info("mirrord.config: lookup of the entered config file failed in the $place: $e")
    null
}
