package com.example.root

data class ModuleConflict(
    val kind: String, // "FILE" or "PROP"
    val target: String,
    val moduleIds: List<String>
) {
    fun summary(): String = "[$kind] $target — overlapped by ${moduleIds.joinToString(", ")}"
}

/**
 * Detects overlapping `system/` file overrides and duplicate `system.prop` keys
 * across enabled Magisk/KernelSU/APatch modules before they cause silent conflicts.
 */
object ModuleConflictDetector {

    fun detectFileConflicts(moduleToRelativeFiles: Map<String, List<String>>): List<ModuleConflict> {
        val fileOwners = linkedMapOf<String, MutableSet<String>>()
        moduleToRelativeFiles.forEach { (moduleId, files) ->
            files.forEach { raw ->
                val norm = raw.trim().trimStart('/')
                if (norm.isNotEmpty()) {
                    fileOwners.getOrPut(norm) { linkedSetOf() }.add(moduleId)
                }
            }
        }
        return fileOwners.entries
            .filter { it.value.size > 1 }
            .map { (path, owners) ->
                ModuleConflict(kind = "FILE", target = "/$path", moduleIds = owners.sorted())
            }
            .sortedBy { it.target }
    }

    fun detectPropConflicts(moduleToSystemPropContent: Map<String, String>): List<ModuleConflict> {
        val propOwners = linkedMapOf<String, MutableSet<String>>()
        moduleToSystemPropContent.forEach { (moduleId, raw) ->
            raw.lineSequence().forEach { line ->
                val clean = line.trim()
                if (clean.isEmpty() || clean.startsWith('#')) return@forEach
                val eq = clean.indexOf('=')
                if (eq > 0) {
                    val key = clean.substring(0, eq).trim()
                    if (key.isNotEmpty()) {
                        propOwners.getOrPut(key) { linkedSetOf() }.add(moduleId)
                    }
                }
            }
        }
        return propOwners.entries
            .filter { it.value.size > 1 }
            .map { (key, owners) ->
                ModuleConflict(kind = "PROP", target = key, moduleIds = owners.sorted())
            }
            .sortedBy { it.target }
    }

    /**
     * Parses a root-shell listing formatted as:
     * `MOD:<id>|FILE:<path>` or `MOD:<id>|PROP:<key>=<value>`
     */
    fun parseConflictDump(lines: List<String>): List<ModuleConflict> {
        val files = mutableMapOf<String, MutableList<String>>()
        val props = mutableMapOf<String, StringBuilder>()
        lines.forEach { line ->
            if (!line.startsWith("MOD:")) return@forEach
            val sep = line.indexOf('|')
            if (sep <= 4) return@forEach
            val modId = line.substring(4, sep).trim()
            val body = line.substring(sep + 1)
            when {
                body.startsWith("FILE:") -> {
                    val rel = body.substring(5).trim()
                    if (rel.isNotEmpty()) files.getOrPut(modId) { mutableListOf() }.add(rel)
                }
                body.startsWith("PROP:") -> {
                    val propLine = body.substring(5).trim()
                    if (propLine.contains('=')) {
                        props.getOrPut(modId) { StringBuilder() }.appendLine(propLine)
                    }
                }
            }
        }
        return detectFileConflicts(files) + detectPropConflicts(props.mapValues { it.value.toString() })
    }
}
