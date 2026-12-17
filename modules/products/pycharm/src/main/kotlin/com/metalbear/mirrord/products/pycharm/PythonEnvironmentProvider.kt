package com.metalbear.mirrord.products.pycharm

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.project.Project
import com.intellij.openapi.projectRoots.SdkAdditionalData
import com.jetbrains.python.run.AbstractPythonRunConfiguration
import com.jetbrains.python.run.PythonCommandLineEnvironmentProvider
import com.jetbrains.python.run.PythonRunParams

/**
 * Starts mirrord when PyCharm debugs with debugpy. On that path the Python DAP plugin builds the
 * debuggee's environment without calling [PythonRunConfigurationExtension] or [PythonCommandLineProvider],
 * and this extension point is the only public hook there that can add variables to it. PyCharm's
 * legacy launch path calls this provider too, see [PythonRunConfigurationExtension.patchCommandLine].
 *
 * Setting `MIRRORD_DETECT_DEBUGGER_PORT` to `debugpy` makes the layer read the debugger's port from
 * the debuggee's `--connect` argument, so the debuggee's connection to the debug adapter stays local.
 */
class PythonEnvironmentProvider : PythonCommandLineEnvironmentProvider {
    override fun extendEnvironment(
        project: Project,
        data: SdkAdditionalData?,
        cmdLine: GeneralCommandLine,
        runParams: PythonRunParams?
    ) {
        if (runParams is AbstractPythonRunConfiguration<*> && startMirrord(runParams, cmdLine)) {
            cmdLine.environment["MIRRORD_DETECT_DEBUGGER_PORT"] = "debugpy"
        }
    }
}
