package com.vscodemobile.runtime

/**
 * Low-level JNI adapter for a child process attached to an Android-owned PTY.
 *
 * This API is intentionally separate from RuntimeSession until physical-device
 * tests cover interactive I/O, signals, resize and descendant cleanup.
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

    private external fun readNative(masterFd: Int, target: ByteArray): Int
    private external fun writeNative(masterFd: Int, source: ByteArray): Int
    private external fun resizeNative(masterFd: Int, columns: Int, rows: Int): Boolean
    private external fun signalNative(processId: Int, signal: Int): Boolean
    private external fun waitNative(processId: Int, timeoutMillis: Long): Int
    private external fun closeNative(masterFd: Int)

    data class ProcessHandle internal constructor(val processId: Int, val masterFd: Int)

    fun start(
        argv: List<String>,
        environment: Map<String, String>,
        workingDirectory: String,
        columns: Int = 80,
        rows: Int = 24
    ): ProcessHandle {
        require(argv.isNotEmpty() && argv.first().startsWith("/")) {
            "argv[0] must be an absolute executable path"
        }
        require(argv.all { '\\u0000' !in it }) { "Arguments must not contain NUL" }
        require(workingDirectory.startsWith("/") && '\\u0000' !in workingDirectory) {
            "Working directory must be absolute and must not contain NUL"
        }
        require(columns in 1..500 && rows in 1..300) { "Invalid terminal dimensions" }
        val env = environment.map { (key, value) ->
            require(key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) && '\u0000' !in value) {
                "Invalid environment entry: $key"
            }
            "$key=$value"
        }.toTypedArray()
        val packed = startNative(argv.toTypedArray(), env, workingDirectory, columns, rows)
        check(packed != 0L) { "Native PTY launcher returned an invalid handle" }
        return ProcessHandle((packed ushr 32).toInt(), packed.toInt())
    }

    /**
     * Reads up to buffer.size bytes. Returns 0 on PTY EOF, a positive byte
     * count on success, or a negative errno value on native failure.
     * EINTR is retried natively.
     */
    fun read(handle: ProcessHandle, buffer: ByteArray): Int =
        readNative(handle.masterFd, buffer)

    /**
     * Writes once and returns the number of bytes accepted. A positive result
     * may be smaller than bytes.size; callers must continue from that offset.
     * Returns a negative errno value on native failure.
     */
    fun write(handle: ProcessHandle, bytes: ByteArray): Int =
        writeNative(handle.masterFd, bytes)

    fun resize(handle: ProcessHandle, columns: Int, rows: Int) {
        require(resizeNative(handle.masterFd, columns, rows)) { "Unable to resize PTY" }
    }

    fun signalProcessGroup(handle: ProcessHandle, signal: Int): Boolean =
        signalNative(handle.processId, signal)

    /**
     * Returns the exit code (or 128 + signal), -1 on timeout,
     * -2 on wait/clock failure, or -3 for invalid arguments.
     */
    fun waitFor(handle: ProcessHandle, timeoutMillis: Long): Int =
        waitNative(handle.processId, timeoutMillis)

    fun close(handle: ProcessHandle) = closeNative(handle.masterFd)
}
