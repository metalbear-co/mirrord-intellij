package com.metalbear.mirrord

import com.intellij.openapi.util.SystemInfo
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.util.io.NioFiles
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Files
import java.nio.file.Path

/** Checks how the mirrord menu and the config dialog name a config file. */
class MirrordConfigLabelTest : BasePlatformTestCase() {
    /** A directory next to the project, whose path starts with the path of the project directory. */
    private val siblingDirectory
        get() = Path.of("${project.basePath!!}-configs")

    private fun createConfig(directory: Path): VirtualFile {
        Files.createDirectories(directory)
        val config = Files.writeString(directory.resolve("mirrord.json"), "{}")
        return LocalFileSystem.getInstance().refreshAndFindFileByNioFile(config)!!
    }

    private fun deletingAfterwards(directory: Path, block: () -> Unit) {
        try {
            block()
        } finally {
            NioFiles.deleteRecursively(directory)
        }
    }

    /** Checks the label of [config], which is in [siblingDirectory], with the home directory right above it. */
    private fun assertRelativeToTheHomeDirectory(config: VirtualFile) {
        val home = System.getProperty("user.home")
        System.setProperty("user.home", siblingDirectory.parent.toString())
        try {
            // The platform does not shorten the home directory on Windows.
            val expected = if (SystemInfo.isWindows) config.presentableUrl else "~/${siblingDirectory.fileName}/mirrord.json"

            assertEquals(expected, config.relativePath(project))
        } finally {
            System.setProperty("user.home", home)
        }
    }

    fun testConfigInTheProjectIsRelativeToTheProject() {
        val directory = Path.of(project.basePath!!, "label-test")
        deletingAfterwards(directory) {
            val label = createConfig(directory).relativePath(project)

            assertEquals("label-test/mirrord.json", FileUtil.toSystemIndependentName(label))
        }
    }

    fun testConfigNextToTheProjectIsRelativeToTheHomeDirectory() {
        deletingAfterwards(siblingDirectory) {
            assertRelativeToTheHomeDirectory(createConfig(siblingDirectory))
        }
    }

    fun testConfigInAContentRootNextToTheProjectIsRelativeToTheHomeDirectory() {
        deletingAfterwards(siblingDirectory) {
            val config = createConfig(siblingDirectory)
            PsiTestUtil.addContentRoot(module, config.parent)
            try {
                assertRelativeToTheHomeDirectory(config)
            } finally {
                PsiTestUtil.removeContentEntry(module, config.parent)
            }
        }
    }
}
