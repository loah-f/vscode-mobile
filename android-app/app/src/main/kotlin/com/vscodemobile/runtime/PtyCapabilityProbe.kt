package com.vscodemobile.runtime

/**
 * Checks whether the Android app process can allocate and configure a real
 * Unix pseudo-terminal. This is only a capability probe: it does not launch
 * PRoot, Debian, Bash, or a child process.
 */
object PtyCapabilityProbe {
    init {
        System.loadLibrary("vscode_pty_probe")
    }

    private external fun runNative(): String

    fun run(): PtyCapabilityResult {
        return try {
            val output = runNative()
            PtyCapabilityResult(
                success = output.startsWith("PTY allocation SUCCESS"),
                output = output
            )
        } catch (error: UnsatisfiedLinkError) {
            PtyCapabilityResult(
                success = false,
                output = "PTY native library unavailable: ${error.message ?: "unknown linker error"}"
            )
        } catch (error: Exception) {
            PtyCapabilityResult(
                success = false,
                output = "PTY probe failed: ${error.javaClass.simpleName}: ${error.message ?: "no details"}"
            )
        }
    }
}

data class PtyCapabilityResult(
    val success: Boolean,
    val output: String
)
