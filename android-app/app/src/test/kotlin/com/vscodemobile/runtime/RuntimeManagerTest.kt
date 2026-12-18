package com.vscodemobile.runtime

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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

    @Test
    fun stopWaitsForInFlightInput() {
        val inputEntered = CountDownLatch(1)
        val releaseInput = CountDownLatch(1)
        val stoppingState = CountDownLatch(1)
        val stopCalled = CountDownLatch(1)

        val session = object : RuntimeSession {
            override fun writeInput(bytes: ByteArray) {
                inputEntered.countDown()
                check(releaseInput.await(2, TimeUnit.SECONDS))
            }

            override fun resize(columns: Int, rows: Int) = Unit

            override fun stop() {
                stopCalled.countDown()
            }
        }

        val manager = RuntimeManager(
            RuntimeSessionFactory { _, _ -> session },
            object : RuntimeEvents {
                override fun onOutput(bytes: ByteArray) = Unit
                override fun onStateChanged(state: RuntimeState) {
                    if (state == RuntimeState.STOPPING) stoppingState.countDown()
                }
                override fun onExit(exitCode: Int?, error: Throwable?) = Unit
            }
        )

        manager.start(config())

        val writer = Thread { manager.writeInput(byteArrayOf(1)) }
        writer.start()
        assertTrue(inputEntered.await(2, TimeUnit.SECONDS))

        val stopper = Thread {
            manager.stop()
        }
        stopper.start()

        try {
            assertTrue(stoppingState.await(2, TimeUnit.SECONDS))
            assertFalse(stopCalled.await(200, TimeUnit.MILLISECONDS))
        } finally {
            releaseInput.countDown()
        }

        writer.join(2000)
        stopper.join(2000)

        assertFalse(writer.isAlive)
        assertFalse(stopper.isAlive)
        assertEquals(0L, stopCalled.count)
        assertEquals(RuntimeState.STOPPED, manager.state)
    }

}
