package com.metalbear.mirrord

import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.fileChooser.FileChooserDescriptor
import com.intellij.openapi.fileChooser.FileChooserFactory
import com.intellij.openapi.fileChooser.PathChooserDialog
import com.intellij.openapi.fileChooser.impl.FileChooserFactoryImpl
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.popup.ListPopupStep
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.io.NioFiles
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.TestActionEvent
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.replaceService
import com.intellij.ui.UiInterceptors
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.fields.ExtendableTextField
import com.intellij.util.ui.UIUtil
import java.awt.Component
import java.awt.Container
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.BoxLayout
import javax.swing.JComponent
import javax.swing.JTextField

/** Checks how the mirrord menu shows the active config of the project, and what its config dialogs do with it. */
class MirrordSelectActiveConfigTest : BasePlatformTestCase() {
    private lateinit var settingsBefore: MirrordSettingsState.MirrordState

    /** A directory on disk, outside the project. Files that the test fixture adds exist only in memory. */
    private lateinit var directory: Path

    private var activeConfig: VirtualFile?
        get() = project.service<MirrordProjectService>().activeConfig
        set(value) {
            project.service<MirrordProjectService>().activeConfig = value
        }

    override fun setUp() {
        super.setUp()

        directory = Files.createTempDirectory("mirrord-configs").toRealPath()

        // Building the menu reads the operator logins with the mirrord binary. Without a binary, and with no way to
        // download one, the menu skips that.
        settingsBefore = MirrordSettingsState.instance.mirrordState
        MirrordSettingsState.instance.mirrordState = MirrordSettingsState.MirrordState().apply {
            autoUpdate = false
            mirrordVersion = "999.0.0"
        }
    }

    override fun tearDown() {
        try {
            activeConfig = null
            NioFiles.deleteRecursively(directory)
            MirrordSettingsState.instance.mirrordState = settingsBefore
        } finally {
            super.tearDown()
        }
    }

    /** Picks a menu item, and lets [useDialog] act on the dialog that it opens. */
    private fun pickMenuItem(name: String, useDialog: (DialogWrapper) -> Unit) {
        val event = TestActionEvent.createTestEvent(SimpleDataContext.getProjectContext(project))
        val menu = MirrordDropDown().getActionGroup(event) as DefaultActionGroup
        val action: AnAction = menu.childActionsOrStubs.single { it.templateText == name }

        var opened = false
        UiInterceptors.register(object : UiInterceptors.UiInterceptor<DialogWrapper>(DialogWrapper::class.java) {
            override fun doIntercept(component: DialogWrapper) {
                opened = true
                useDialog(component)
            }
        })
        action.actionPerformed(event)
        assertTrue("$name did not open a dialog", opened)
    }

    private fun selectActiveConfig(useDialog: (DialogWrapper) -> Unit) = pickMenuItem("Select Active Config", useDialog)

    private val DialogWrapper.textField
        get() = preferredFocusedComponent as JTextField

    /** The panel with the text field and the list. A dialog without a window has no content pane to get it from. */
    private val DialogWrapper.centerPanel
        get() = generateSequence<Container>(textField) { it.parent }.last() as JComponent

    /** The Browse button is an icon inside the text field. */
    private val DialogWrapper.browseIcons
        get() = (textField as ExtendableTextField).extensions

    private val DialogWrapper.rows
        get() = UIUtil.findComponentOfType(centerPanel, JBList::class.java)!!

    /** Lays out the dialog's panel taller than it needs, as an error text or a larger window does. */
    private fun DialogWrapper.assertTheListTakesTheExtraHeight() {
        val panel = generateSequence<Container>(textField) { it.parent }.first { it.layout is BoxLayout } as JComponent
        // The text field, or the component that adds the Browse button to it.
        val field = panel.getComponent(0)
        val list = UIUtil.findComponentOfType(panel, JBScrollPane::class.java)!!

        panel.setSize(500, panel.preferredSize.height + 300)
        panel.doLayout()

        assertEquals("the height of the text field", field.preferredSize.height, field.height)
        assertTrue("the list did not grow", list.height >= list.preferredSize.height + 300)
    }

    private fun DialogWrapper.selectRow(row: String) {
        rows.setSelectedValue(row, false)
        assertEquals("there is no such row", row, rows.selectedValue)
    }

    private fun createConfig(name: String): Path = Files.writeString(directory.resolve(name), "{}")

    private fun assertActiveConfig(file: Path) = assertEquals(file, activeConfig?.toNioPath())

    /** Collects the text of the notifications that the plugin shows in this project. */
    private fun collectNotifications(): List<String> {
        val notifications = mutableListOf<String>()
        project.messageBus.connect(testRootDisposable).subscribe(
            Notifications.TOPIC,
            object : Notifications {
                override fun notify(notification: Notification) {
                    notifications += notification.content
                }
            }
        )
        return notifications
    }

    fun testOkWithNothingSelectedUnsetsTheConfigAndSaysSoOnce() {
        activeConfig = myFixture.addFileToProject("mirrord.json", "{}").virtualFile
        val notifications = collectNotifications()

        selectActiveConfig { it.performOKAction() }

        assertNull(activeConfig)
        assertEquals(listOf("mirrord active config has been unset"), notifications)

        // There is no active config now, so another OK has nothing to report.
        selectActiveConfig { it.performOKAction() }

        assertEquals(1, notifications.size)
    }

    fun testFilterTextWithNothingSelectedUnsetsTheConfig() {
        val config = myFixture.addFileToProject("mirrord.json", "{}").virtualFile

        for (text in listOf("no such config", "configs/mirrord.json")) {
            activeConfig = config

            selectActiveConfig {
                it.textField.text = text
                it.performOKAction()
            }

            assertNull("'$text' did not unset the config", activeConfig)
        }
    }

    fun testPathOutsideTheProjectBecomesTheActiveConfig() {
        val config = createConfig("staging.json")
        val notifications = collectNotifications()

        selectActiveConfig {
            it.textField.text = config.toString()
            it.performOKAction()
        }

        assertActiveConfig(config)
        assertEmpty(notifications)
    }

    fun testWrongPathKeepsTheDialogOpenAndTheActiveConfig() {
        val previous = myFixture.addFileToProject("mirrord.json", "{}").virtualFile
        activeConfig = previous
        val notifications = collectNotifications()

        selectActiveConfig {
            it.textField.text = directory.resolve("missing.json").toString()
            it.performOKAction()

            assertFalse("the dialog closed", it.isDisposed)
        }

        assertEquals(previous, activeConfig)
        assertEmpty(notifications)
    }

    fun testWrongPathCanBeCorrected() {
        val config = createConfig("staging.json")

        selectActiveConfig {
            it.textField.text = directory.toString()
            it.performOKAction()
            it.textField.text = config.toString()
            it.performOKAction()
        }

        assertActiveConfig(config)
    }

    fun testSelectedRowWinsOverThePath() {
        val config = createConfig("staging.json")
        activeConfig = myFixture.addFileToProject("mirrord.json", "{}").virtualFile

        selectActiveConfig {
            it.textField.text = config.toString()
            it.selectRow("Unset active config")
            it.performOKAction()
        }

        assertNull(activeConfig)
    }

    fun testPathTypedAfterSelectingARowWins() {
        val config = createConfig("staging.json")
        activeConfig = myFixture.addFileToProject("mirrord.json", "{}").virtualFile

        selectActiveConfig {
            it.selectRow("Unset active config")
            // Typing filters the list, which clears the selected row, so the path that the user typed last wins.
            it.textField.text = config.toString()
            it.performOKAction()
        }

        assertActiveConfig(config)
    }

    fun testConfigOfTheProjectBecomesTheActiveConfig() {
        // The list only has files that are on disk, so a file of the test fixture would not be in it.
        val config = createConfig("mirrord.json")
        val root = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory)!!
        PsiTestUtil.addContentRoot(module, root)
        try {
            selectActiveConfig {
                it.textField.text = "mirrord"
                it.selectRow(LocalFileSystem.getInstance().findFileByNioFile(config)!!.relativePath(project))
                it.performOKAction()
            }
        } finally {
            PsiTestUtil.removeContentEntry(module, root)
        }

        assertActiveConfig(config)
    }

    fun testBrowsedFileWinsOverARowSelectedBefore() {
        val config = createConfig("staging.json")
        val chosen = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(config)!!
        ApplicationManager.getApplication().replaceService(
            FileChooserFactory::class.java,
            object : FileChooserFactoryImpl() {
                override fun createPathChooser(descriptor: FileChooserDescriptor, project: Project?, parent: Component?) =
                    PathChooserDialog { _, callback -> callback.consume(listOf(chosen)) }
            },
            testRootDisposable
        )

        // The text field ignores a text that it already has, so browsing to the same file is a case of its own.
        for (textBefore in listOf("", chosen.presentableUrl)) {
            activeConfig = null

            selectActiveConfig {
                it.textField.text = textBefore
                it.selectRow("Unset active config")
                it.browseIcons.single().actionOnClick!!.run()
                it.performOKAction()
            }

            assertActiveConfig(config)
        }
    }

    fun testTheDialogThatOpensAConfigDoesNotAcceptPaths() {
        val previous = myFixture.addFileToProject("mirrord.json", "{}").virtualFile
        activeConfig = previous
        val notifications = collectNotifications()

        pickMenuItem("mirrord config file") {
            assertEmpty(it.browseIcons)
            it.textField.text = directory.resolve("missing.json").toString()
            it.performOKAction()

            assertTrue("the dialog did not close", it.isOK)
        }

        assertEquals(previous, activeConfig)
        assertEmpty(notifications)
    }

    fun testMenuShowsTheWholePathOfTheActiveConfig() {
        // The platform reads `_` and `&` in the text of a menu item as the mark of a keyboard shortcut.
        val config = createConfig("run_1&2.json")
        val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(config)!!
        activeConfig = file

        val event = TestActionEvent.createTestEvent(SimpleDataContext.getProjectContext(project))
        val menu = MirrordDropDown()
        val popup = menu.createPopup(menu.getActionGroup(event), event) {}
        Disposer.register(testRootDisposable, popup)

        @Suppress("UNCHECKED_CAST")
        val step = popup.listStep as ListPopupStep<Any>
        val rows = step.values.map { step.getTextFor(it) }
        assertContainsElements(rows, "Active Config: ${file.relativePath(project)}")
    }

    fun testTheListTakesTheExtraHeightOfTheDialog() {
        activeConfig = myFixture.addFileToProject("mirrord.json", "{}").virtualFile

        selectActiveConfig { it.assertTheListTakesTheExtraHeight() }
        pickMenuItem("mirrord config file") { it.assertTheListTakesTheExtraHeight() }
    }
}
