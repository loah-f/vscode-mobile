package com.vscodemobile.installer.android

import com.vscodemobile.installer.core.RuntimeProbeExecution
import com.vscodemobile.installer.core.RuntimeProbeFailure
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Runs the packaged PRoot executable against a staged ARM64 rootfs.
 *
 * The caller must supply an executable path that is valid on the target
 * Android build (for example, a verified executable from the app's native
 * library packaging location). This class does not download or unpack PRoot.
 */
class ProotProbeRunner(
    private val maximumOutputCharacters: Int = 16 * 1024,
    private val maximumTimeoutMillis: Long = 30_000
) {
    init {
        require(maximumOutputCharacters > 0)
        require(maximumTimeoutMillis > 0)
    }

    fun run(
        prootExecutable: File,
        rootfsDirectory: File,
        timeoutMillis: Long = 10_000
    ): RuntimeProbeExecution {
        require(timeoutMillis in 1..maximumTimeoutMillis) {
            "Probe timeout exceeds the configured maximum"
        }

        val executable = prootExecutable.canonicalFile
        val rootfs = rootfsDirectory.canonicalFile
        if (!executable.isFile || !executable.canExecute()) {
            return RuntimeProbeExecution(
                launched = false,
                failure = RuntimeProbeFailure.PROCESS_LAUNCH_FAILED
            )
        }
        if (!rootfs.isDirectory || !File(rootfs, "bin/sh").isFile) {
            return RuntimeProbeExecution(
                launched = false,
                failure = RuntimeProbeFailure.ROOTFS_SHELL_MISSING
            )
        }

        // Arguments are passed directly to ProcessBuilder; no host shell parses them.
        val command = listOf(
            executable.absolutePath,
            "-0",
            "-r", rootfs.absolutePath,
            "-w", "/",
            "--",
            "/bin/sh",
            "-c",
            "test -x /bin/sh && printf '%s\\n' VSCODE_MOBILE_PROOT_OK"
        )

        val process = try {
            ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
        } catch (_: Exception) {
            return RuntimeProbeExecution(
                launched = false,
                failure = RuntimeProbeFailure.PROCESS_LAUNCH_FAILED
            )
        }

        val readerExecutor = Executors.newSingleThreadExecutor { task ->
            Thread(task, "proot-probe-output").apply { isDaemon = true }
        }
        val outputFuture = readerExecutor.submit(Callable {
            process.inputStream.bufferedReader().use { reader ->
                val output = StringBuilder()
                val buffer = CharArray(1024)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    val remaining = maximumOutputCharacters - output.length
                    if (remaining > 0) {
                        output.append(buffer, 0, minOf(count, remaining))
                    }
                    // Continue draining after the cap to avoid blocking the child.
                }
                output.toString()
            }
        })

        try {
            val finished = process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroy()
                if (!process.waitFor(250, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                }
                return RuntimeProbeExecution(
                    launched = true,
                    timedOut = true,
                    stdout = readOutputSafely(outputFuture)
                )
            }

            val output = readOutputSafely(outputFuture)
            return RuntimeProbeExecution(
                launched = true,
                exitCode = process.exitValue(),
                stdout = output
            )
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            process.destroyForcibly()
            return RuntimeProbeExecution(
                launched = true,
                timedOut = true,
                stdout = readOutputSafely(outputFuture)
            )
        } finally {
            readerExecutor.shutdownNow()
        }
    }

    private fun readOutputSafely(
        outputFuture: java.util.concurrent.Future<String>
    ): String = try {
        outputFuture.get(1, TimeUnit.SECONDS)
    } catch (_: TimeoutException) {
        ""
    } catch (_: Exception) {
        ""
    }
}
