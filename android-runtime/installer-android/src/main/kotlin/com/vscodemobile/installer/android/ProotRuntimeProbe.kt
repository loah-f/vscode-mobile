package com.vscodemobile.installer.android

import com.vscodemobile.installer.core.RuntimeProbePolicy
import com.vscodemobile.installer.core.RuntimeProbeResult
import java.io.File

/**
 * Thin adapter joining process execution to the platform-neutral probe policy.
 * This class does not authorize installation by itself; callers must also run
 * the static compatibility gate and require RuntimeProbeStatus.PASSED.
 */
class ProotRuntimeProbe(
    private val runner: ProotProbeRunner = ProotProbeRunner(),
    private val policy: RuntimeProbePolicy = RuntimeProbePolicy()
) {
    fun evaluate(
        prootExecutable: File,
        rootfsDirectory: File,
        timeoutMillis: Long = 10_000
    ): RuntimeProbeResult {
        val execution = runner.run(
            prootExecutable = prootExecutable,
            rootfsDirectory = rootfsDirectory,
            timeoutMillis = timeoutMillis
        )
        return policy.evaluate(execution, timeoutMillis)
    }
}
