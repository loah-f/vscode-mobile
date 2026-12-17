package com.vscodemobile.runtime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeManagerTest {
    private class RecordingEvents : RuntimeEvents {
        val states = mutableListOf<RuntimeState>()
        var exitCode: Int? = null
        var error: Throwable? = null
        var output = byteArrayOf()

        override fun onOutput(bytes: ByteArray) {
            output = bytes
        }

        override fun onStateChanged(state: RuntimeState) {
            states += state
        }

        override fun onExit(exitCode: Int?, error: Throwable?) {
            this.exitCode = exitCode
            this.error = error
        }
    }

    private class FakeSession : RuntimeSession {
        var stopped = false
        var input = byteArrayOf()
        var size: Pair<Int, Int>? = null

        override fun writeInput(bytes: ByteArray) {
            input = bytes
        }

        override fun resize(columns: Int, rows: Int) {
            size = columns to rows
        }

        override fun stop() {
            stopped = true
        }
    }

    private fun config() = RuntimeConfig(
        prootExecutable = File("/app/lib/proot"),
        rootfsDirectory = File("/app/debian"),
        workingDirectory = "/",
        temporaryDirectory = File("/app/tmp")
    )

    @Test
    fun startsAndForwardsTerminalOperations() {
        val events = RecordingEvents()
        val session = FakeSession()
        val manager = RuntimeManager(
            RuntimeSessionFactory { _, _ -> session },
            events
        )

        manager.start(config())
        assertEquals(RuntimeState.RUNNING, manager.state)

        manager.writeInput("echo test\n".toByteArray())
        manager.resize(100, 30)

        assertEquals("echo test\n", session.input.toString(Charsets.UTF_8))
        assertEquals(100 to 30, session.size)

        manager.stop()
        assertTrue(session.stopped)
        assertEquals(RuntimeState.STOPPED, manager.state)
    }

    @Test
    fun rejectsInputWhenNoSessionIsRunning() {
        val manager = RuntimeManager(
            RuntimeSessionFactory { _, _ -> FakeSession() },
            RecordingEvents()
        )

        assertThrows(IllegalStateException::class.java) {
            manager.writeInput("ls\n".toByteArray())
        }
    }

    @Test
    fun rejectsInvalidTerminalDimensions() {
        val manager = RuntimeManager(
            RuntimeSessionFactory { _, _ -> FakeSession() },
            RecordingEvents()
        )

        assertThrows(IllegalArgumentException::class.java) {
            manager.resize(0, 24)
        }
    }

    @Test
    fun failedStartMovesManagerToFailed() {
        val events = RecordingEvents()
        val manager = RuntimeManager(
            RuntimeSessionFactory { _, _ -> error("launch denied") },
            events
        )

        assertThrows(IllegalStateException::class.java) {
            manager.start(config())
        }
        assertEquals(RuntimeState.FAILED, manager.state)
        assertEquals(RuntimeState.FAILED, events.states.last())
    }

    @Test
    fun processExitReturnsManagerToStopped() {
        val events = RecordingEvents()
        lateinit var backendEvents: RuntimeEvents
        val manager = RuntimeManager(
            RuntimeSessionFactory { _, callback ->
                backendEvents = callback
                FakeSession()
            },
            events
        )

        manager.start(config())
        backendEvents.onExit(0, null)

        assertEquals(RuntimeState.STOPPED, manager.state)
        assertEquals(0, events.exitCode)
        assertFalse(manager.state == RuntimeState.RUNNING)
    }
}
