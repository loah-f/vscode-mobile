package com.vscodemobile.runtime

/**
 * Runtime lifecycle states exposed to the Android host and, later, the
 * Code OSS terminal bridge.
 */
enum class RuntimeState {
    STOPPED,
    STARTING,
    RUNNING,
    STOPPING,
    FAILED
}

/**
 * Paths are kept as File values at the Android boundary. The concrete PRoot
 * launcher must validate canonical paths, executable permissions and rootfs
 * contents immediately before starting a process.
 */
data class RuntimeConfig(
    val prootExecutable: java.io.File,
    val rootfsDirectory: java.io.File,
    val workingDirectory: String = "/",
    val temporaryDirectory: java.io.File
)

interface RuntimeEvents {
    fun onOutput(bytes: ByteArray)
    fun onStateChanged(state: RuntimeState)
    fun onExit(exitCode: Int?, error: Throwable?)
}

/**
 * A live terminal session. Implementations must provide a real PTY; a pair of
 * ordinary pipes is not an acceptable implementation for the interactive
 * Bash terminal milestone.
 */
interface RuntimeSession {
    fun writeInput(bytes: ByteArray)
    fun resize(columns: Int, rows: Int)
    fun stop()
}

fun interface RuntimeSessionFactory {
    /**
     * Starts the child process and returns a session handle. The factory owns
     * PTY allocation and must report process completion through [events].
     */
    fun start(config: RuntimeConfig, events: RuntimeEvents): RuntimeSession
}

/**
 * Owns exactly one interactive Linux session.
 *
 * This class deliberately contains no fake process backend. A production
 * RuntimeSessionFactory will be supplied only after the Android PTY adapter
 * and app-process PRoot execution have passed device tests.
 *
 * Call start/stop from a background executor; a concrete PTY launch can block
 * while Android creates the child process.
 */
class RuntimeManager(
    private val sessionFactory: RuntimeSessionFactory,
    private val events: RuntimeEvents
) {
    private val lock = Any()

    @Volatile
    var state: RuntimeState = RuntimeState.STOPPED
        private set

    private var session: RuntimeSession? = null

    fun start(config: RuntimeConfig) {
        synchronized(lock) {
            check(state == RuntimeState.STOPPED || state == RuntimeState.FAILED) {
                "Runtime cannot start while state is $state"
            }
            session = null
            updateStateLocked(RuntimeState.STARTING)
        }

        val created = try {
            sessionFactory.start(config, object : RuntimeEvents {
                override fun onOutput(bytes: ByteArray) {
                    events.onOutput(bytes.copyOf())
                }

                override fun onStateChanged(state: RuntimeState) {
                    // The manager is the source of truth for lifecycle state.
                    // Backends may report diagnostics, but cannot override it.
                }

                override fun onExit(exitCode: Int?, error: Throwable?) {
                    synchronized(lock) {
                        session = null
                        updateStateLocked(
                            if (error == null && exitCode == 0) {
                                RuntimeState.STOPPED
                            } else {
                                RuntimeState.FAILED
                            }
                        )
                    }
                    events.onExit(exitCode, error)
                }
            })
        } catch (error: Throwable) {
            synchronized(lock) {
                session = null
                updateStateLocked(RuntimeState.FAILED)
            }
            events.onExit(null, error)
            throw error
        }

        val shouldStop = synchronized(lock) {
            if (state == RuntimeState.STARTING) {
                session = created
                updateStateLocked(RuntimeState.RUNNING)
                false
            } else {
                // The child exited during startup; do not resurrect its session.
                true
            }
        }

        if (shouldStop) {
            created.stop()
            synchronized(lock) {
                if (state == RuntimeState.STOPPING) {
                    updateStateLocked(RuntimeState.STOPPED)
                }
            }
        }
    }

    fun writeInput(bytes: ByteArray) {
        val active = synchronized(lock) {
            check(state == RuntimeState.RUNNING) {
                "Cannot write input while runtime state is $state"
            }
            checkNotNull(session) { "Runtime session is not available" }
        }
        active.writeInput(bytes.copyOf())
    }

    fun resize(columns: Int, rows: Int) {
        require(columns in 1..500) { "columns must be between 1 and 500" }
        require(rows in 1..300) { "rows must be between 1 and 300" }

        val active = synchronized(lock) {
            check(state == RuntimeState.RUNNING) {
                "Cannot resize while runtime state is $state"
            }
            checkNotNull(session) { "Runtime session is not available" }
        }
        active.resize(columns, rows)
    }

    fun stop() {
        val active = synchronized(lock) {
            when (state) {
                RuntimeState.STOPPED -> return
                RuntimeState.STOPPING -> return
                RuntimeState.STARTING -> {
                    updateStateLocked(RuntimeState.STOPPING)
                    null
                }
                RuntimeState.RUNNING -> {
                    updateStateLocked(RuntimeState.STOPPING)
                    session.also { session = null }
                }
                RuntimeState.FAILED -> {
                    session = null
                    updateStateLocked(RuntimeState.STOPPED)
                    null
                }
            }
        }

        try {
            active?.stop()
        } finally {
            synchronized(lock) {
                if (state == RuntimeState.STOPPING) {
                    updateStateLocked(RuntimeState.STOPPED)
                }
            }
        }
    }

    private fun updateStateLocked(next: RuntimeState) {
        state = next
        events.onStateChanged(next)
    }
}
