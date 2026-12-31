package com.example.root

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class IntegrityLevel { PASS, WARN, INFO }

data class IntegrityCheckItem(
    val key: String,
    val label: String,
    val value: String,
    val level: IntegrityLevel,
    val note: String
)

/**
 * Provides read-only AVB / Play Integrity readiness checks and safe,
 * allowlisted `dd` partition backup command generation.
 */
object IntegrityAndPartitionTool {

    val BACKUP_PARTITIONS = listOf("init_boot", "boot", "vbmeta")
    const val BACKUP_DIR = "/sdcard/Download/shizuku_edge_backups"

    fun evaluateReadOnlyProps(props: Map<String, String>): List<IntegrityCheckItem> {
        val items = mutableListOf<IntegrityCheckItem>()

        val verifiedBoot = props["ro.boot.verifiedbootstate"].orEmpty().ifBlank { "unknown" }
        items += IntegrityCheckItem(
            key = "verified_boot",
            label = "Verified Boot State",
            value = verifiedBoot,
            level = when (verifiedBoot.lowercase()) {
                "green" -> IntegrityLevel.PASS
                "orange" -> IntegrityLevel.WARN
                else -> IntegrityLevel.INFO
            },
            note = if (verifiedBoot.equals("orange", true)) {
                "Bootloader is unlocked (expected for Magisk root; affects strong integrity)."
            } else {
                "AVB lock status reported by bootloader."
            }
        )

        val buildTags = props["ro.build.tags"].orEmpty().ifBlank { "unknown" }
        items += IntegrityCheckItem(
            key = "build_tags",
            label = "Build Signing Tags",
            value = buildTags,
            level = if (buildTags.contains("release-keys", true)) IntegrityLevel.PASS else IntegrityLevel.WARN,
            note = if (buildTags.contains("release-keys", true)) {
                "Production signed build tags."
            } else {
                "test-keys / dev-keys detected; may fail basic integrity."
            }
        )

        val buildType = props["ro.build.type"].orEmpty().ifBlank { "unknown" }
        items += IntegrityCheckItem(
            key = "build_type",
            label = "Build Type",
            value = buildType,
            level = if (buildType.equals("user", true)) IntegrityLevel.PASS else IntegrityLevel.WARN,
            note = if (buildType.equals("user", true)) "Standard production user build." else "Non-user build ($buildType)."
        )

        val debuggable = props["ro.debuggable"].orEmpty().ifBlank { "unknown" }
        items += IntegrityCheckItem(
            key = "debuggable",
            label = "ro.debuggable",
            value = debuggable,
            level = when (debuggable) {
                "0" -> IntegrityLevel.PASS
                "1" -> IntegrityLevel.WARN
                else -> IntegrityLevel.INFO
            },
            note = if (debuggable == "1") "System reports debuggable=1." else "Production non-debuggable state."
        )

        val secure = props["ro.secure"].orEmpty().ifBlank { "unknown" }
        items += IntegrityCheckItem(
            key = "ro_secure",
            label = "ro.secure",
            value = secure,
            level = when (secure) {
                "1" -> IntegrityLevel.PASS
                "0" -> IntegrityLevel.WARN
                else -> IntegrityLevel.INFO
            },
            note = if (secure == "0") "adbd root mode flag exposed." else "Standard secure property."
        )

        val vbmetaDigest = props["ro.boot.vbmeta.digest"].orEmpty()
        items += IntegrityCheckItem(
            key = "vbmeta_digest",
            label = "AVB vbmeta Digest",
            value = if (vbmetaDigest.isBlank()) "unavailable" else "${vbmetaDigest.take(16)}…",
            level = IntegrityLevel.INFO,
            note = if (vbmetaDigest.isBlank()) "Not exposed to unprivileged readers." else "Verified Boot digest present."
        )

        return items
    }

    /**
     * Builds a safe, allowlisted read-only `dd` backup command that copies a boot
     * partition to [BACKUP_DIR] and computes a SHA-256 checksum. Never writes to `/dev/block`.
     */
    fun buildSafeBackupCommand(
        partition: String,
        slotSuffix: String,
        timestampMs: Long = System.currentTimeMillis()
    ): Result<Pair<String, String>> = runCatching {
        val cleanPart = partition.trim().lowercase()
        require(cleanPart in BACKUP_PARTITIONS) {
            "Partition '$partition' is not in the safe backup allowlist (${BACKUP_PARTITIONS.joinToString(", ")})."
        }
        val safeSlot = slotSuffix.trim().lowercase().takeIf { it == "_a" || it == "_b" }.orEmpty()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(timestampMs))
        val targetName = "${cleanPart}${safeSlot}_${stamp}.img"
        val outPath = "$BACKUP_DIR/$targetName"
        val partCandidates = listOf(
            "/dev/block/by-name/${cleanPart}${safeSlot}",
            "/dev/block/bootdevice/by-name/${cleanPart}${safeSlot}",
            "/dev/block/by-name/$cleanPart"
        ).distinct()
        val quotedOut = MagiskBridge.shellSingleQuote(outPath)
        val probe = partCandidates.joinToString(" || ") { "[ -e '$it' ] && SRC='$it'" }
        val script = buildString {
            appendLine("set -e")
            appendLine("mkdir -p ${MagiskBridge.shellSingleQuote(BACKUP_DIR)}")
            appendLine("SRC=''")
            appendLine(probe)
            appendLine("[ -n \"\$SRC\" ] || { echo 'Partition block node not found'; exit 1; }")
            appendLine("dd if=\"\$SRC\" of=$quotedOut bs=4096 2>&1")
            appendLine("sha256sum $quotedOut")
        }.trimEnd()
        outPath to script
    }
}
