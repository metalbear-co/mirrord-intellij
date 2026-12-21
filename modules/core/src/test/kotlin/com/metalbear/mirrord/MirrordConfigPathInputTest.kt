package com.metalbear.mirrord

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

/**
 * Checks which text in the config dialog counts as a path, and which files it accepts.
 *
 * The first rule matters because OK unsets the active config when the text is not a path. A path that is taken for
 * filter text would therefore lose the user's config instead of showing what is wrong with the path.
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
    fun `absolute paths and home directory paths are paths`() {
        val absolute = directory.resolve("mirrord.json").toString()

        for (path in listOf(absolute, "/home/user/mirrord.json", "~", "~/mirrord.json", "~\\mirrord.json")) {
            assertEquals(path, configPathFrom(path))
        }
    }

    @Test
    fun `whitespace and quotes around a path are not part of it`() {
        assertEquals("/a b/mirrord.json", configPathFrom("  \"/a b/mirrord.json\"\n"))
        assertEquals("/a/mirrord.json", configPathFrom(" /a/mirrord.json "))
    }

    @Test
    fun `other text filters the list`() {
        for (text in listOf("", "  ", "\"", "staging", "configs/mirrord.json", "./mirrord.json", "~user/mirrord.json")) {
            assertNull(configPathFrom(text), "read '$text' as a path")
        }
    }

    @Test
    fun `every config format of the CLI is accepted`() {
        // The names do not contain "mirrord", which the plugin only needs to find config files on its own.
        for (name in listOf("staging.json", "staging.toml", "staging.yaml", "staging.yml")) {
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
    fun `paths that are not a config file are rejected`() {
        assertRejected(directory.resolve("missing.json"))
        assertRejected(Files.createDirectory(directory.resolve("directory.json")))
        assertRejected(createFile("staging.txt"))
        assertRejected(createFile("staging"))
    }

    @Test
    fun `an unreadable file is rejected`() {
        val file = createFile("mirrord.json")
        file.toFile().setReadable(false)
        // Windows has no such permission, and root can read every file.
        assumeFalse(Files.isReadable(file))

        assertRejected(file)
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
    fun `a home directory path is not looked up in the target environment`() {
        val fileInEnvironment = createFile("environment.json")

        assertThrows(InvalidConfigPathException::class.java) {
            findConfigFile("~/no-such-directory/mirrord.json") { fileInEnvironment }
        }
    }

    @Test
    fun `the IDE host comes before the target environment`() {
        val file = createFile("mirrord.json")
        val fileInEnvironment = createFile("environment.json")

        assertEquals(file, findConfigFile(file.toString()) { fileInEnvironment })
    }
}
