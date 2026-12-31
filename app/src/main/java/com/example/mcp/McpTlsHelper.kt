package com.example.mcp

import java.security.MessageDigest

/**
 * Generates an end-to-end encrypted HTTPS/TLS reverse-proxy config snippet
 * for Termux (`caddy` or `openssl` + `stunnel`) so LAN MCP traffic stays
 * encrypted with a verifiable SHA-256 certificate fingerprint.
 */
object McpTlsHelper {

    fun buildCaddyTlsSnippet(upstreamPort: Int, tlsPort: Int = upstreamPort + 1): String = """
        # Termux encrypted HTTPS proxy for Android-Root--Runixlabs MCP (local TLS)
        pkg install -y caddy
        cat > ~/Caddyfile << 'EOF'
        :$tlsPort {
            tls internal
            reverse_proxy 127.0.0.1:$upstreamPort
        }
        EOF
        caddy run --config ~/Caddyfile
    """.trimIndent()

    fun buildStunnelCheckCommand(tlsHost: String, tlsPort: Int): String =
        "openssl s_client -connect $tlsHost:$tlsPort </dev/null 2>/dev/null | openssl x509 -noout -fingerprint -sha256"

    fun computeFingerprintSha256(certBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }
}
