package com.vscodemobile.installer.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RuntimeProbePolicyTest {
    private val policy = RuntimeProbePolicy()
    private val timeout = 10_000L

    @Test
    fun acceptsSuccessfulShellMarkerAndZeroExitCode() {
        val result = policy.evaluate(
            RuntimeProbeExecution(
                launched = true,
                exitCode = 0,
                stdout = "VSCODE_MOBILE_PROOT_OK\n"
            ),
            timeout
        )
        assertEquals(RuntimeProbeStatus.PASSED, result.status)
        assertEquals(null, result.failure)
    }

    @Test
    fun rejectsNonZeroExitCode() {
        val result = policy.evaluate(
            RuntimeProbeExecution(launched = true, exitCode = 127),
            timeout
        )
        assertEquals(RuntimeProbeStatus.FAILED, result.status)
        assertEquals(RuntimeProbeFailure.NON_ZERO_EXIT, result.failure)
    }

    @Test
    fun reportsTimeoutSeparately() {
        val result = policy.evaluate(
            RuntimeProbeExecution(launched = true, timedOut = true),
            timeout
        )
        assertEquals(RuntimeProbeStatus.TIMED_OUT, result.status)
        assertEquals(RuntimeProbeFailure.TIMEOUT, result.failure)
    }

    @Test
    fun reportsLaunchFailure() {
        val result = policy.evaluate(
            RuntimeProbeExecution(
                launched = false,
                failure = RuntimeProbeFailure.PROCESS_LAUNCH_FAILED
            ),
            timeout
        )
        assertEquals(RuntimeProbeStatus.NOT_LAUNCHED, result.status)
    }

    @Test
    fun rejectsMissingShellMarkerEvenWhenExitCodeIsZero() {
        val result = policy.evaluate(
            RuntimeProbeExecution(launched = true, exitCode = 0, stdout = "hello"),
            timeout
        )
        assertEquals(RuntimeProbeFailure.OUTPUT_MISMATCH, result.failure)
    }

    @Test
    fun rejectsUnboundedTimeoutConfiguration() {
        assertFailsWith<IllegalArgumentException> {
            policy.evaluate(
                RuntimeProbeExecution(launched = true, exitCode = 0),
                60_000
            )
        }
    }
}
