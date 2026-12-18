package com.metalbear.mirrord

import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.components.service
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.TestActionEvent
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.UiInterceptors

/** Checks what the **Select Active Config** menu item does with the active config of the project. */
class MirrordSelectActiveConfigTest : BasePlatformTestCase() {
    private lateinit var settingsBefore: MirrordSettingsState.MirrordState

    private var activeConfig: VirtualFile?
        get() = project.service<MirrordProjectService>().activeConfig
        set(value) {
            project.service<MirrordProjectService>().activeConfig = value
        }

    override fun setUp() {
        super.setUp()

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
            MirrordSettingsState.instance.mirrordState = settingsBefore
        } finally {
            super.tearDown()
        }
    }

    /** Picks the menu item, and lets [useDialog] act on the dialog that it opens. */
    private fun selectActiveConfig(useDialog: (DialogWrapper) -> Unit) {
        val event = TestActionEvent.createTestEvent(SimpleDataContext.getProjectContext(project))
        val menu = MirrordDropDown().getActionGroup(event) as DefaultActionGroup
        val action: AnAction = menu.childActionsOrStubs.single { it.templateText == "Select Active Config" }

        UiInterceptors.register(object : UiInterceptors.UiInterceptor<DialogWrapper>(DialogWrapper::class.java) {
            override fun doIntercept(component: DialogWrapper) = useDialog(component)
        })
        action.actionPerformed(event)
    }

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
}
