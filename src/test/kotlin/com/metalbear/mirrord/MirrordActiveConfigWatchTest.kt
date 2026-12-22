package com.metalbear.mirrord

import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/** Checks which deletions in the file system unset the active config. */
class MirrordActiveConfigWatchTest : BasePlatformTestCase() {
    private val service
        get() = project.service<MirrordProjectService>()

    override fun tearDown() {
        try {
            service.activeConfig = null
        } finally {
            super.tearDown()
        }
    }

    private fun delete(path: String) {
        val file = myFixture.findFileInTempDir(path)!!
        WriteAction.runAndWait<Exception> { file.delete(this) }
    }

    fun testDeletingADirectoryOfTheActiveConfigUnsetsIt() {
        service.activeConfig = myFixture.addFileToProject("configs/staging.json", "{}").virtualFile

        delete("configs")

        assertNull(service.activeConfig)
    }

    fun testDeletingAFileWhosePathStartsLikeTheActiveConfigKeepsIt() {
        // A neighbour named like the config without its extension, such as a directory of related files.
        val config = myFixture.addFileToProject("configs/staging.json", "{}").virtualFile
        myFixture.addFileToProject("configs/staging/notes.txt", "")
        myFixture.addFileToProject("configs/stag", "")
        service.activeConfig = config

        delete("configs/staging")
        delete("configs/stag")

        assertEquals(config, service.activeConfig)
    }
}
