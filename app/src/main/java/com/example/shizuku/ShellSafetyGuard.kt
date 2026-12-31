package com.example.shizuku

/**
 * Flags potentially destructive shell commands before execution inside the
 * interactive shell drawer so users get a clear confirmation prompt.
 */
object ShellSafetyGuard {

    private val DANGEROUS_RULES: List<Pair<Regex, String>> = listOf(
        Regex("""\brm\s+-[a-zA-Z]*r[a-zA-Z]*f|\brm\s+-[a-zA-Z]*f[a-zA-Z]*r""", RegexOption.IGNORE_CASE) to
            "Recursive forced deletion (rm -rf)",
        Regex("""\bmkfs(\.[a-z0-9]+)?\b""", RegexOption.IGNORE_CASE) to
            "Filesystem formatting command (mkfs)",
        Regex("""\bdd\s+.*\bof=""", RegexOption.IGNORE_CASE) to
            "Raw block write (dd of=...)",
        Regex("""\breboot\b|\bpoweroff\b|\bshutdown\b""", RegexOption.IGNORE_CASE) to
            "Device power or reboot command",
        Regex("""\bpm\s+uninstall\b|\bpm\s+clear\b""", RegexOption.IGNORE_CASE) to
            "App uninstall or data wipe (pm uninstall/clear)",
        Regex("""\bchmod\s+(-[a-zA-Z]+\s+)?777\s+/""", RegexOption.IGNORE_CASE) to
            "Broad root permission change (chmod 777 /)",
        Regex("""\bwipe\b|\bformat\s+/""", RegexOption.IGNORE_CASE) to
            "Storage wipe or format command"
    )

    fun inspectCommand(command: String): String? {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return null
        return DANGEROUS_RULES.firstOrNull { (pattern, _) -> pattern.containsMatchIn(trimmed) }?.second
    }
}
