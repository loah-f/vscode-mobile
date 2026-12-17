package com.vscodemobile.runtime

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Development host for app-process PRoot and Android PTY capability checks.
 */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var details: TextView
    private lateinit var prootButton: Button
    private lateinit var ptyButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        status = TextView(this).apply {
            textSize = 18f
            text = buildStatus(prootSuccess = null, ptySuccess = null)
        }

        details = TextView(this).apply {
            textSize = 14f
            text = "PRoot: executa somente --version. PTY: verifica alocação e redimensionamento de um pseudo-terminal. Nenhum shell é iniciado."
            setPadding(0, 24, 0, 24)
        }

        prootButton = Button(this).apply {
            text = "Testar execução do PRoot"
            setOnClickListener { runProotProbe() }
        }

        ptyButton = Button(this).apply {
            text = "Testar suporte a PTY"
            setOnClickListener { runPtyProbe() }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
            addView(status, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(prootButton, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(ptyButton, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(details, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        setContentView(ScrollView(this).apply { addView(content) })
    }

    private fun buildStatus(prootSuccess: Boolean?, ptySuccess: Boolean?): String = buildString {
        appendLine("VSCode Mobile")
        appendLine("Runtime Manager · 0.3.0")
        appendLine()
        appendLine("Android host: initialized")
        appendLine("Runtime manager: core contract available")
        appendLine("PRoot app-process launch: " + when (prootSuccess) {
            true -> "SUCCESS"
            false -> "FAILED"
            null -> "NOT TESTED"
        })
        appendLine("PTY allocation: " + when (ptySuccess) {
            true -> "SUCCESS"
            false -> "FAILED"
            null -> "NOT TESTED"
        })
        appendLine("PTY interactive session: NOT IMPLEMENTED")
        appendLine("Code OSS workbench: NOT CONNECTED")
    }

    private fun runProotProbe() {
        prootButton.isEnabled = false
        prootButton.text = "Testando PRoot..."
        details.text = "Verificando o binário ARM64 e executando proot --version no processo do aplicativo."

        Thread {
            val result = ProotBinaryProbe.run(applicationContext)
            runOnUiThread {
                status.text = buildStatus(prootSuccess = result.success, ptySuccess = null)
                details.text = buildString {
                    appendLine(result.detail)
                    result.exitCode?.let { appendLine("Exit code: $it") }
                    if (result.output.isNotBlank()) {
                        appendLine()
                        appendLine("Saída:")
                        appendLine(result.output)
                    }
                }
                prootButton.isEnabled = true
                prootButton.text = "Testar execução do PRoot novamente"
            }
        }.start()
    }

    private fun runPtyProbe() {
        ptyButton.isEnabled = false
        ptyButton.text = "Testando PTY..."
        details.text = "Tentando alocar um PTY no processo Android e configurar suas dimensões."

        Thread {
            val result = PtyCapabilityProbe.run()
            runOnUiThread {
                status.text = buildStatus(prootSuccess = null, ptySuccess = result.success)
                details.text = result.output
                ptyButton.isEnabled = true
                ptyButton.text = "Testar suporte a PTY novamente"
            }
        }.start()
    }
}
