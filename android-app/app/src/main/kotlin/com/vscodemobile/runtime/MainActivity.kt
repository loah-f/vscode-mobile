package com.vscodemobile.runtime

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Development host used to validate the Android app boundary before the
 * Code OSS workbench and the real PTY-backed terminal are connected.
 */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var details: TextView
    private lateinit var probeButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        status = TextView(this).apply {
            textSize = 18f
            text = buildString {
                appendLine("VSCode Mobile")
                appendLine("Runtime Manager · 0.2.0")
                appendLine()
                appendLine("Android host: initialized")
                appendLine("Runtime manager: core contract available")
                appendLine("PRoot app-process launch: NOT TESTED")
                appendLine("PTY terminal: NOT IMPLEMENTED")
                appendLine("Code OSS workbench: NOT CONNECTED")
            }
        }

        details = TextView(this).apply {
            textSize = 14f
            text = "O teste executa proot --version. Nenhum rootfs será instalado ou alterado."
            setPadding(0, 24, 0, 24)
        }

        probeButton = Button(this).apply {
            text = "Testar execução do PRoot"
            setOnClickListener { runProotProbe() }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
            addView(status, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(probeButton, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(details, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        setContentView(ScrollView(this).apply { addView(content) })
    }

    private fun runProotProbe() {
        probeButton.isEnabled = false
        probeButton.text = "Testando PRoot..."
        details.text = "Verificando binário ARM64 e tentando executá-lo no processo do aplicativo."

        Thread {
            val result = ProotBinaryProbe.run(applicationContext)
            runOnUiThread {
                status.text = buildString {
                    appendLine("VSCode Mobile")
                    appendLine("Runtime Manager · 0.2.0")
                    appendLine()
                    appendLine("Android host: initialized")
                    appendLine("Runtime manager: core contract available")
                    appendLine(
                        "PRoot app-process launch: " +
                            if (result.success) "SUCCESS" else "FAILED"
                    )
                    appendLine("PTY terminal: NOT IMPLEMENTED")
                    appendLine("Code OSS workbench: NOT CONNECTED")
                }
                details.text = buildString {
                    appendLine(result.detail)
                    result.exitCode?.let { appendLine("Exit code: $it") }
                    if (result.output.isNotBlank()) {
                        appendLine()
                        appendLine("Saída:")
                        appendLine(result.output)
                    }
                }
                probeButton.isEnabled = true
                probeButton.text = "Testar execução do PRoot novamente"
            }
        }.start()
    }
}
