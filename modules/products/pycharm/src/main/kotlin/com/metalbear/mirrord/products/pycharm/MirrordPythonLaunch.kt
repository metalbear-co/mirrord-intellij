package com.metalbear.mirrord.products.pycharm

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.components.service
import com.jetbrains.python.run.AbstractPythonRunConfiguration
import com.metalbear.mirrord.MirrordProjectService
import com.metalbear.mirrord.bifrost.MirrordEnvironments

/**
 * Starts mirrord for [configuration] and applies the environment that mirrord returns to [cmdLine]:
 * sets the variables that load the layer, and removes the variables that the mirrord config unsets.
 *
 * @return `true` if mirrord started, `false` if it is disabled, which leaves [cmdLine] unchanged.
 */
internal fun startMirrord(configuration: AbstractPythonRunConfiguration<*>, cmdLine: GeneralCommandLine): Boolean {
    val service = configuration.project.service<MirrordProjectService>()

    val environment = MirrordEnvironments.forRunProfile(configuration.project, configuration)

    val currentEnv = cmdLine.environment

    val executionInfo = service.execManager.wrapper("pycharm", currentEnv, environment).start() ?: return false

    currentEnv.putAll(executionInfo.environment)

    executionInfo.envToUnset?.forEach { key -> currentEnv.remove(key) }

    return true
}
