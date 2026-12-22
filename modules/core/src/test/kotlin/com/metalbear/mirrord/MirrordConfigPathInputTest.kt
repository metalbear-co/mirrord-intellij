package com.metalbear.mirrord

import com.intellij.openapi.progress.ProcessCanceledException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/**
 * Checks which text in the config dialog leads to a config file.
 *
 * The dialog reads any text as a path when no row is selected, so text that does not lead to a file has to be rejected
 * with an error that the user can act on.
 */
class MirrordConfigPathInputTest {
    @TempDir
    lateinit var directory: Path

    private fun createFile(name: String): Path = Files.writeString(directory.resolve(name), "{}")

    /** Looks for [path] only on the IDE host, as if the target environment had no such path. */
    private fun find(path: String): Path = findConfigFile(path) { throw IllegalArgumentException("no such path") }

    private fun assertRejected(path: Path) {
        val error = assertThrows(InvalidConfigPathException::class.java, { find(path.toString()) }, "accepted $path")

        // The dialog would cut off a message with a long path, and render the path as HTML.
        assertFalse(error.message.contains(path.fileName.toString()), "the path is in the message: ${error.message}")
    }

    @Test
    fun `whitespace and quotes around a path are not part of it`() {
        val file = createFile("my config.json")

        assertEquals(file, find("  \"$file\"\n"))
        assertEquals(file, find(" $file "))
    }

    @Test
    fun `text that is not an absolute path is rejected without a lookup`() {
        for (text in listOf("staging", "configs/mirrord.json", "./mirrord.json", "~user/mirrord.json", "\"")) {
            assertThrows(InvalidConfigPathException::class.java, {
                findConfigFile(text) { fail("looked up '$text' in the target environment") }
            }, "accepted '$text'")
        }
    }

    @Test
    fun `any regular file is accepted`() {
        // The mirrord CLI reads a file without an extension as JSON, and reports a file that it cannot use itself.
        for (name in listOf("staging.json", "staging.toml", "staging.yml", "STAGING.JSON", "staging", "notes.txt")) {
            val file = createFile(name)

            assertEquals(file, find(file.toString()))
        }
    }

    @Test
    fun `a home directory path is looked up in the home directory of the IDE host`() {
        val home = System.getProperty("user.home")
        System.setProperty("user.home", directory.toString())
        try {
            val file = createFile("mirrord.json")

            assertEquals(file, find("~/mirrord.json"))
        } finally {
            System.setProperty("user.home", home)
        }
    }

    @Test
    fun `paths that do not lead to a regular file are rejected`() {
        assertRejected(directory.resolve("missing.json"))
        assertRejected(Files.createDirectory(directory.resolve("directory.json")))
    }

    @Test
    fun `a named pipe is rejected`() {
        val pipe = directory.resolve("pipe.json")
        // Java cannot create a named pipe, and Windows has no such files in its file system.
        val created = runCatching { ProcessBuilder("mkfifo", pipe.toString()).start().waitFor() == 0 }.getOrDefault(false)
        assumeTrue(created)

        assertRejected(pipe)
    }

    @Test
    fun `a path that only exists in the target environment is found there`() {
        val file = createFile("mirrord.json")
        val pathInEnvironment = "/only/in/the/environment/mirrord.json"

        val found = findConfigFile(pathInEnvironment) { path ->
            assertEquals(pathInEnvironment, path)
            file
        }

        assertEquals(file, found)
    }

    @Test
    fun `a Windows path is looked up in the target environment on any IDE host`() {
        val file = createFile("mirrord.json")

        val paths = listOf(
            "C:\\only\\in\\the\\environment\\mirrord.json",
            "\\\\server\\share\\mirrord.json",
            // Browse fills in such a path for a file in WSL.
            "\\\\wsl.localhost\\Ubuntu\\tmp\\mirrord.json",
            "//wsl.localhost/Ubuntu/tmp/mirrord.json"
        )
        for (pathInEnvironment in paths) {
            val found = findConfigFile(pathInEnvironment) { path ->
                assertEquals(pathInEnvironment, path)
                file
            }

            assertEquals(file, found)
        }
    }

    @Test
    fun `the path that the IDE host just checked is not checked again in the target environment`() {
        val path = directory.resolve("mirrord.json")

        // In a local project, the target environment gives back the path that the host lookup checked. The file only
        // appears after that, so a second check of the same path would find it.
        val error = assertThrows(InvalidConfigPathException::class.java) {
            findConfigFile(path.toString()) { Files.writeString(path, "{}") }
        }

        assertTrue(error.message.startsWith("Cannot find a file"), error.message)
    }

    @Test
    fun `a home directory path is not looked up in the target environment`() {
        val fileInEnvironment = createFile("environment.json")

        assertThrows(InvalidConfigPathException::class.java) {
            findConfigFile("~/no-such-directory/mirrord.json") { fileInEnvironment }
        }
    }

    @Test
    fun `a cancelled lookup in the target environment is not taken for a missing file`() {
        assertThrows(ProcessCanceledException::class.java) {
            findConfigFile("/only/in/the/environment/mirrord.json") { throw ProcessCanceledException() }
        }
    }

    @Test
    fun `the IDE host comes before the target environment`() {
        val file = createFile("mirrord.json")
        val fileInEnvironment = createFile("environment.json")

        assertEquals(file, findConfigFile(file.toString()) { fileInEnvironment })
    }
}
