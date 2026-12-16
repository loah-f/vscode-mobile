package com.loahf.vscodemobile

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

/**
 * Temporary native entry point.
 *
 * The Code - OSS web workbench will be integrated after the Android shell
 * and the local runtime have a stable interface.
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val welcome = TextView(this).apply {
            text = "VSCode Mobile\n\nAndroid shell initialized.\nNative JavaScript runtime: not connected yet."
            textSize = 18f
            setPadding(32, 48, 32, 32)
        }

        setContentView(welcome)
    }
}
