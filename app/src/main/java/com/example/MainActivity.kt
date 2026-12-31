package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.device.TuningMode
import com.example.system.DiagnosticsRingBuffer
import com.example.ui.MainScreen
import com.example.ui.MainViewModel
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
  private val viewModel: MainViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    handleShortcutIntent(intent)
    setContent {
      val dynamicColorEnabled by viewModel.dynamicColorEnabled.collectAsStateWithLifecycle()
      MyApplicationTheme(dynamicColor = dynamicColorEnabled) {
        MainScreen(viewModel = viewModel)
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleShortcutIntent(intent)
  }

  override fun onResume() {
    super.onResume()
    viewModel.refreshStatus()
  }

  private fun handleShortcutIntent(intent: Intent?) {
    when (intent?.action) {
      ACTION_SHORTCUT_HEALTH -> {
        DiagnosticsRingBuffer.record("SHORTCUT", "Triggered Health Check")
        viewModel.requestTab(1)
        viewModel.runTaskByKey("env_check")
      }
      ACTION_SHORTCUT_PERF -> {
        DiagnosticsRingBuffer.record("SHORTCUT", "Switched to Performance Mode")
        viewModel.setTuningMode(TuningMode.PERFORMANCE)
      }
      ACTION_SHORTCUT_MCP -> {
        DiagnosticsRingBuffer.record("SHORTCUT", "Opened MCP Hub")
        viewModel.requestTab(3)
      }
    }
  }

  companion object {
    const val ACTION_SHORTCUT_HEALTH = "com.aistudio.shizukuedge.shortcut.HEALTH_CHECK"
    const val ACTION_SHORTCUT_PERF = "com.aistudio.shizukuedge.shortcut.PERFORMANCE_MODE"
    const val ACTION_SHORTCUT_MCP = "com.aistudio.shizukuedge.shortcut.OPEN_MCP"
  }
}
