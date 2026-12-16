package com.vscodemobile.installer.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RuntimeProbeGateTest {
    private val gate = RuntimeProbeGate()

    private val compatibleDevice = AndroidDeviceInfo(
        sdkInt = 35,
        supportedAbis = listOf("arm64-v8a"),
        availableStorageBytes = 8L * 1024 * 1024 * 1024
    )

    @Test
    fun blockedCompatibilitySkipsRuntimeProbe() {
        val result = gate.evaluate(
            device = compatibleDevice.copy(sdkInt = 28),
            requiredStorageBytes = 1,
            execution = RuntimeProbeExecution(
                launched = true,
                exitCode = 0,
                stdout = "VSCODE_MOBILE_PROOT_OK"
            ),
            timeoutMillis = 10_000
        )

        assertFalse(result.installationAllowed)
        assertNull(result.runtimeProbe)
    }

    @Test
    fun missingRuntimeExecutionKeepsGateClosed() {
        val result = gate.evaluate(
            device = compatibleDevice,
            requiredStorageBytes = 1,
            execution = null,
            timeoutMillis = 10_000
        )

        assertFalse(result.installationAllowed)
        assertNull(result.runtimeProbe)
    }

    @Test
    fun installationRequiresSuccessfulRuntimeProbe() {
        val passed = gate.evaluate(
            device = compatibleDevice,
            requiredStorageBytes = 1,
            execution = RuntimeProbeExecution(
                launched = true,
                exitCode = 0,
                stdout = "VSCODE_MOBILE_PROOT_OK"
            ),
            timeoutMillis = 10_000
        )
        val failed = gate.evaluate(
            device = compatibleDevice,
            requiredStorageBytes = 1,
            execution = RuntimeProbeExecution(
                launched = true,
                exitCode = 1,
                stdout = ""
            ),
            timeoutMillis = 10_000
        )

        assertTrue(passed.installationAllowed)
        assertFalse(failed.installationAllowed)
    }
}
