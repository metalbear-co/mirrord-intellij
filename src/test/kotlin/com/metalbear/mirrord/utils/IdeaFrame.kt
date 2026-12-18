package com.metalbear.mirrord.utils

import com.intellij.remoterobot.RemoteRobot
import com.intellij.remoterobot.data.RemoteComponent
import com.intellij.remoterobot.fixtures.*
import com.intellij.remoterobot.search.locators.byXpath
import com.intellij.remoterobot.stepsProcessing.step
import com.intellij.remoterobot.utils.component
import com.intellij.remoterobot.utils.waitFor
import java.time.Duration

// Note: some implementation is taken from the example provided at https://github.com/JetBrains/intellij-ui-test-robot

fun RemoteRobot.idea(function: IdeaFrame.() -> Unit) {
    find<IdeaFrame>(timeout = Duration.ofSeconds(120)).apply(function)
}

@FixtureName("Idea frame")
@DefaultXpath("IdeFrameImpl type", "//div[@class='IdeFrameImpl']")
class IdeaFrame(remoteRobot: RemoteRobot, remoteComponent: RemoteComponent) :
    CommonContainerFixture(remoteRobot, remoteComponent) {

    val enableMirrord
        get() = find<ContainerFixture>(byXpath("//div[@myicon='mirrord_disabled.svg']"), Duration.ofSeconds(30))

    val mirrordDropdownButton
        get() = find<ContainerFixture>(
            byXpath("//div[@visible_text='mirrord' and @class='ActionButtonWithText']"),
            Duration.ofSeconds(60)
        )

    val usageBanner
        get() = find<ContainerFixture>(
            byXpath("//div[@class='MyDialog' and @title='How to use mirrord']"),
            Duration.ofSeconds(30)
        )

    val startDebugging
        get() = find<ContainerFixture>(
            byXpath("//div[@class='ActionButton' and @myaction='Debug (Debug selected configuration)']")
        )

    val stopDebugging
        get() = findAll<ContainerFixture>(
            byXpath("//div[@class='ActionButton' and @myaction='Stop (Stop the process)']")
        ).first()

    val debuggerConnected
        get() = find<ContainerFixture>(
            byXpath("//div[@class='EditorComponentImpl' and contains(@visible_text, 'Connected to pydev debugger')]"),
            Duration.ofSeconds(30)
        )

    val appRunning
        get() = find<ContainerFixture>(
            byXpath("//div[@class='EditorComponentImpl' and contains(@visible_text, 'Press CTRL+C to quit')]"),
            Duration.ofSeconds(30)
        )

    val xDebuggerFramesList
        get() = find<ContainerFixture>(
            byXpath(
                "//div[@class='XDebuggerFramesList' and contains(@visible_text, 'get') and contains(@visible_text, 'app.py') and contains(@visible_text, '8')]"
            ),
            Duration.ofSeconds(30)
        )

    /**
     * Opens the mirrord toolbar dropdown and returns its menu.
     *
     * The toolbar recomputes action presentations on a background thread while the project is
     * being opened and indexed, so the button can report itself enabled and be disabled again
     * before the click lands. Clicks on a disabled button are silently dropped, so the button is
     * clicked again until the menu shows up.
     */
    fun openMirrordDropdownMenu(timeout: Duration = Duration.ofMinutes(2)): ContainerFixture {
        val menu = waitFor<ContainerFixture?>(
            duration = timeout,
            interval = Duration.ofSeconds(1),
            errorMessage = "mirrord dropdown menu did not open"
        ) {
            findMirrordDropdownMenu(Duration.ofSeconds(1))?.let { return@waitFor Pair(true, it) }

            clickMirrordDropdownButton()
            // Give the popup time to show before clicking again - the button is a toggle, so
            // clicking it while the popup is open would close it.
            val opened = findMirrordDropdownMenu(Duration.ofSeconds(10))
            Pair(opened != null, opened)
        }

        return menu!!
    }

    private fun findMirrordDropdownMenu(timeout: Duration): ContainerFixture? = runCatching {
        waitFor<ContainerFixture?>(duration = timeout, interval = Duration.ofMillis(500)) {
            val menu = findAll<ContainerFixture>(byXpath("//div[@class='MyList']"))
                .firstOrNull { it.hasText("mirrord for Teams") }
            Pair(menu != null, menu)
        }
    }.getOrNull()

    private fun clickMirrordDropdownButton() {
        val _ = runCatching {
            val button = mirrordDropdownButton
            if (button.isShowing && button.isComponentEnabled()) {
                button.click()
            }
        }
    }

    fun ContainerFixture.isComponentEnabled(): Boolean {
        return callJs(
            """
            component.isEnabled()
        """,
            true
        )
    }

    // dumb and smart mode refer to the state of the IDE when it is indexing and not indexing respectively
    @JvmOverloads
    fun <T> dumbAware(
        timeout: Duration = Duration.ofMinutes(5),
        waitAfter: Boolean = true,
        function: () -> T
    ): T {
        return step("Wait for smart mode") {
            waitFor(duration = timeout, interval = Duration.ofSeconds(5)) {
                runCatching { isDumbMode().not() }.getOrDefault(false)
            }
            val result = function()
            if (waitAfter) {
                step("...wait for smart mode again") {
                    waitFor(duration = timeout, interval = Duration.ofSeconds(5)) {
                        isDumbMode().not()
                    }
                }
            }
            result
        }
    }

    private fun isDumbMode(): Boolean {
        return callJs(
            """
            const frameHelper = com.intellij.openapi.wm.impl.ProjectFrameHelper.getFrameHelper(component)
            if (frameHelper) {
                const project = frameHelper.getProject()
                project ? com.intellij.openapi.project.DumbService.isDumb(project) : true
            } else { 
                true 
            }
        """,
            true
        )
    }
}

fun RemoteRobot.editorTabs(function: EditorTabs.() -> Unit) {
    find<EditorTabs>(timeout = Duration.ofSeconds(60)).apply(function)
}

// represents the open tabs in the editor
@DefaultXpath("EditorTabs type", "//div[@class='EditorTabs']")
class EditorTabs(remoteRobot: RemoteRobot, remoteComponent: RemoteComponent) :
    CommonContainerFixture(remoteRobot, remoteComponent) {

    fun isFileOpened(fileName: String): Boolean {
        return find<ContainerFixture>(
            byXpath("//div[@visible_text='$fileName' and @class='SimpleColoredComponent']"),
            Duration.ofSeconds(10)
        ).isShowing
    }
}

fun RemoteRobot.pythonSetupPrompt(function: PythonSetupPrompt.() -> Unit) {
    find<PythonSetupPrompt>(timeout = Duration.ofSeconds(60)).apply(function)
}

// inline Python environment setup prompt above the editor
@DefaultXpath(
    "Python setup prompt",
    "//div[@class='ActionLink' and @text='Set up Poetry environment']"
)
class PythonSetupPrompt(remoteRobot: RemoteRobot, remoteComponent: RemoteComponent) :
    CommonContainerFixture(remoteRobot, remoteComponent)

fun RemoteRobot.statusBar(function: StatusBar.() -> Unit) {
    find<StatusBar>(timeout = Duration.ofSeconds(60)).apply(function)
}

// represents the status bar at the bottom of the IDE, showing tasks like indexing
@DefaultXpath("IdeStatusBarImpl type", "//div[@class='IdeStatusBarImpl']")
class StatusBar(remoteRobot: RemoteRobot, remoteComponent: RemoteComponent) :
    CommonContainerFixture(remoteRobot, remoteComponent) {

    val progressIcon
        get() = find<ContainerFixture>(
            byXpath("//div[@class='AsyncProcessIcon']"),
            Duration.ofSeconds(30)
        )

    fun waitForProgressFinished(timeout: Duration) {
        waitFor(duration = timeout, errorMessage = "There are still some active background processes") {
            val found = find<ContainerFixture>(
                byXpath("//div[@class='InlineProgressPanel']")
            ).findAllText().map { it.text }
            found.isEmpty()
        }
    }
}

fun RemoteRobot.openFile(path: String) {
    val ideaFrame = component("//div[@class='IdeFrameImpl']")
    ideaFrame.runJs(
        """
            importPackage(com.intellij.openapi.fileEditor)
            importPackage(com.intellij.openapi.vfs)
            importPackage(com.intellij.openapi.wm.impl)
            importClass(com.intellij.openapi.application.ApplicationManager)
            
            const path = '$path'
            const frameHelper = ProjectFrameHelper.getFrameHelper(component)
            if (frameHelper) {
                const project = frameHelper.getProject()
                const projectPath = project.getBasePath()
                const file = LocalFileSystem.getInstance().findFileByPath(projectPath + '/' + path)
                const openFileFunction = new Runnable({
                    run: function() {
                        FileEditorManager.getInstance(project).openTextEditor(
                            new OpenFileDescriptor(
                                project,
                                file
                            ), true
                        )
                    }
                })
                ApplicationManager.getApplication().invokeLater(openFileFunction)
            }
        """,
        true
    )
}
