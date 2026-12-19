package com.vscodemobile.runtime

import java.io.File

enum class RuntimeState {
    STOPPED,
    STARTING,
    RUNNING,
    STOPPING,
    FAILED
}

data class RuntimeConfig(
    val prootExecutable: File,
    val rootfsDirectory: File,
    val workingDirectory: String = "/",
    val temporaryDirectory: File
)

interface RuntimeEvents {
    fun onOutput(bytes: ByteArray)
    fun onStateChanged(state: RuntimeState)
    fun onExit(exitCode: Int?, error: Throwable?)
}

interface RuntimeSession {
    fun writeInput(bytes: ByteArray)
    fun resize(columns: Int, rows: Int)
    fun stop()
}

fun interface RuntimeSessionFactory {
    fun start(config: RuntimeConfig, events: RuntimeEvents): RuntimeSession
}

/**
 * Owns exactly one interactive Linux session.
 *
 * All external callbacks are invoked outside the internal lock.
 * Each startup receives a generation ID so callbacks from older sessions
 * cannot modify the lifecycle of a newer session.
 */
class RuntimeManager(
    private val sessionFactory: RuntimeSessionFactory,
    private val events: RuntimeEvents
) {
    private val lock = Any()
    private val sessionOperationsLock = Any()

    @Volatile
    var state: RuntimeState = RuntimeState.STOPPED
        private set

    private var session: RuntimeSession? = null
    private var generation = 0L

    fun start(config: RuntimeConfig) {
        val currentGeneration = synchronized(lock) {
            check(state == RuntimeState.STOPPED || state == RuntimeState.FAILED) {
                "Runtime cannot start while state is $state"
            }

            generation++
            session = null
            state = RuntimeState.STARTING
            generation
        }

        events.onStateChanged(RuntimeState.STARTING)

        val backendEvents = object : RuntimeEvents {
            override fun onOutput(bytes: ByteArray) {
                val isCurrent = synchronized(lock) {
                    generation == currentGeneration &&
                        (state == RuntimeState.STARTING || state == RuntimeState.RUNNING)
                }

                if (isCurrent) {
                    events.onOutput(bytes.copyOf())
                }
            }

            override fun onStateChanged(state: RuntimeState) {
                // The manager owns lifecycle state.
            }

            override fun onExit(exitCode: Int?, error: Throwable?) {
                val nextState = synchronized(lock) {
                    if (generation != currentGeneration ||
                        (state != RuntimeState.STARTING &&
                         state != RuntimeState.RUNNING &&
                         state != RuntimeState.STOPPING)
                    ) {
                        null
                    } else {
                        session = null
                        if (error == null && exitCode == 0) {
                            RuntimeState.STOPPED
                        } else {
                            RuntimeState.FAILED
                        }.also { state = it }
                    }
                }

                if (nextState != null) {
                    events.onStateChanged(nextState)
                    events.onExit(exitCode, error)
                }
            }
        }

        val created = try {
            sessionFactory.start(config, backendEvents)
        } catch (error: Exception) {
            val nextState = synchronized(lock) {
                if (generation != currentGeneration ||
                    (state != RuntimeState.STARTING && state != RuntimeState.STOPPING)
                ) {
                    null
                } else {
                    session = null
                    if (state == RuntimeState.STOPPING) {
                        RuntimeState.STOPPED
                    } else {
                        RuntimeState.FAILED
                    }.also { state = it }
                }
            }

            if (nextState != null) {
                events.onStateChanged(nextState)
                events.onExit(null, error)
            }
            throw error
        }

        val accepted = synchronized(lock) {
            if (generation == currentGeneration && state == RuntimeState.STARTING) {
                session = created
                state = RuntimeState.RUNNING
                true
            } else {
                false
            }
        }

        if (accepted) {
            events.onStateChanged(RuntimeState.RUNNING)
        } else {
            try {
                created.stop()
                val changed = synchronized(lock) {
                    if (generation == currentGeneration &&
                        state == RuntimeState.STOPPING
                    ) {
                        state = RuntimeState.STOPPED
                        true
                    } else {
                        false
                    }
                }
                if (changed) {
                    events.onStateChanged(RuntimeState.STOPPED)
                }
            } catch (error: Exception) {
                val changed = synchronized(lock) {
                    if (generation == currentGeneration &&
                        state == RuntimeState.STOPPING
                    ) {
                        session = null
                        state = RuntimeState.FAILED
                        true
                    } else {
                        false
                    }
                }
                if (changed) {
                    events.onStateChanged(RuntimeState.FAILED)
                    events.onExit(null, error)
                }
            }
        }
    }

    fun writeInput(bytes: ByteArray) {
        synchronized(sessionOperationsLock) {
            val active = synchronized(lock) {
                check(state == RuntimeState.RUNNING) {
                    "Cannot write input while runtime state is $state"
                }
                checkNotNull(session) {
                    "Runtime session is not available"
                }
            }

            active.writeInput(bytes.copyOf())
        }
    }

    fun resize(columns: Int, rows: Int) {
        require(columns in 1..500) {
            "columns must be between 1 and 500"
        }
        require(rows in 1..300) {
            "rows must be between 1 and 300"
        }

        synchronized(sessionOperationsLock) {
            val active = synchronized(lock) {
                check(state == RuntimeState.RUNNING) {
                    "Cannot resize while runtime state is $state"
                }
                checkNotNull(session) {
                    "Runtime session is not available"
                }
            }

            active.resize(columns, rows)
        }
    }

    fun stop() {
        val result = synchronized(lock) {
            when (state) {
                RuntimeState.STOPPED,
                RuntimeState.STOPPING -> return

                RuntimeState.STARTING -> {
                    state = RuntimeState.STOPPING
                    RuntimeState.STOPPING to null
                }

                RuntimeState.RUNNING -> {
                    state = RuntimeState.STOPPING
                    RuntimeState.STOPPING to session.also { session = null }
                }

                RuntimeState.FAILED -> {
                    session = null
                    state = RuntimeState.STOPPED
                    RuntimeState.STOPPED to null
                }
            }
        }

        events.onStateChanged(result.first)

        val active = result.second ?: return

        try {
            synchronized(sessionOperationsLock) {
                active.stop()
            }
            val changed = synchronized(lock) {
                if (state == RuntimeState.STOPPING) {
                    state = RuntimeState.STOPPED
                    true
                } else {
                    false
                }
            }
            if (changed) {
                events.onStateChanged(RuntimeState.STOPPED)
            }
        } catch (error: Exception) {
            val changed = synchronized(lock) {
                if (state == RuntimeState.STOPPING) {
                    state = RuntimeState.FAILED
                    true
                } else {
                    false
                }
            }
            if (changed) {
                events.onStateChanged(RuntimeState.FAILED)
                events.onExit(null, error)
            }
        }
    }
}
