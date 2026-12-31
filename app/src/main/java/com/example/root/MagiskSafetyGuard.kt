package com.example.root

import org.json.JSONArray
import org.json.JSONObject

/**
 * Captures the enabled/disabled state of installed Magisk modules before risky
 * updates so users can diff changes or roll back in one tap.
 */
data class ModuleSnapshot(
    val id: String,
    val label: String,
    val createdAtMs: Long,
    val moduleEnabledStates: Map<String, Boolean>
)

data class ModuleSnapshotDiff(
    val added: List<String>,
    val removed: List<String>,
    val enabledNow: List<String>,
    val disabledNow: List<String>
) {
    val hasChanges: Boolean
        get() = added.isNotEmpty() || removed.isNotEmpty() || enabledNow.isNotEmpty() || disabledNow.isNotEmpty()

    fun summary(): String {
        if (!hasChanges) return "No module state changes since snapshot."
        val parts = mutableListOf<String>()
        if (added.isNotEmpty()) parts += "+${added.size} added"
        if (removed.isNotEmpty()) parts += "-${removed.size} removed"
        if (enabledNow.isNotEmpty()) parts += "${enabledNow.size} enabled"
        if (disabledNow.isNotEmpty()) parts += "${disabledNow.size} disabled"
        return parts.joinToString(" • ")
    }
}

object MagiskSafetyGuard {

    const val BOOTLOOP_GUARD_PATH = "/data/adb/service.d/00-shizuku-bootloop-guard.sh"
    const val BOOT_COUNTER_FILE = "/data/adb/.shizuku_edge_boot_fails"

    fun captureSnapshot(modules: List<MagiskModuleInfo>, label: String): ModuleSnapshot = ModuleSnapshot(
        id = "snap_${System.currentTimeMillis()}",
        label = label.trim().ifBlank { "Module Snapshot" }.take(48),
        createdAtMs = System.currentTimeMillis(),
        moduleEnabledStates = modules.associate { it.id to it.isEnabled }
    )

    fun diffSnapshots(before: ModuleSnapshot, currentModules: List<MagiskModuleInfo>): ModuleSnapshotDiff {
        val currentMap = currentModules.associate { it.id to it.isEnabled }
        val added = currentMap.keys.filter { it !in before.moduleEnabledStates }.sorted()
        val removed = before.moduleEnabledStates.keys.filter { it !in currentMap }.sorted()
        val enabledNow = mutableListOf<String>()
        val disabledNow = mutableListOf<String>()
        before.moduleEnabledStates.forEach { (id, wasEnabled) ->
            val nowEnabled = currentMap[id] ?: return@forEach
            if (!wasEnabled && nowEnabled) enabledNow += id
            if (wasEnabled && !nowEnabled) disabledNow += id
        }
        return ModuleSnapshotDiff(
            added = added,
            removed = removed,
            enabledNow = enabledNow.sorted(),
            disabledNow = disabledNow.sorted()
        )
    }

    /**
     * Generates a safe bootloop recovery guard script for `/data/adb/service.d/`.
     * Increments a persistent boot counter on boot and clears it after `sys.boot_completed=1`
     * holds steady for 25 seconds. If consecutive failed boots reach [maxFailedBoots], it
     * disables all modules to restore bootability without wiping data.
     */
    fun buildBootloopGuardScript(maxFailedBoots: Int = 3): String {
        val limit = maxFailedBoots.coerceIn(2, 5)
        return """
            #!/system/bin/sh
            # Android-Root--Runixlabs Bootloop Recovery Guard
            COUNTER="$BOOT_COUNTER_FILE"
            LOG="/data/local/tmp/shizuku_bootguard.log"
            LIMIT=$limit

            count=0
            [ -f "${'$'}COUNTER" ] && count=${'$'}(cat "${'$'}COUNTER" 2>/dev/null || echo 0)
            case "${'$'}count" in ''|*[!0-9]*) count=0 ;; esac
            count=${'$'}((count + 1))
            echo "${'$'}count" > "${'$'}COUNTER"
            echo "${'$'}(date) boot attempt ${'$'}count/${'$'}LIMIT" >> "${'$'}LOG"

            if [ "${'$'}count" -ge "${'$'}LIMIT" ]; then
              echo "${'$'}(date) THRESHOLD REACHED - disabling modules" >> "${'$'}LOG"
              for d in /data/adb/modules/*; do
                [ -d "${'$'}d" ] && touch "${'$'}d/disable"
              done
              rm -f "${'$'}COUNTER"
              exit 0
            fi

            (
              i=0
              while [ "${'$'}(getprop sys.boot_completed)" != "1" ] && [ "${'$'}i" -lt 90 ]; do
                sleep 2
                i=${'$'}((i + 1))
              done
              if [ "${'$'}(getprop sys.boot_completed)" = "1" ]; then
                sleep 25
                rm -f "${'$'}COUNTER"
                echo "${'$'}(date) boot completed cleanly - counter cleared" >> "${'$'}LOG"
              fi
            ) &
        """.trimIndent()
    }

    fun encodeSnapshot(snapshot: ModuleSnapshot): String {
        val states = JSONObject()
        snapshot.moduleEnabledStates.forEach { (id, enabled) -> states.put(id, enabled) }
        return JSONObject()
            .put("id", snapshot.id)
            .put("label", snapshot.label)
            .put("createdAtMs", snapshot.createdAtMs)
            .put("states", states)
            .toString()
    }

    fun decodeSnapshot(raw: String?): ModuleSnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val obj = JSONObject(raw)
            val statesObj = obj.optJSONObject("states") ?: JSONObject()
            val states = mutableMapOf<String, Boolean>()
            statesObj.keys().forEach { k -> states[k] = statesObj.optBoolean(k, true) }
            ModuleSnapshot(
                id = obj.optString("id"),
                label = obj.optString("label").ifBlank { "Snapshot" },
                createdAtMs = obj.optLong("createdAtMs", 0L),
                moduleEnabledStates = states
            )
        }.getOrNull()
    }

    fun encodeSnapshotList(list: List<ModuleSnapshot>): String {
        val arr = JSONArray()
        list.take(5).forEach { arr.put(JSONObject(encodeSnapshot(it))) }
        return arr.toString()
    }

    fun decodeSnapshotList(raw: String?): List<ModuleSnapshot> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val snap = decodeSnapshot(arr.optJSONObject(i)?.toString())
                    if (snap != null) add(snap)
                }
            }
        }.getOrDefault(emptyList())
    }
}
