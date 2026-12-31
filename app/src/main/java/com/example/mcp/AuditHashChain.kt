package com.example.mcp

import java.security.MessageDigest

data class AuditChainVerification(
    val isValid: Boolean,
    val checkedCount: Int,
    val brokenEntryId: String? = null,
    val reason: String = "Audit hash chain verified."
)

/**
 * Provides tamper-evident SHA-256 hash chaining over [McpAuditEntry] records.
 * Each new entry commits to the previous entry's hash (`prevHash`) plus its own
 * canonical fields so retroactive edits, deletions, or reordering are detected.
 *
 * Note: Lists in the UI/storage are newest-first, so verification walks from
 * oldest (last element) to newest (first element).
 */
object AuditHashChain {

    const val GENESIS_HASH = "0000000000000000000000000000000000000000000000000000000000000000"

    fun computeHash(entry: McpAuditEntry, prevHash: String): String {
        val canonical = buildString {
            append(prevHash).append('|')
            append(entry.id).append('|')
            append(entry.timestampMs).append('|')
            append(entry.toolName).append('|')
            append(entry.decision).append('|')
            append(entry.ok).append('|')
            append(entry.details)
        }
        val bytes = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Seals a new entry on top of the current newest-first audit list.
     */
    fun sealEntry(entry: McpAuditEntry, existingNewestFirst: List<McpAuditEntry>): McpAuditEntry {
        val prev = existingNewestFirst.firstOrNull()?.entryHash?.takeIf { it.isNotBlank() } ?: GENESIS_HASH
        val hash = computeHash(entry, prev)
        return entry.copy(prevHash = prev, entryHash = hash)
    }

    /**
     * Verifies integrity of a newest-first audit list.
     * Supports bounded/trimmed logs: the oldest retained entry anchors the chain
     * when older entries were rotated out, while every subsequent link must match
     * both `prevHash` and recomputed `entryHash`.
     */
    fun verify(entriesNewestFirst: List<McpAuditEntry>): AuditChainVerification {
        if (entriesNewestFirst.isEmpty()) {
            return AuditChainVerification(
                isValid = true,
                checkedCount = 0,
                reason = "No audit entries recorded yet."
            )
        }

        val chained = entriesNewestFirst.filter { it.entryHash.isNotBlank() }
        if (chained.isEmpty()) {
            return AuditChainVerification(
                isValid = true,
                checkedCount = 0,
                reason = "Legacy entries predate hash chaining (${entriesNewestFirst.size} unchained)."
            )
        }

        // Oldest -> newest order
        val chronological = chained.asReversed()
        var expectedPrev: String? = null
        chronological.forEachIndexed { idx, entry ->
            if (idx > 0 && expectedPrev != null && entry.prevHash != expectedPrev) {
                return AuditChainVerification(
                    isValid = false,
                    checkedCount = idx + 1,
                    brokenEntryId = entry.id,
                    reason = "Chain link broken before '${entry.toolName}' (missing or reordered entry)."
                )
            }
            val recomputed = computeHash(entry, entry.prevHash.ifBlank { GENESIS_HASH })
            if (!recomputed.equals(entry.entryHash, ignoreCase = true)) {
                return AuditChainVerification(
                    isValid = false,
                    checkedCount = idx + 1,
                    brokenEntryId = entry.id,
                    reason = "Tamper detected in '${entry.toolName}' (hash mismatch)."
                )
            }
            expectedPrev = entry.entryHash
        }

        return AuditChainVerification(
            isValid = true,
            checkedCount = chronological.size,
            reason = "Verified ${chronological.size} hash-chained audit record(s) — intact."
        )
    }
}
