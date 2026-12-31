package com.example.shizuku

import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

sealed class ShellStreamEvent {
    data class Started(val backend: String, val command: String) : ShellStreamEvent()
    data class StdoutLine(val line: String) : ShellStreamEvent()
    data class StderrLine(val line: String) : ShellStreamEvent()
    data class Completed(val exitCode: Int, val durationMs: Long) : ShellStreamEvent()
    data class Failed(val message: String, val durationMs: Long) : ShellStreamEvent()
}

/**
 * Streams stdout/stderr lines incrementally as a cancellable coroutine [Flow]
 * so the interactive shell drawer displays real-time output and supports Stop.
 */
object StreamingShellRunner {

    fun run(
        command: String,
        bridge: ShizukuBridge,
        preferRoot: Boolean
    ): Flow<ShellStreamEvent> = callbackFlow {
        val startMs = System.currentTimeMillis()
        val useRoot = preferRoot && runCatching { Shell.isAppGrantedRoot() }.getOrNull() == true

        if (useRoot) {
            trySend(ShellStreamEvent.Started("Magisk Root", command))
            val outCb = object : CallbackList<String>() {
                override fun onAddElement(e: String) {
                    trySend(ShellStreamEvent.StdoutLine(e))
                }
            }
            val errCb = object : CallbackList<String>() {
                override fun onAddElement(e: String) {
                    trySend(ShellStreamEvent.StderrLine(e))
                }
            }
            val job = launch(Dispatchers.IO) {
                try {
                    val result = Shell.cmd(command).to(outCb, errCb).exec()
                    trySend(ShellStreamEvent.Completed(result.code, System.currentTimeMillis() - startMs))
                } catch (t: Throwable) {
                    trySend(ShellStreamEvent.Failed(t.message ?: "Streaming shell error", System.currentTimeMillis() - startMs))
                } finally {
                    close()
                }
            }
            awaitClose { job.cancel() }
        } else {
            trySend(ShellStreamEvent.Started("Shizuku / Sandbox", command))
            val job = launch(Dispatchers.IO) {
                try {
                    val res = bridge.executeCommand(command, "stream_${System.currentTimeMillis()}")
                    if (res.stdout.isNotBlank() && res.stdout != "[No stdout output]") {
                        res.stdout.lineSequence().forEach { trySend(ShellStreamEvent.StdoutLine(it)) }
                    }
                    if (res.stderr.isNotBlank()) {
                        res.stderr.lineSequence().forEach { trySend(ShellStreamEvent.StderrLine(it)) }
                    }
                    trySend(ShellStreamEvent.Completed(res.exitCode, System.currentTimeMillis() - startMs))
                } catch (t: Throwable) {
                    trySend(ShellStreamEvent.Failed(t.message ?: "Execution failed", System.currentTimeMillis() - startMs))
                } finally {
                    close()
                }
            }
            awaitClose { job.cancel() }
        }
    }.flowOn(Dispatchers.IO)
}
