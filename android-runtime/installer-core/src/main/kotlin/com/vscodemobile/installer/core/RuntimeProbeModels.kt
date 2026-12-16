package com.vscodemobile.installer.core

enum class RuntimeProbeStatus {
    PASSED,
    FAILED,
    TIMED_OUT,
    NOT_LAUNCHED
}

enum class RuntimeProbeFailure {
    PROCESS_LAUNCH_FAILED,
    TIMEOUT,
    NON_ZERO_EXIT,
    ROOTFS_SHELL_MISSING,
    OUTPUT_MISMATCH,
    UNKNOWN
}

/**
 * Sanitized facts returned by the platform adapter after attempting PRoot.
 * Do not store unbounded stdout/stderr in this model.
 */
data class RuntimeProbeExecution(
    val launched: Boolean,
    val timedOut: Boolean = false,
    val exitCode: Int? = null,
    val stdout: String = "",
    val failure: RuntimeProbeFailure? = null
) {
    init {
        require(!(launched && failure == RuntimeProbeFailure.PROCESS_LAUNCH_FAILED))
        require(!timedOut || launched)
        require(exitCode == null || launched)
        require(!timedOut || exitCode == null)
    }
}

data class RuntimeProbeResult(
    val status: RuntimeProbeStatus,
    val failure: RuntimeProbeFailure? = null,
    val exitCode: Int? = null
) {
    init {
        require((status == RuntimeProbeStatus.PASSED) == (failure == null))
        require(status != RuntimeProbeStatus.PASSED || exitCode == 0)
        require(status != RuntimeProbeStatus.TIMED_OUT ||
            failure == RuntimeProbeFailure.TIMEOUT)
    }
}
