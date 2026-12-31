package com.example.edge

import com.example.device.AdaptiveTuningPlan
import com.example.device.DeviceProfile
import com.example.shizuku.ShizukuBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class ModelFit(val label: String) {
    OPTIMAL("OPTIMAL"),
    GOOD("GOOD"),
    TIGHT("TIGHT"),
    OVER_BUDGET("OVER RAM")
}

data class RecommendedGgufModel(
    val filename: String,
    val displayName: String,
    val quant: String,
    val approxDiskMb: Int,
    val minRamMb: Int,
    val useCase: String,
    val fit: ModelFit
)

data class LocalGgufFile(
    val filename: String,
    val sizeMb: Long
)

object LlamaModelHub {

    private val CATALOG = listOf(
        Triple("qwen2.5-0.5b-instruct-q4_k_m.gguf", "Qwen2.5 0.5B Instruct", Pair(400, 3000)) to "Ultra-fast shell helper & routing",
        Triple("qwen2.5-coder-1.5b-instruct-q4_k_m.gguf", "Qwen2.5 Coder 1.5B", Pair(1120, 5500)) to "Balanced Termux coding & scripts",
        Triple("qwen2.5-coder-3b-instruct-q4_k_m.gguf", "Qwen2.5 Coder 3B", Pair(2100, 9500)) to "Deep code generation (flagship)",
        Triple("llama-3.2-3b-instruct-q4_k_m.gguf", "Llama 3.2 3B Instruct", Pair(2020, 9500)) to "General reasoning & summarization",
        Triple("qwen2.5-coder-7b-instruct-q4_k_m.gguf", "Qwen2.5 Coder 7B", Pair(4680, 14500)) to "High-end workstation (16GB+ RAM)"
    )

    fun recommendModels(profile: DeviceProfile): List<RecommendedGgufModel> {
        val totalRam = profile.memory.totalRamMb
        val availRam = profile.memory.availableRamMb
        return CATALOG.map { (meta, useCase) ->
            val (filename, name, sizes) = meta
            val (diskMb, minRamMb) = sizes
            val fit = when {
                totalRam >= minRamMb + 2000 && availRam >= diskMb + 1200 -> ModelFit.OPTIMAL
                totalRam >= minRamMb -> ModelFit.GOOD
                totalRam >= (minRamMb * 0.85).toInt() -> ModelFit.TIGHT
                else -> ModelFit.OVER_BUDGET
            }
            RecommendedGgufModel(
                filename = filename,
                displayName = name,
                quant = "Q4_K_M",
                approxDiskMb = diskMb,
                minRamMb = minRamMb,
                useCase = useCase,
                fit = fit
            )
        }
    }

    suspend fun scanLocalModels(shizukuBridge: ShizukuBridge): List<LocalGgufFile> = withContext(Dispatchers.IO) {
        val cmd = "ls -l /data/data/com.termux/files/home/models/*.gguf 2>/dev/null | awk '{print \$9\"|\"\$5}' || true"
        val res = shizukuBridge.executeCommand(cmd, "scan_local_gguf_models", timeoutMs = 4_000L)
        if (res.executionMode == com.example.shizuku.ExecutionResult.MODE_LOCAL_SANDBOX) {
            return@withContext emptyList()
        }
        res.stdout.lineSequence().mapNotNull { line ->
            val parts = line.trim().split("|")
            if (parts.size == 2 && parts[0].endsWith(".gguf")) {
                val bytes = parts[1].toLongOrNull() ?: 0L
                val name = parts[0].substringAfterLast('/')
                LocalGgufFile(filename = name, sizeMb = bytes / (1024L * 1024L))
            } else {
                null
            }
        }.toList()
    }

    fun buildBenchmarkCommand(profile: DeviceProfile, plan: AdaptiveTuningPlan): String {
        val model = plan.recommendedModelHint
        return """# Benchmark llama.cpp on ${profile.displayName} (cores ${plan.cpuAffinityMask}, ${plan.llamaThreads} threads)
MODEL="/data/data/com.termux/files/home/models/$model"
taskset -c ${plan.cpuAffinityMask} /data/data/com.termux/files/usr/bin/llama-bench \
  -m "${'$'}MODEL" \
  -t ${plan.llamaThreads} \
  -b ${plan.llamaBatchSize} \
  -p 128 -n 64 -r 3"""
    }

    /**
     * Parses `llama-bench` markdown table or key-value output into
     * Pair(promptTokPerSec, genTokPerSec). Returns null if neither metric is found.
     */
    fun parseLlamaBenchOutput(rawText: String): Pair<Float, Float>? {
        if (rawText.isBlank()) return null
        var promptTps: Float? = null
        var genTps: Float? = null

        val ppRowRegex = Regex("""\|\s*pp\d+\s*\|\s*([0-9]+(?:\.[0-9]+)?)\s*(?:±|±|\+/-)?""", RegexOption.IGNORE_CASE)
        val tgRowRegex = Regex("""\|\s*tg\d+\s*\|\s*([0-9]+(?:\.[0-9]+)?)\s*(?:±|±|\+/-)?""", RegexOption.IGNORE_CASE)
        val ppLooseRegex = Regex("""\bpp\d*\s*[:=]\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)
        val tgLooseRegex = Regex("""\btg\d*\s*[:=]\s*([0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)

        for (line in rawText.lineSequence()) {
            ppRowRegex.find(line)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.let { promptTps = it }
            tgRowRegex.find(line)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.let { genTps = it }
            if (promptTps == null) {
                ppLooseRegex.find(line)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.let { promptTps = it }
            }
            if (genTps == null) {
                tgLooseRegex.find(line)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.let { genTps = it }
            }
        }

        return if (promptTps != null || genTps != null) {
            (promptTps ?: 0f) to (genTps ?: 0f)
        } else {
            null
        }
    }
}
