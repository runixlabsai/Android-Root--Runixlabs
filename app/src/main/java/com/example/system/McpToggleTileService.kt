package com.example.system

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.mcp.McpServiceHolder

/**
 * Quick Settings Tile that lets users start or stop the embedded MCP server
 * directly from the notification shade.
 */
class McpToggleTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val controller = McpServiceHolder.controller
        if (controller != null) {
            controller.toggleServer()
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val controller = McpServiceHolder.controller
        val running = controller?.serverState?.value?.isRunning == true
        tile.label = "MCP Hub"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                controller == null -> "Open app"
                running -> "Live :${controller.serverState.value.port}"
                else -> "Stopped"
            }
        }
        tile.state = when {
            controller == null -> Tile.STATE_UNAVAILABLE
            running -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }
}
