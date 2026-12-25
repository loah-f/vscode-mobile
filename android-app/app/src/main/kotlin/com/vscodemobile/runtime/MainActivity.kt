package com.vscodemobile.runtime

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Development host for app-process PRoot and Android PTY capability checks.
 *
 * The Christmas presentation is intentionally limited to this host UI. It does not
 * change runtime startup, PTY ownership, process lifecycle, or the terminal bridge.
 */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var details: TextView
    private lateinit var prootButton: Button
    private lateinit var ptyButton: Button
    private var titleTapCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        status = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.rgb(232, 240, 255))
            text = buildStatus(prootSuccess = null, ptySuccess = null)
            setPadding(20, 20, 20, 20)
            background = roundedPanel(Color.rgb(25, 38, 58))
        }

        details = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(205, 216, 232))
            text = "PRoot: executa somente --version. PTY: verifica alocação e redimensionamento de um pseudo-terminal. Nenhum shell é iniciado."
            setPadding(4, 20, 4, 20)
        }

        prootButton = createActionButton("Testar execução do PRoot") { runProotProbe() }
        ptyButton = createActionButton("Testar suporte a PTY") { runPtyProbe() }

        val title = TextView(this).apply {
            text = "VSCode Mobile"
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setOnClickListener {
                titleTapCount++
                if (titleTapCount >= 7) {
                    titleTapCount = 0
                    Toast.makeText(
                        this@MainActivity,
                        "🎄 Feliz Natal! Que seus sonhos virem projetos. — Loah & equipe",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        val edition = TextView(this).apply {
            text = "✦ CHRISTMAS EDITION 2026 ✦"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(255, 204, 112))
        }

        val greeting = TextView(this).apply {
            text = "Feliz Natal!\nQue nunca faltem ideias, coragem e boas descobertas. ✨"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(240, 245, 255))
            setPadding(20, 18, 20, 18)
            background = roundedPanel(Color.rgb(42, 35, 48))
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 36, 24, 32)
            setBackgroundColor(Color.rgb(13, 21, 35))
            addView(edition, matchWrap().withTop(4))
            addView(title, matchWrap().withTop(10))
            addView(greeting, matchWrap().withTop(18))
            addView(status, matchWrap().withTop(24))
            addView(prootButton, matchWrap().withTop(18))
            addView(ptyButton, matchWrap().withTop(10))
            addView(details, matchWrap().withTop(12))
        }

        setContentView(ScrollView(this).apply {
            setFillViewport(true)
            addView(content)
        })
    }

    private fun createActionButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setOnClickListener { action() }
        }

    private fun roundedPanel(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = 18f
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun LinearLayout.LayoutParams.withTop(margin: Int) = apply {
        topMargin = margin
    }

    private fun buildStatus(prootSuccess: Boolean?, ptySuccess: Boolean?): String = buildString {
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
