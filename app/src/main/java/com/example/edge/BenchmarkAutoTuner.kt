package com.example.edge

import com.example.data.local.LlamaBenchmarkEntity
import com.example.device.TelemetrySample
import com.example.device.TuningMode

data class BenchmarkRecommendation(
    val modelName: String,
    val bestMode: TuningMode,
    val bestThreads: Int,
    val avgGenTokPerSec: Float,
    val avgPromptTokPerSec: Float,
    val maxTempC: Float,
    val sampleCount: Int,
    val summary: String
)

data class ThermalTrendInsight(
    val isWarning: Boolean,
    val latestTempC: Float,
    val deltaTempC: Float,
    val message: String
)

/**
 * Turns saved `llama-bench` runs and live telemetry samples into concrete,
 * device-specific tuning recommendations and thermal throttling warnings.
 */
object BenchmarkAutoTuner {

    fun recommendFromHistory(benchmarks: List<LlamaBenchmarkEntity>): BenchmarkRecommendation? {
        if (benchmarks.isEmpty()) return null
        val grouped = benchmarks.groupBy { Triple(it.modelName, it.tuningMode, it.threads) }
        val winner = grouped.maxByOrNull { (_, rows) ->
            rows.map { it.genTokPerSec }.average()
        } ?: return null

        val (key, rows) = winner
        val (modelName, rawMode, threads) = key
        val avgGen = rows.map { it.genTokPerSec }.average().toFloat()
        val avgPrompt = rows.map { it.promptTokPerSec }.average().toFloat()
        val maxTemp = rows.maxOfOrNull { it.batteryTempC } ?: 0f

        val bestMode = when (rawMode.trim().lowercase()) {
            "perf", "performance" -> TuningMode.PERFORMANCE
            "eco" -> TuningMode.ECO
            "balanced" -> TuningMode.BALANCED
            else -> TuningMode.AUTO
        }

        val thermalNote = if (maxTemp >= 42f) " (ran warm at ${"%.1f".format(maxTemp)}°C)" else ""
        return BenchmarkRecommendation(
            modelName = modelName,
            bestMode = bestMode,
            bestThreads = threads,
            avgGenTokPerSec = avgGen,
            avgPromptTokPerSec = avgPrompt,
            maxTempC = maxTemp,
            sampleCount = rows.size,
            summary = "Fastest: ${bestMode.displayName} (${threads}t) at ${"%.1f".format(avgGen)} t/s gen$thermalNote"
        )
    }

    fun analyzeThermalTrend(samples: List<TelemetrySample>): ThermalTrendInsight? {
        if (samples.isEmpty()) return null
        val latest = samples.last().batteryTempCelsius
        val window = samples.takeLast(6)
        val delta = latest - window.first().batteryTempCelsius
        val isWarning = latest >= 40f || (latest >= 37f && delta >= 2.5f)
        val message = when {
            latest >= 43f -> "Thermal alert: ${"%.1f".format(latest)}°C — consider Eco mode to prevent throttling"
            latest >= 40f -> "Running warm (${"%.1f".format(latest)}°C) — sustained llama.cpp may throttle"
            delta >= 2.5f -> "Temp rising rapidly (+${"%.1f".format(delta)}°C recently)"
            else -> "Thermals stable (${"%.1f".format(latest)}°C)"
        }
        return ThermalTrendInsight(
            isWarning = isWarning,
            latestTempC = latest,
            deltaTempC = delta,
            message = message
        )
    }
}
