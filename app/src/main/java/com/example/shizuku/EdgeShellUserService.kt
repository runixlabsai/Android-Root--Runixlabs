package com.example.shizuku

import android.os.Process
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Privileged Shizuku UserService implementation executed inside a dedicated
 * shell (UID 2000) or root (UID 0) process managed by the Shizuku server.
 * Replaces deprecated `Shizuku.newProcess` reflection.
 */
class EdgeShellUserService : IEdgeShellService.Stub() {

    override fun getUid(): Int = Process.myUid()

    override fun exec(command: String, timeoutMs: Long): Array<String> {
        var process: java.lang.Process? = null
        return try {
            process = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val proc = process

            val stdoutBuf = StringBuilder()
            val stderrBuf = StringBuilder()

            val stdoutThread = Thread {
                runCatching {
                    proc.inputStream.bufferedReader().use { stdoutBuf.append(it.readText()) }
                }
            }.apply { isDaemon = true; start() }

            val stderrThread = Thread {
                runCatching {
                    proc.errorStream.bufferedReader().use { stderrBuf.append(it.readText()) }
                }
            }.apply { isDaemon = true; start() }

            val safeTimeout = timeoutMs.coerceIn(1_000L, 60_000L)
            val finished = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                proc.waitFor(safeTimeout, TimeUnit.MILLISECONDS)
            } else {
                val deadline = System.currentTimeMillis() + safeTimeout
                var done = false
                while (System.currentTimeMillis() < deadline) {
                    try {
                        proc.exitValue()
                        done = true
                        break
                    } catch (_: IllegalThreadStateException) {
                        Thread.sleep(50L)
                    }
                }
                done
            }
            if (!finished) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    runCatching { proc.destroyForcibly() }
                } else {
                    runCatching { proc.destroy() }
                }
                stdoutThread.join(500)
                stderrThread.join(500)
                arrayOf("124", stdoutBuf.toString(), "Command timed out after ${safeTimeout}ms.")
            } else {
                stdoutThread.join(1_500)
                stderrThread.join(1_500)
                arrayOf(proc.exitValue().toString(), stdoutBuf.toString(), stderrBuf.toString())
            }
        } catch (t: Throwable) {
            runCatching { process?.destroy() }
            arrayOf("-1", "", "UserService execution error: ${t.localizedMessage ?: t.javaClass.simpleName}")
        }
    }

    override fun destroy() {
        Thread {
            runCatching { Thread.sleep(150) }
            exitProcess(0)
        }.start()
    }
}
