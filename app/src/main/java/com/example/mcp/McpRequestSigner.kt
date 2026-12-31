package com.example.mcp

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Optional HMAC-SHA256 request signing so LAN or proxy-routed MCP calls can prove
 * body, method, path, timestamp, and nonce integrity in addition to Bearer auth.
 *
 * Canonical string:
 * ```
 * <METHOD>\n<PATH>\n<TIMESTAMP>\n<NONCE>\n<LOWER_HEX_SHA256(BODY)>
 * ```
 * Header: `X-MCP-Signature: sha256=<hex>`
 */
object McpRequestSigner {

    const val HEADER_SIGNATURE = "x-mcp-signature"
    const val HEADER_TIMESTAMP = "x-mcp-timestamp"
    const val HEADER_NONCE = "x-mcp-nonce"
    private const val HMAC_ALG = "HmacSHA256"
    private const val PREFIX = "sha256="

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun canonicalPayload(
        method: String,
        path: String,
        timestamp: String,
        nonce: String,
        body: String
    ): String {
        val bodyHash = sha256Hex(body.toByteArray(Charsets.UTF_8))
        return buildString {
            append(method.trim().uppercase()).append('\n')
            append(path.trim()).append('\n')
            append(timestamp.trim()).append('\n')
            append(nonce.trim()).append('\n')
            append(bodyHash)
        }
    }

    fun sign(
        secret: String,
        method: String,
        path: String,
        timestamp: String,
        nonce: String,
        body: String
    ): String {
        val mac = Mac.getInstance(HMAC_ALG)
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), HMAC_ALG))
        val payload = canonicalPayload(method, path, timestamp, nonce, body)
        val raw = mac.doFinal(payload.toByteArray(Charsets.UTF_8))
        return PREFIX + raw.joinToString("") { "%02x".format(it) }
    }

    /**
     * Verifies `X-MCP-Signature` against the authenticated bearer secret.
     * When [requireSignature] is true, missing signature or missing timestamp/nonce fails.
     * Returns `null` if valid, or a short error description if rejected.
     */
    fun verify(
        secret: String,
        method: String,
        path: String,
        timestampHeader: String?,
        nonceHeader: String?,
        signatureHeader: String?,
        body: String,
        requireSignature: Boolean
    ): String? {
        val provided = signatureHeader?.trim().orEmpty()
        if (provided.isEmpty()) {
            return if (requireSignature) {
                "Missing required X-MCP-Signature header"
            } else {
                null
            }
        }
        val ts = timestampHeader?.trim().orEmpty()
        val nonce = nonceHeader?.trim().orEmpty()
        if (ts.isEmpty() || nonce.isEmpty()) {
            return "Signed requests require X-MCP-Timestamp and X-MCP-Nonce headers"
        }
        if (secret.length < 16) {
            return "Signing secret is unavailable"
        }
        val expected = sign(secret, method, path, ts, nonce, body)
        val match = MessageDigest.isEqual(
            provided.lowercase().toByteArray(Charsets.UTF_8),
            expected.lowercase().toByteArray(Charsets.UTF_8)
        )
        return if (match) null else "Invalid X-MCP-Signature (payload integrity check failed)"
    }
}
