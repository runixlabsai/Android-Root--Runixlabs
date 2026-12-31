package com.example.root

data class AvcDenial(
    val sourceType: String,
    val targetType: String,
    val targetClass: String,
    val permissions: Set<String>
) {
    fun toSepolicyRule(): String {
        val perms = permissions.sorted()
        val permExpr = if (perms.size == 1) perms.first() else "{ ${perms.joinToString(" ")} }"
        return "allow $sourceType $targetType $targetClass $permExpr"
    }
}

/**
 * Parses SELinux `avc: denied` audit lines from `dmesg`/`logcat` into clean,
 * deduplicated Magisk `sepolicy.rule` lines.
 */
object SelinuxAvcDecoder {

    private val PERMS_REGEX = Regex("""avc:\s+denied\s+\{\s*([^}]+)\s*\}""")
    private val SCONTEXT_REGEX = Regex("""scontext=[^:\s]+:[^:\s]+:([a-zA-Z0-9_.-]+):""")
    private val TCONTEXT_REGEX = Regex("""tcontext=[^:\s]+:[^:\s]+:([a-zA-Z0-9_.-]+):""")
    private val TCLASS_REGEX = Regex("""tclass=([a-zA-Z0-9_.-]+)""")
    private val SAFE_TOKEN_REGEX = Regex("""^[a-zA-Z0-9_.-]+$""")

    fun parseDenials(logLines: List<String>): List<AvcDenial> {
        val merged = linkedMapOf<Triple<String, String, String>, MutableSet<String>>()
        logLines.forEach { line ->
            if (!line.contains("avc: denied")) return@forEach
            val permsMatch = PERMS_REGEX.find(line) ?: return@forEach
            val src = SCONTEXT_REGEX.find(line)?.groupValues?.get(1) ?: return@forEach
            val dst = TCONTEXT_REGEX.find(line)?.groupValues?.get(1) ?: return@forEach
            val cls = TCLASS_REGEX.find(line)?.groupValues?.get(1) ?: return@forEach
            if (!SAFE_TOKEN_REGEX.matches(src) || !SAFE_TOKEN_REGEX.matches(dst) || !SAFE_TOKEN_REGEX.matches(cls)) {
                return@forEach
            }
            val perms = permsMatch.groupValues[1]
                .split(Regex("\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() && SAFE_TOKEN_REGEX.matches(it) }
            if (perms.isEmpty()) return@forEach
            val key = Triple(src, dst, cls)
            val set = merged.getOrPut(key) { linkedSetOf() }
            set.addAll(perms)
        }
        return merged.entries.map { (key, perms) ->
            AvcDenial(
                sourceType = key.first,
                targetType = key.second,
                targetClass = key.third,
                permissions = perms
            )
        }
    }

    fun generateSepolicyBlock(logLines: List<String>): String {
        val denials = parseDenials(logLines)
        if (denials.isEmpty()) {
            return "# No valid SELinux avc: denied entries found in current log buffer."
        }
        return buildString {
            appendLine("# Auto-generated from ${denials.size} unique SELinux denial(s)")
            appendLine("# Review every rule carefully before placing in /data/adb/modules/<id>/sepolicy.rule")
            denials.forEach { appendLine(it.toSepolicyRule()) }
        }.trimEnd()
    }
}
