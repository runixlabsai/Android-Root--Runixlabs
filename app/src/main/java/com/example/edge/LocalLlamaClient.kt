package com.example.edge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional client for the user's OWN local Termux `llama-server`
 * (`http://127.0.0.1:8080/v1/chat/completions`).
 *
 * Strictly loopback-only, zero cloud API keys, zero mock responses.
 */
object LocalLlamaClient {
    const val DEFAULT_LOCAL_ENDPOINT = "http://127.0.0.1:8080/v1/chat/completions"

    suspend fun analyzeLogSnippet(
        logText: String,
        endpoint: String = DEFAULT_LOCAL_ENDPOINT
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = logText.trim().take(2500)
            require(trimmed.isNotEmpty()) { "Provide a log snippet to analyze." }
            require(isLoopbackUrl(endpoint)) { "Only loopback URLs (127.0.0.1 / localhost) are permitted." }

            val body = JSONObject()
                .put("temperature", 0.2)
                .put("max_tokens", 280)
                .put(
                    "messages",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("role", "system")
                                .put(
                                    "content",
                                    "You are a concise Android/Termux troubleshooting helper. Summarize the root cause and suggest one safe read-only verification command."
                                )
                        )
                        .put(
                            JSONObject()
                                .put("role", "user")
                                .put("content", "Analyze this log output:\n$trimmed")
                        )
                )

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }

            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    error("Local llama-server returned HTTP $code")
                }
                val json = JSONObject(raw)
                val choice = json.optJSONArray("choices")?.optJSONObject(0)
                val message = choice?.optJSONObject("message")?.optString("content")
                    ?: choice?.optString("text")
                    ?: ""
                message.trim().ifEmpty { "Local llama-server returned an empty reply." }
            } finally {
                conn.disconnect()
            }
        }
    }

    internal fun isLoopbackUrl(rawUrl: String): Boolean {
        val host = runCatching { URL(rawUrl).host.lowercase() }.getOrNull() ?: return false
        return host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"
    }
}
