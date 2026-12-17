package com.vscodemobile.runtime

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

/**
 * Development host used to validate the Android app boundary before the
 * Code OSS workbench and the real PTY-backed terminal are connected.
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val status = TextView(this).apply {
            textSize = 18f
            setPadding(32, 48, 32, 32)
            text = buildString {
                appendLine("VSCode Mobile")
                appendLine("Runtime Manager · 0.1.0")
                appendLine()
                appendLine("Android host: initialized")
                appendLine("Runtime manager: core contract available")
                appendLine("PRoot app-process launch: NOT TESTED")
                appendLine("PTY terminal: NOT IMPLEMENTED")
                appendLine("Code OSS workbench: NOT CONNECTED")
            }
        }
        setContentView(status)
    }
}
