package com.vscodemobile.installer.core

import java.net.URI

enum class InstallState {
    CHECKING,
    RESOLVING,
    DOWNLOADING,
    VERIFYING,
    EXTRACTING,
    CONFIGURING,
    BOOT_TEST,
    COMMITTING,
    COMPLETED,
    FAILED,
    CANCELLED
}

sealed interface InstallSource {
    data object Online : InstallSource

    data class OfflineBundle(val uri: URI) : InstallSource
}

data class OciPlatform(
    val os: String,
    val architecture: String,
    val variant: String? = null
) {
    fun isDebianArm64Target(): Boolean =
        os == "linux" && architecture == "arm64"
}

data class OciDescriptor(
    val mediaType: String,
    val digest: Sha256Digest,
    val sizeBytes: Long,
    val platform: OciPlatform? = null
) {
    init {
        require(mediaType.isNotBlank()) { "OCI media type must not be blank" }
        require(sizeBytes >= 0) { "OCI descriptor size cannot be negative" }
    }
}

data class OciManifest(
    val schemaVersion: Int,
    val config: OciDescriptor,
    val layers: List<OciDescriptor>
) {
    init {
        require(schemaVersion == 2) { "Only OCI/Docker schema version 2 is supported" }
        require(layers.isNotEmpty()) { "Rootfs image must contain at least one layer" }
    }
}

data class DebianInstallSpec(
    val id: String,
    val release: String,
    val codename: String,
    val platform: OciPlatform,
    val imageReference: String,
    val pinnedManifestDigest: Sha256Digest? = null
) {
    init {
        require(id.isNotBlank())
        require(release.isNotBlank())
        require(codename.isNotBlank())
        require(imageReference.startsWith("docker.io/library/debian:") ||
            imageReference.startsWith("docker.io/library/debian@")) {
            "The initial installer only accepts the official Debian image repository"
        }
        require(platform.isDebianArm64Target()) {
            "The initial installer target must be linux/arm64"
        }
    }
}

data class InstallProgress(
    val state: InstallState,
    val completedBytes: Long = 0,
    val totalBytes: Long? = null,
    val message: String
) {
    init {
        require(completedBytes >= 0)
        require(totalBytes == null || totalBytes >= 0)
        require(totalBytes == null || completedBytes <= totalBytes)
        require(message.isNotBlank())
    }

    val percentage: Int?
        get() = totalBytes
            ?.takeIf { it > 0 }
            ?.let { ((completedBytes * 100) / it).toInt().coerceIn(0, 100) }
}

data class InstallJournal(
    val installationId: String,
    val specId: String,
    val state: InstallState,
    val completedBlobDigests: Set<Sha256Digest>,
    val stagingDirectory: String,
    val updatedAtEpochMillis: Long
) {
    init {
        require(installationId.isNotBlank())
        require(specId.isNotBlank())
        require(stagingDirectory.isNotBlank())
        require(updatedAtEpochMillis >= 0)
    }
}

data class InstallResult(
    val success: Boolean,
    val activeRootfsPath: String? = null,
    val failureReason: String? = null
) {
    init {
        require(success == (activeRootfsPath != null))
        require(success || !failureReason.isNullOrBlank())
    }
}
