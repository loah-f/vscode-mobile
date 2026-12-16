package com.loahf.vscodemobile.runtime

/**
 * Contract between the Android app and an embedded language runtime.
 *
 * The first implementation will execute JavaScript locally on Android.
 * This interface deliberately does not expose an unrestricted system shell.
 */
interface RuntimeEngine {
    suspend fun execute(
        source: String,
        fileName: String = "main.js",
        workingDirectory: String? = null,
    ): RuntimeResult
}

data class RuntimeResult(
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
)

