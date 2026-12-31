package com.example.device

import java.io.File

data class TelemetrySample(
    val timestampMs: Long,
    val ramUsedPercent: Int,
    val batteryTempCelsius: Float,
    val batteryPercent: Int,
    val thermalStatusCode: Int,
    val peakCurrentCpuMhz: Int
)

/**
 * Rolling ring buffer (max 40 samples) of live hardware telemetry samples
 * used to render real-time Compose Canvas sparklines without heap growth.
 */
class TelemetryHistoryStore(private val maxSamples: Int = 40) {
    private val buffer = ArrayDeque<TelemetrySample>(maxSamples)

    @Synchronized
    fun record(profile: DeviceProfile): List<TelemetrySample> {
        val sample = TelemetrySample(
            timestampMs = System.currentTimeMillis(),
            ramUsedPercent = profile.memory.usedRamPercent,
            batteryTempCelsius = profile.thermalPower.batteryTempCelsius,
            batteryPercent = profile.thermalPower.batteryPercent,
            thermalStatusCode = profile.thermalPower.thermalStatusCode,
            peakCurrentCpuMhz = readPeakCurrentCpuMhz(profile.cpu.totalCores)
        )
        if (buffer.size >= maxSamples) {
            buffer.removeFirst()
        }
        buffer.addLast(sample)
        return buffer.toList()
    }

    @Synchronized
    fun snapshot(): List<TelemetrySample> = buffer.toList()

    private fun readPeakCurrentCpuMhz(totalCores: Int): Int {
        var maxMhz = 0
        for (i in 0 until totalCores.coerceAtLeast(1)) {
            val khz = runCatching {
                val f = File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
                if (f.canRead()) f.readText().trim().toLongOrNull() else null
            }.getOrNull() ?: continue
            val mhz = (khz / 1000L).toInt()
            if (mhz > maxMhz) maxMhz = mhz
        }
        return maxMhz
    }
}
