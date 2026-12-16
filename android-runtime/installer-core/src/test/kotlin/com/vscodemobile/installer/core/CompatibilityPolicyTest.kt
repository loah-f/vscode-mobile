package com.vscodemobile.installer.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CompatibilityPolicyTest {
    private val policy = CompatibilityPolicy()

    @Test
    fun supportedDevicePassesStaticChecksButStillRequiresRuntimeProbe() {
        val report = policy.evaluate(
            AndroidDeviceInfo(35, listOf("arm64-v8a", "armeabi-v7a"), 8L * 1024 * 1024 * 1024),
            requiredStorageBytes = 4L * 1024 * 1024 * 1024
        )
        assertEquals(CompatibilityStatus.READY_FOR_RUNTIME_PROBE, report.status)
        assertTrue(report.issues.isEmpty())
        assertTrue(report.runtimeProbeRequired)
    }

    @Test
    fun blocksAndroidVersionsBelowApi29() {
        val report = policy.evaluate(AndroidDeviceInfo(28, listOf("arm64-v8a"), 10_000), 1_000)
        assertEquals(CompatibilityStatus.BLOCKED, report.status)
        assertTrue(report.issues.any { it.code == CompatibilityIssueCode.ANDROID_VERSION_TOO_OLD })
    }

    @Test
    fun blocksDevicesWithoutArm64Abi() {
        val report = policy.evaluate(AndroidDeviceInfo(35, listOf("armeabi-v7a"), 10_000), 1_000)
        assertEquals(CompatibilityStatus.BLOCKED, report.status)
        assertTrue(report.issues.any { it.code == CompatibilityIssueCode.UNSUPPORTED_ABI })
    }

    @Test
    fun blocksInsufficientStorage() {
        val report = policy.evaluate(AndroidDeviceInfo(35, listOf("arm64-v8a"), 999), 1_000)
        assertEquals(CompatibilityStatus.BLOCKED, report.status)
        assertTrue(report.issues.any { it.code == CompatibilityIssueCode.INSUFFICIENT_STORAGE })
    }

    @Test
    fun reportsAllStaticBlockersTogether() {
        val report = policy.evaluate(AndroidDeviceInfo(28, listOf("x86"), 0), 1)
        assertEquals(3, report.issues.size)
        assertEquals(CompatibilityStatus.BLOCKED, report.status)
    }
}
