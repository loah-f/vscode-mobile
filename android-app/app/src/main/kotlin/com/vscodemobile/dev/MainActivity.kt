package com.vscodemobile.dev

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Developer-only diagnostic host. Native probes are diagnostic only and
 * never authorize Debian installation.
 */
class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var output: TextView
    private lateinit var runButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val header = TextView(this).apply {
            textSize = 18f
            text = buildString {
                appendLine("VSCode Mobile")
                appendLine("Diagnostic host · 0.2.0")
                appendLine()
                appendLine("Android API: ${Build.VERSION.SDK_INT}")
                appendLine("Android release: ${Build.VERSION.RELEASE}")
                appendLine("Supported ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
                appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("Kernel: ${System.getProperty("os.version") ?: "unknown"}")
                appendLine()
                appendLine("Debian runtime: NOT INSTALLED")
                appendLine("Probe results are diagnostic only.")
            }
        }
        output = TextView(this).apply {
            textSize = 14f
            text = "Native ptrace probes: NOT RUN"
        }
        runButton = Button(this).apply {
            text = "Run native diagnostics"
            setOnClickListener { runDiagnostics() }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
            setPadding(32, 40, 32, 32)
            addView(header)
            addView(runButton)
            addView(output)
        }
        setContentView(ScrollView(this).apply { addView(content) })
    }

    private fun runDiagnostics() {
        runButton.isEnabled = false
        output.text = "Running native diagnostics…"
        executor.execute {
            val results = listOf(
                "ptrace_probe" to true,
                "process_tree_probe" to true,
                "clone_thread_probe" to true,
                "seccomp_probe" to false
            ).map { (name, required) -> runProbe(name, required) }
            runOnUiThread {
                output.text = results.joinToString("\n\n")
                runButton.isEnabled = true
            }
        }
    }

    private fun runProbe(name: String, required: Boolean): String {
        val executable = File(applicationInfo.nativeLibraryDir, "lib$name.so")
        if (!executable.isFile || !executable.canExecute()) {
            return "$name: NOT LAUNCHED (binary missing or not executable)"
        }

        return try {
            val process = ProcessBuilder(executable.absolutePath)
                .redirectErrorStream(true)
                .start()
            val completed = process.waitFor(9, TimeUnit.SECONDS)
            if (!completed) {
                process.destroyForcibly()
                return "$name: TIMED OUT"
            }
            val text = process.inputStream.bufferedReader().use { it.readText() }
                .take(12_000)
            val exit = process.exitValue()
            // Exit code zero is the authoritative completion signal for each
            // probe; stages use different names for their final success record.
            val passed = exit == 0 && text.contains("\"status\":\"pass\"")
            val status = when {
                passed -> "PASS"
                !required && text.contains("\"status\":\"unsupported\"") ->
                    "UNSUPPORTED (optional)"
                else -> "FAIL (exit=$exit)"
            }
            "$name: $status\n$text"
        } catch (error: Exception) {
            "$name: LAUNCH ERROR (${error.javaClass.simpleName})"
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
