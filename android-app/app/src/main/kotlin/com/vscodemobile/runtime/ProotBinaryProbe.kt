package com.vscodemobile.runtime

import android.content.Context
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

data class ProotProbeResult(
    val success: Boolean,
    val exitCode: Int?,
    val output: String,
    val detail: String
)

/**
 * Performs a deliberately small app-process execution test.
 *
 * The executable and loader are packaged as extracted ARM64 native assets.
 * This probe does not install a rootfs or start an interactive shell.
 */
object ProotBinaryProbe {
    private const val TIMEOUT_SECONDS = 10L
    private const val MAX_OUTPUT_BYTES = 16 * 1024

    fun run(context: Context): ProotProbeResult {
        if (Build.SUPPORTED_ABIS.none { it == "arm64-v8a" }) {
            return failure("Este APK contém somente binários ARM64 (arm64-v8a).")
        }

        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val proot = File(nativeDir, "libproot.so")
        val loader = File(nativeDir, "libloader.so")

        if (!proot.isFile || !proot.canExecute()) {
            return failure("PRoot não está disponível como executável em nativeLibraryDir: ${proot.absolutePath}")
        }
        if (!loader.isFile || !loader.canExecute()) {
            return failure("Loader não está disponível como executável em nativeLibraryDir: ${loader.absolutePath}")
        }

        val tempDir = File(context.cacheDir, "proot-tmp")
        if (!tempDir.exists() && !tempDir.mkdirs()) {
            return failure("Não foi possível criar o diretório temporário privado.")
        }

        return try {
            val builder = ProcessBuilder(proot.absolutePath, "--version")
                .directory(context.cacheDir)
                .redirectErrorStream(true)

            builder.environment().remove("LD_PRELOAD")
            builder.environment()["PROOT_TMP_DIR"] = tempDir.absolutePath
            builder.environment()["PROOT_LOADER"] = loader.absolutePath

            val process = builder.start()
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                process.waitFor(2, TimeUnit.SECONDS)
                val output = readBounded(process)
                ProotProbeResult(
                    success = false,
                    exitCode = null,
                    output = output,
                    detail = "PRoot excedeu o limite de ${TIMEOUT_SECONDS}s e foi encerrado."
                )
            } else {
                val output = readBounded(process)
                val code = process.exitValue()
                ProotProbeResult(
                    success = code == 0,
                    exitCode = code,
                    output = output,
                    detail = if (code == 0) {
                        "O Android iniciou o executável PRoot dentro do processo do aplicativo."
                    } else {
                        "PRoot iniciou, mas terminou com código $code."
                    }
                )
            }
        } catch (error: Exception) {
            failure(
                "Falha ao executar PRoot no processo do aplicativo: ${error.javaClass.simpleName}: ${error.message ?: "sem detalhes"}"
            )
        }
    }

    private fun readBounded(process: Process): String {
        return try {
            val output = ByteArrayOutputStream()
            process.inputStream.use { input ->
                val buffer = ByteArray(2048)
                var total = 0
                while (total < MAX_OUTPUT_BYTES) {
                    val count = input.read(buffer, 0, minOf(buffer.size, MAX_OUTPUT_BYTES - total))
                    if (count <= 0) break
                    output.write(buffer, 0, count)
                    total += count
                }
            }
            String(output.toByteArray(), StandardCharsets.UTF_8).trim()
        } catch (_: Exception) {
            ""
        }
    }

    private fun failure(detail: String) = ProotProbeResult(
        success = false,
        exitCode = null,
        output = "",
        detail = detail
    )
}
