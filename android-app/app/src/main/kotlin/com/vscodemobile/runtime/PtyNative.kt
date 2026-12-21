package com.vscodemobile.runtime

/**
 * Low-level JNI adapter for an Android-owned PTY process.
 *
 * The native layer owns all descriptors and process state. This API remains
 * separate from RuntimeSession until physical-device lifecycle tests pass.
 */
internal object PtyNative {
    init {
        System.loadLibrary("vscode_pty_probe")
    }

    private external fun startNative(
        argv: Array<String>,
        environment: Array<String>,
        workingDirectory: String,
        columns: Int,
        rows: Int
    ): Long

    private external fun readNative(sessionId: Long, target: ByteArray): Int
    private external fun writeNative(sessionId: Long, source: ByteArray): Int
    private external fun resizeNative(sessionId: Long, columns: Int, rows: Int): Boolean
    private external fun signalNative(sessionId: Long, signal: Int): Boolean
    private external fun waitNative(sessionId: Long, timeoutMillis: Long): Int
    private external fun closeNative(sessionId: Long)

    @JvmInline
    value class SessionHandle internal constructor(val id: Long) {
        init {
            require(id > 0) { "Invalid native PTY session ID" }
        }
    }

    fun start(
        argv: List<String>,
        environment: Map<String, String>,
        workingDirectory: String,
        columns: Int = 80,
        rows: Int = 24
    ): SessionHandle {
        require(argv.isNotEmpty() && argv.first().startsWith("/")) {
            "argv[0] must be an absolute executable path"
        }
        require(argv.all { '\u0000' !in it }) { "Arguments must not contain NUL" }
        require(workingDirectory.startsWith("/") && '\u0000' !in workingDirectory) {
            "Working directory must be absolute and must not contain NUL"
        }
        require(columns in 1..500 && rows in 1..300) { "Invalid terminal dimensions" }
        val env = environment.map { (key, value) ->
            require(key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) && '\u0000' !in value) {
                "Invalid environment entry: $key"
            }
            "$key=$value"
        }.toTypedArray()
        val id = startNative(argv.toTypedArray(), env, workingDirectory, columns, rows)
        check(id > 0L) { "Native PTY launcher returned an invalid session ID" }
        return SessionHandle(id)
    }

    /**
     * Blocks until output, EOF, cancellation, or an error.
     * Returns 0 on PTY EOF, positive bytes read, or negative errno.
     * Closing the session cancels a blocked read.
     */
    fun read(handle: SessionHandle, buffer: ByteArray): Int =
        readNative(handle.id, buffer)

    /**
     * Performs one write. Positive values may be partial; callers must resume
     * at the returned offset. Negative values are errno results.
     */
    fun write(handle: SessionHandle, bytes: ByteArray): Int =
        writeNative(handle.id, bytes)

    fun resize(handle: SessionHandle, columns: Int, rows: Int) {
        require(resizeNative(handle.id, columns, rows)) { "Unable to resize PTY" }
    }

    fun signalProcessGroup(handle: SessionHandle, signal: Int): Boolean =
        signalNative(handle.id, signal)

    /** Exit code (or 128 + signal), -1 timeout, -2 wait failure, -3 invalid args. */
    fun waitFor(handle: SessionHandle, timeoutMillis: Long): Int =
        waitNative(handle.id, timeoutMillis)

    /** Idempotent: native close ignores an already-closed/unknown session ID. */
    fun close(handle: SessionHandle) = closeNative(handle.id)
}
