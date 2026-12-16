package com.vscodemobile.installer.core

enum class CompatibilityStatus { BLOCKED, READY_FOR_RUNTIME_PROBE }
enum class CompatibilitySeverity { BLOCKER, WARNING }
enum class CompatibilityIssueCode {
    ANDROID_VERSION_TOO_OLD, UNSUPPORTED_ABI, INSUFFICIENT_STORAGE
}

data class AndroidDeviceInfo(
    val sdkInt: Int,
    val supportedAbis: List<String>,
    val availableStorageBytes: Long
) {
    init {
        require(sdkInt > 0) { "Android SDK level must be positive" }
        require(supportedAbis.none(String::isBlank)) { "ABI names cannot be blank" }
        require(availableStorageBytes >= 0) { "Available storage cannot be negative" }
    }
}

data class CompatibilityIssue(
    val code: CompatibilityIssueCode,
    val severity: CompatibilitySeverity,
    val message: String
)

data class CompatibilityReport(
    val status: CompatibilityStatus,
    val issues: List<CompatibilityIssue>,
    val runtimeProbeRequired: Boolean = true
) {
    init {
        require(status != CompatibilityStatus.BLOCKED ||
            issues.any { it.severity == CompatibilitySeverity.BLOCKER })
        require(status != CompatibilityStatus.READY_FOR_RUNTIME_PROBE ||
            issues.none { it.severity == CompatibilitySeverity.BLOCKER })
    }
}
