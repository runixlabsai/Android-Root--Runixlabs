package com.example.system

import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Thread-safe bounded ring buffer capturing operational events and redacted
 * diagnostics for 1-tap bug report export.
 */
object DiagnosticsRingBuffer {
    private const val MAX_ENTRIES = 200
    private val entries = ArrayDeque<String>(MAX_ENTRIES)
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    private val BEARER_REGEX = Regex("Bearer\\s+[A-Za-z0-9._\\-]{8,}", RegexOption.IGNORE_CASE)
    private val TOKEN_REGEX = Regex("([a-zA-Z0-9_]*token[\"']?\\s*[:=]\\s*[\"']?)([A-Za-z0-9._\\-]{12,})", RegexOption.IGNORE_CASE)

    fun redactSecrets(input: String): String {
        val step1 = BEARER_REGEX.replace(input, "Bearer [REDACTED]")
        return TOKEN_REGEX.replace(step1) { match -> "${match.groupValues[1]}[REDACTED]" }
    }

    @Synchronized
    fun record(tag: String, message: String) {
        val ts = synchronized(timeFormat) { timeFormat.format(Date()) }
        val clean = redactSecrets(message).take(320)
        if (entries.size >= MAX_ENTRIES) {
            entries.removeFirst()
        }
        entries.addLast("$ts [$tag] $clean")
    }

    @Synchronized
    fun snapshot(): List<String> = entries.toList()

    @Synchronized
    fun clear() {
        entries.clear()
    }

    fun buildReport(
        deviceSummary: String,
        activeBackend: String,
        tuningMode: String,
        extraLines: List<String> = emptyList()
    ): String = buildString {
        appendLine("=== ANDROID-ROOT--RUNIXLABS DIAGNOSTICS REPORT ===")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} ($deviceSummary)")
        appendLine("Active Backend: $activeBackend")
        appendLine("Tuning Mode: $tuningMode")
        appendLine("Entries: ${entries.size}")
        if (extraLines.isNotEmpty()) {
            appendLine()
            appendLine("--- Runtime Snapshot ---")
            extraLines.forEach { appendLine(redactSecrets(it)) }
        }
        appendLine()
        appendLine("--- Event Ring Buffer ---")
        snapshot().forEach { appendLine(it) }
    }
}
