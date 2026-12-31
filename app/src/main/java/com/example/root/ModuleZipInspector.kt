package com.example.root

import java.io.InputStream
import java.util.zip.ZipInputStream

data class ModuleZipInspection(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val entryCount: Int,
    val hasServiceScript: Boolean,
    val hasPostFsDataScript: Boolean,
    val hasSepolicyRule: Boolean,
    val hasSystemProp: Boolean,
    val hasZygisk: Boolean,
    val hasWebUi: Boolean,
    val riskyFindings: List<String>,
    val isValidModule: Boolean
) {
    val riskLevel: String
        get() = when {
            !isValidModule -> "INVALID"
            riskyFindings.isNotEmpty() -> "HIGH"
            hasPostFsDataScript || hasSepolicyRule -> "MODERATE"
            else -> "LOW"
        }
}

/**
 * Pure-JVM pre-install inspector for Magisk / KernelSU / APatch module `.zip` files.
 * Parses `module.prop`, detects lifecycle hooks and risky shell patterns before flashing.
 */
object ModuleZipInspector {

    private const val MAX_ENTRIES = 1000
    private const val MAX_SCRIPT_BYTES = 128 * 1024

    private val RISKY_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("""\brm\s+-[a-zA-Z]*r[a-zA-Z]*f\s+/(?!data/local/tmp|cache)""", RegexOption.IGNORE_CASE) to
            "Recursive forced delete targeting root/system path",
        Regex("""\bdd\s+.*\bof=/dev/block""", RegexOption.IGNORE_CASE) to
            "Direct write to /dev/block partition",
        Regex("""\bmkfs(\.[a-z0-9]+)?\b""", RegexOption.IGNORE_CASE) to
            "Filesystem formatting command (mkfs)",
        Regex("""\b(curl|wget)\b[^|\n]*\|\s*(sh|bash)""", RegexOption.IGNORE_CASE) to
            "Remote script piped straight into shell",
        Regex("""\bsetenforce\s+0\b""", RegexOption.IGNORE_CASE) to
            "Disables SELinux enforcing globally (setenforce 0)"
    )

    fun inspect(inputStream: InputStream): ModuleZipInspection {
        val props = mutableMapOf<String, String>()
        var entryCount = 0
        var hasService = false
        var hasPostFs = false
        var hasSepolicy = false
        var hasSystemProp = false
        var hasZygisk = false
        var hasWebUi = false
        var hasModuleProp = false
        val risky = linkedSetOf<String>()

        ZipInputStream(inputStream).use { zis ->
            while (entryCount < MAX_ENTRIES) {
                val entry = zis.nextEntry ?: break
                entryCount++
                val norm = entry.name.replace('\\', '/').trimStart('/')
                if (norm.contains("..")) {
                    risky += "Archive contains path-traversal entry ('$norm')"
                }

                when {
                    norm.equals("module.prop", ignoreCase = true) -> {
                        hasModuleProp = true
                        readUtf8Bounded(zis).lineSequence().forEach { line ->
                            val clean = line.trim()
                            if (clean.isEmpty() || clean.startsWith('#')) return@forEach
                            val idx = clean.indexOf('=')
                            if (idx > 0) {
                                props[clean.substring(0, idx).trim()] = clean.substring(idx + 1).trim()
                            }
                        }
                    }
                    norm.equals("service.sh", ignoreCase = true) -> {
                        hasService = true
                        scanScript(norm, readUtf8Bounded(zis), risky)
                    }
                    norm.equals("post-fs-data.sh", ignoreCase = true) -> {
                        hasPostFs = true
                        scanScript(norm, readUtf8Bounded(zis), risky)
                    }
                    norm.equals("sepolicy.rule", ignoreCase = true) -> hasSepolicy = true
                    norm.equals("system.prop", ignoreCase = true) -> hasSystemProp = true
                    norm.startsWith("zygisk/", ignoreCase = true) -> hasZygisk = true
                    norm.startsWith("webroot/", ignoreCase = true) -> hasWebUi = true
                    norm.endsWith(".sh", ignoreCase = true) || norm.endsWith("update-binary", ignoreCase = true) -> {
                        scanScript(norm, readUtf8Bounded(zis), risky)
                    }
                }
                zis.closeEntry()
            }
        }

        val id = props["id"].orEmpty()
        val isValid = hasModuleProp && id.isNotBlank()
        return ModuleZipInspection(
            id = id.ifBlank { "unknown" },
            name = props["name"].orEmpty().ifBlank { "Unnamed Module" },
            version = props["version"].orEmpty().ifBlank { "?" },
            author = props["author"].orEmpty().ifBlank { "unknown" },
            description = props["description"].orEmpty(),
            entryCount = entryCount,
            hasServiceScript = hasService,
            hasPostFsDataScript = hasPostFs,
            hasSepolicyRule = hasSepolicy,
            hasSystemProp = hasSystemProp,
            hasZygisk = hasZygisk,
            hasWebUi = hasWebUi,
            riskyFindings = risky.toList(),
            isValidModule = isValid
        )
    }

    private fun scanScript(entryName: String, content: String, sink: MutableSet<String>) {
        if (content.isBlank()) return
        RISKY_PATTERNS.forEach { (regex, label) ->
            if (regex.containsMatchIn(content)) {
                sink += "$entryName: $label"
            }
        }
    }

    private fun readUtf8Bounded(zis: ZipInputStream): String {
        val buf = ByteArray(4096)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < MAX_SCRIPT_BYTES) {
            val n = zis.read(buf, 0, minOf(buf.size, MAX_SCRIPT_BYTES - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toString(Charsets.UTF_8.name())
    }
}
