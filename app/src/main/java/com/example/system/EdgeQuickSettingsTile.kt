package com.example.system

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.device.AdaptivePreferences
import com.example.device.TuningMode

/**
 * Quick Settings Tile that lets users cycle the active Android-Root--Runixlabs tuning mode
 * (Auto -> Performance -> Balanced -> Eco) without opening the app.
 */
class EdgeQuickSettingsTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val prefs = AdaptivePreferences(applicationContext)
        val current = prefs.getTuningMode()
        val modes = TuningMode.entries
        val next = modes[(modes.indexOf(current) + 1) % modes.size]
        prefs.setTuningMode(next)
        prefs.setWidgetModeSummary(next.displayName)
        refreshTile()
        EdgeStatusWidgetProvider.updateAllFromPrefs(applicationContext)
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val mode = AdaptivePreferences(applicationContext).getTuningMode()
        tile.label = "Android-Root--Runixlabs"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = mode.displayName
        }
        tile.state = when (mode) {
            TuningMode.ECO -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        tile.updateTile()
    }
}
