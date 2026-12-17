package com.metalbear.mirrord.products.pycharm

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.components.service
import com.intellij.openapi.util.Key
import com.jetbrains.python.run.AbstractPythonRunConfiguration
import com.metalbear.mirrord.MirrordProjectService
import com.metalbear.mirrord.bifrost.MirrordEnvironments

/**
 * Set on a [GeneralCommandLine] after [startMirrord] has run for it, whether or not mirrord started.
 *
 * PyCharm's legacy launch path, which Attach to Process uses, passes the same command line to
 * [PythonEnvironmentProvider] and then to [PythonRunConfigurationExtension.patchCommandLine]. A
 * second start would fail the launch, because `MirrordExecManager` rejects the `MIRRORD_RESOLVED_CONFIG`
 * of the first start as left over from an earlier session. With mirrord disabled, the marker avoids
 * resolving the environment twice, which logs a second `resolved via` line.
 */
private val MIRRORD_HANDLED = Key.create<Boolean>("com.metalbear.mirrord.products.pycharm.mirrordHandled")

/**
 * Starts mirrord for [configuration], at most once per [cmdLine] (see [MIRRORD_HANDLED]), and
 * applies the environment that mirrord returns to [cmdLine].
 *
 * @return `true` only if mirrord started in this call.
 */
internal fun startMirrord(configuration: AbstractPythonRunConfiguration<*>, cmdLine: GeneralCommandLine): Boolean {
    if (cmdLine.getUserData(MIRRORD_HANDLED) == true) {
        return false
    }
    cmdLine.putUserData(MIRRORD_HANDLED, true)

    val service = configuration.project.service<MirrordProjectService>()

    val environment = MirrordEnvironments.forRunProfile(configuration.project, configuration)

    val currentEnv = cmdLine.environment

    val executionInfo = service.execManager.wrapper("pycharm", currentEnv, environment).start() ?: return false

    currentEnv.putAll(executionInfo.environment)

    executionInfo.envToUnset?.forEach { key -> currentEnv.remove(key) }

    return true
}
