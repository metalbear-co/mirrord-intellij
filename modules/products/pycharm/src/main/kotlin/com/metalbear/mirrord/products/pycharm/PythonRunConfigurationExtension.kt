package com.metalbear.mirrord.products.pycharm

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.RunnerSettings
import com.jetbrains.python.run.AbstractPythonRunConfiguration
import com.jetbrains.python.run.PythonRunConfigurationExtension

class PythonRunConfigurationExtension : PythonRunConfigurationExtension() {
    override fun isApplicableFor(configuration: AbstractPythonRunConfiguration<*>): Boolean {
        return true
    }

    override fun isEnabledFor(
        applicableConfiguration: AbstractPythonRunConfiguration<*>,
        runnerSettings: RunnerSettings?
    ): Boolean {
        return true
    }

    override fun patchCommandLine(
        configuration: AbstractPythonRunConfiguration<*>,
        runnerSettings: RunnerSettings?,
        cmdLine: GeneralCommandLine,
        runnerId: String
    ) {
        // Starts mirrord only for a launch that reached this hook without `PythonEnvironmentProvider`.
        // No PyCharm run state is known to do that, so this call normally returns at the marker.
        startMirrord(configuration, cmdLine)

        // Launches that reach this hook run without a debugger or debug with pydevd, so this also
        // replaces the `debugpy` that `PythonEnvironmentProvider` set on the legacy path.
        cmdLine.environment["MIRRORD_DETECT_DEBUGGER_PORT"] = "pydevd"
    }
}
