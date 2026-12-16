package com.vscodemobile.installer.core

/**
 * Pure preflight policy. Passing it is not proof that PRoot can run:
 * a device-side runtime probe is always required before installation.
 */
class CompatibilityPolicy(
    private val minimumSdkInt: Int = 29,
    private val requiredAbis: Set<String> = setOf("arm64-v8a", "aarch64")
) {
    init {
        require(minimumSdkInt > 0)
        require(requiredAbis.isNotEmpty() && requiredAbis.none(String::isBlank))
    }

    fun evaluate(
        device: AndroidDeviceInfo,
        requiredStorageBytes: Long
    ): CompatibilityReport {
        require(requiredStorageBytes >= 0) {
            "Required storage cannot be negative"
        }

        val issues = buildList {
            if (device.sdkInt < minimumSdkInt) {
                add(CompatibilityIssue(
                    CompatibilityIssueCode.ANDROID_VERSION_TOO_OLD,
                    CompatibilitySeverity.BLOCKER,
                    "Android API " + device.sdkInt +
                        " is below the required API " + minimumSdkInt + "."
                ))
            }
            if (device.supportedAbis.none { it in requiredAbis }) {
                add(CompatibilityIssue(
                    CompatibilityIssueCode.UNSUPPORTED_ABI,
                    CompatibilitySeverity.BLOCKER,
                    "No supported 64-bit ARM ABI was detected."
                ))
            }
            if (device.availableStorageBytes < requiredStorageBytes) {
                add(CompatibilityIssue(
                    CompatibilityIssueCode.INSUFFICIENT_STORAGE,
                    CompatibilitySeverity.BLOCKER,
                    "Available storage is below the estimated installation requirement."
                ))
            }
        }

        val blocked = issues.any { it.severity == CompatibilitySeverity.BLOCKER }
        return CompatibilityReport(
            status = if (blocked) CompatibilityStatus.BLOCKED
                else CompatibilityStatus.READY_FOR_RUNTIME_PROBE,
            issues = issues
        )
    }
}
