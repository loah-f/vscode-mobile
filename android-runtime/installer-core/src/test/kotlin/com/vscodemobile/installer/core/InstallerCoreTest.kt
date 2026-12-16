package com.vscodemobile.installer.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class InstallerCoreTest {

    @Test
    fun sha256DigestParsesAndVerifiesContent() {
        val content = "debian-rootfs".encodeToByteArray()
        val digest = Sha256Digest.from(content)

        assertTrue(digest.matches(content))
        assertFalse(digest.matches("different".encodeToByteArray()))
        assertEquals(digest, Sha256Digest.parse(digest.toString()))
    }

    @Test
    fun sha256DigestRejectsMalformedValues() {
        assertFailsWith<IllegalArgumentException> {
            Sha256Digest.parse("sha256:1234")
        }
        assertFailsWith<IllegalArgumentException> {
            Sha256Digest.parse("sha256:" + "G".repeat(64))
        }
    }

    @Test
    fun installationFollowsTheExpectedHappyPath() {
        val machine = InstallStateMachine()

        listOf(
            InstallState.RESOLVING,
            InstallState.DOWNLOADING,
            InstallState.VERIFYING,
            InstallState.EXTRACTING,
            InstallState.CONFIGURING,
            InstallState.BOOT_TEST,
            InstallState.COMMITTING,
            InstallState.COMPLETED
        ).forEach(machine::transitionTo)

        assertEquals(InstallState.COMPLETED, machine.state)
    }

    @Test
    fun offlineInstallCanSkipDownloading() {
        val machine = InstallStateMachine()
        machine.transitionTo(InstallState.RESOLVING)
        machine.transitionTo(InstallState.VERIFYING)

        assertEquals(InstallState.VERIFYING, machine.state)
    }

    @Test
    fun invalidTransitionsAreRejected() {
        val machine = InstallStateMachine()

        assertFailsWith<IllegalArgumentException> {
            machine.transitionTo(InstallState.EXTRACTING)
        }
    }

    @Test
    fun cancellationIsNotAllowedAfterCommitBegins() {
        val machine = InstallStateMachine()
        machine.transitionTo(InstallState.RESOLVING)
        machine.transitionTo(InstallState.VERIFYING)
        machine.transitionTo(InstallState.EXTRACTING)
        machine.transitionTo(InstallState.CONFIGURING)
        machine.transitionTo(InstallState.BOOT_TEST)
        machine.transitionTo(InstallState.COMMITTING)

        assertFailsWith<IllegalArgumentException> {
            machine.cancel()
        }
    }
}
