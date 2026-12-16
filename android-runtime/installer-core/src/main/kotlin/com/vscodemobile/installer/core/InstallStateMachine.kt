package com.vscodemobile.installer.core

/**
 * Pure state-transition rules for one installation attempt.
 *
 * Persistence, coroutine scheduling and Android lifecycle handling belong in
 * adapters outside this class.
 */
class InstallStateMachine(initialState: InstallState = InstallState.CHECKING) {

    var state: InstallState = initialState
        private set

    fun transitionTo(next: InstallState) {
        require(next in allowedTransitions[state].orEmpty()) {
            "Invalid installer transition: $state -> $next"
        }
        state = next
    }

    fun fail() = transitionTo(InstallState.FAILED)

    fun cancel() = transitionTo(InstallState.CANCELLED)

    companion object {
        private val allowedTransitions = mapOf(
            InstallState.CHECKING to setOf(
                InstallState.RESOLVING,
                InstallState.FAILED,
                InstallState.CANCELLED
            ),
            InstallState.RESOLVING to setOf(
                InstallState.DOWNLOADING,
                InstallState.VERIFYING,
                InstallState.FAILED,
                InstallState.CANCELLED
            ),
            InstallState.DOWNLOADING to setOf(
                InstallState.VERIFYING,
                InstallState.FAILED,
                InstallState.CANCELLED
            ),
            InstallState.VERIFYING to setOf(
                InstallState.EXTRACTING,
                InstallState.FAILED,
                InstallState.CANCELLED
            ),
            InstallState.EXTRACTING to setOf(
                InstallState.CONFIGURING,
                InstallState.FAILED,
                InstallState.CANCELLED
            ),
            InstallState.CONFIGURING to setOf(
                InstallState.BOOT_TEST,
                InstallState.FAILED,
                InstallState.CANCELLED
            ),
            InstallState.BOOT_TEST to setOf(
                InstallState.COMMITTING,
                InstallState.FAILED,
                InstallState.CANCELLED
            ),
            InstallState.COMMITTING to setOf(
                InstallState.COMPLETED,
                InstallState.FAILED
            ),
            InstallState.COMPLETED to emptySet(),
            InstallState.FAILED to emptySet(),
            InstallState.CANCELLED to emptySet()
        )
    }
}
