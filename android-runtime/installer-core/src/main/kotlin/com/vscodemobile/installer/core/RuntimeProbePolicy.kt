package com.vscodemobile.installer.core

/**
 * Evaluates the result of a real device-side PRoot invocation.
 * Process creation, timeout enforcement and output-size limits belong to the
 * Android/native adapter, not this platform-neutral policy.
 */
class RuntimeProbePolicy(
    private val expectedOutput: String = "VSCODE_MOBILE_PROOT_OK",
    private val maximumTimeoutMillis: Long = 30_000
) {
    init {
        require(expectedOutput.isNotBlank())
        require(maximumTimeoutMillis > 0)
    }

    fun evaluate(
        execution: RuntimeProbeExecution,
        timeoutMillis: Long
    ): RuntimeProbeResult {
        require(timeoutMillis in 1..maximumTimeoutMillis) {
            "Probe timeout must be between 1 and $maximumTimeoutMillis ms"
        }

        if (!execution.launched) {
            return RuntimeProbeResult(
                RuntimeProbeStatus.NOT_LAUNCHED,
                execution.failure ?: RuntimeProbeFailure.PROCESS_LAUNCH_FAILED
            )
        }

        if (execution.timedOut) {
            return RuntimeProbeResult(
                RuntimeProbeStatus.TIMED_OUT,
                RuntimeProbeFailure.TIMEOUT
            )
        }

        if (execution.exitCode != 0) {
            return RuntimeProbeResult(
                RuntimeProbeStatus.FAILED,
                RuntimeProbeFailure.NON_ZERO_EXIT,
                execution.exitCode
            )
        }

        if (execution.stdout.lineSequence().none { it.trim() == expectedOutput }) {
            return RuntimeProbeResult(
                RuntimeProbeStatus.FAILED,
                RuntimeProbeFailure.OUTPUT_MISMATCH,
                execution.exitCode
            )
        }

        return RuntimeProbeResult(
            RuntimeProbeStatus.PASSED,
            exitCode = execution.exitCode
        )
    }
}
