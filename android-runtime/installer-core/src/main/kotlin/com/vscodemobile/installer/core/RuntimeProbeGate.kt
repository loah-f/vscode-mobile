package com.vscodemobile.installer.core

/**
 * Final pre-install gate. Static compatibility is evaluated first; a runtime
 * probe is required before installation can be authorized.
 */
data class RuntimeProbeGateResult(
    val compatibility: CompatibilityReport,
    val runtimeProbe: RuntimeProbeResult?
) {
    val installationAllowed: Boolean
        get() = compatibility.status == CompatibilityStatus.READY_FOR_RUNTIME_PROBE &&
            runtimeProbe?.status == RuntimeProbeStatus.PASSED

    init {
        require(
            compatibility.status != CompatibilityStatus.BLOCKED ||
                runtimeProbe == null
        ) { "A blocked device must not run the PRoot probe." }
    }
}

class RuntimeProbeGate(
    private val compatibilityPolicy: CompatibilityPolicy = CompatibilityPolicy(),
    private val runtimeProbePolicy: RuntimeProbePolicy = RuntimeProbePolicy()
) {
    fun evaluate(
        device: AndroidDeviceInfo,
        requiredStorageBytes: Long,
        execution: RuntimeProbeExecution?,
        timeoutMillis: Long
    ): RuntimeProbeGateResult {
        val compatibility = compatibilityPolicy.evaluate(device, requiredStorageBytes)
        if (compatibility.status == CompatibilityStatus.BLOCKED) {
            return RuntimeProbeGateResult(compatibility, runtimeProbe = null)
        }

        // Missing execution is deliberately a closed gate, never an implicit pass.
        val probeResult = execution?.let {
            runtimeProbePolicy.evaluate(it, timeoutMillis)
        }
        return RuntimeProbeGateResult(compatibility, probeResult)
    }
}
