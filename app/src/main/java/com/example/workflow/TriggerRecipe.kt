package com.example.workflow

import com.example.device.DeviceProfile
import com.example.device.TuningMode
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class RecipeTrigger(val label: String) {
    DEX_CONNECTED("External Display / DeX"),
    CHARGING("Charger Connected"),
    LOW_BATTERY("Battery ≤ Threshold"),
    THERMAL_WARM("Battery Temp ≥ 40°C")
}

enum class RecipeActionType(val label: String) {
    SET_MODE("Switch Tuning Mode"),
    RUN_PIPELINE("Run Pipeline")
}

/**
 * User-authored "When -> Then" automation recipe evaluated whenever device
 * environment telemetry updates.
 */
data class TriggerRecipe(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val enabled: Boolean = true,
    val trigger: RecipeTrigger,
    val thresholdValue: Int = 25,
    val actionType: RecipeActionType = RecipeActionType.SET_MODE,
    val targetValue: String = TuningMode.PERFORMANCE.name
)

object TriggerRecipeCodec {

    fun encodeList(recipes: List<TriggerRecipe>): String {
        val arr = JSONArray()
        recipes.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("enabled", r.enabled)
                    .put("trigger", r.trigger.name)
                    .put("thresholdValue", r.thresholdValue)
                    .put("actionType", r.actionType.name)
                    .put("targetValue", r.targetValue)
            )
        }
        return arr.toString()
    }

    fun decodeList(raw: String?): List<TriggerRecipe> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    if (name.isEmpty()) continue
                    val trigger = runCatching {
                        RecipeTrigger.valueOf(obj.optString("trigger"))
                    }.getOrNull() ?: continue
                    val actionType = runCatching {
                        RecipeActionType.valueOf(obj.optString("actionType"))
                    }.getOrDefault(RecipeActionType.SET_MODE)
                    add(
                        TriggerRecipe(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            name = name,
                            enabled = obj.optBoolean("enabled", true),
                            trigger = trigger,
                            thresholdValue = obj.optInt("thresholdValue", 25).coerceIn(5, 95),
                            actionType = actionType,
                            targetValue = obj.optString("targetValue", TuningMode.BALANCED.name)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun matches(recipe: TriggerRecipe, profile: DeviceProfile): Boolean {
        if (!recipe.enabled) return false
        return when (recipe.trigger) {
            RecipeTrigger.DEX_CONNECTED ->
                profile.display.hasExternalDisplay ||
                    profile.display.desktopMode != com.example.device.DesktopModeType.STANDARD_HANDHELD
            RecipeTrigger.CHARGING -> profile.thermalPower.isCharging
            RecipeTrigger.LOW_BATTERY ->
                !profile.thermalPower.isCharging &&
                    profile.thermalPower.batteryPercent <= recipe.thresholdValue
            RecipeTrigger.THERMAL_WARM ->
                profile.thermalPower.batteryTempCelsius >= 40f
        }
    }

    fun evaluateFirstMatch(recipes: List<TriggerRecipe>, profile: DeviceProfile): TriggerRecipe? =
        recipes.firstOrNull { matches(it, profile) }
}
