package com.vscodemobile.dev

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.widget.TextView

/**
 * Developer-only host shell. This screen reports device facts only; it does
 * not execute ptrace probes or install a Linux rootfs.
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val supportedAbis = Build.SUPPORTED_ABIS.joinToString()
        val details = """
            VSCode Mobile
            Diagnostic host · 0.1.0

            Android API: ${Build.VERSION.SDK_INT}
            Android release: ${Build.VERSION.RELEASE}
            Supported ABIs: $supportedAbis
            Device: ${Build.MANUFACTURER} ${Build.MODEL}
            Kernel: ${System.getProperty("os.version") ?: "unknown"}

            Native ptrace probes: NOT RUN
            Debian runtime: NOT INSTALLED

            This is an early diagnostic shell.
        """.trimIndent()

        setContentView(TextView(this).apply {
            text = details
            textSize = 16f
            setPadding(32, 48, 32, 32)
        })
    }
}
