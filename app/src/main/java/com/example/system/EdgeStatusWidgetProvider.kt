package com.example.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.device.AdaptivePreferences

/**
 * Compact dark-themed home screen widget displaying the detected device,
 * active tuning profile, and active privilege backend (Magisk / Shizuku / Sandbox).
 */
class EdgeStatusWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val prefs = AdaptivePreferences(context)
        val device = prefs.getWidgetDeviceName()
        val mode = prefs.getWidgetModeSummary()
        val backend = prefs.getWidgetBackendLabel()
        appWidgetIds.forEach { widgetId ->
            updateWidget(context, appWidgetManager, widgetId, device, mode, backend)
        }
    }

    companion object {
        fun updateAll(
            context: Context,
            deviceName: String,
            modeSummary: String,
            backendLabel: String
        ) {
            val prefs = AdaptivePreferences(context)
            prefs.setWidgetDeviceName(deviceName)
            prefs.setWidgetModeSummary(modeSummary)
            prefs.setWidgetBackendLabel(backendLabel)
            updateAllFromPrefs(context)
        }

        fun updateAllFromPrefs(context: Context) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val component = ComponentName(context, EdgeStatusWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isEmpty()) return
                val prefs = AdaptivePreferences(context)
                val device = prefs.getWidgetDeviceName()
                val mode = prefs.getWidgetModeSummary()
                val backend = prefs.getWidgetBackendLabel()
                ids.forEach { id ->
                    updateWidget(context, manager, id, device, mode, backend)
                }
            }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            deviceName: String,
            modeSummary: String,
            backendLabel: String
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_edge_status)
            views.setTextViewText(R.id.widget_title, "ANDROID-ROOT--RUNIXLABS")
            views.setTextViewText(R.id.widget_device, deviceName)
            views.setTextViewText(R.id.widget_mode, modeSummary)
            views.setTextViewText(R.id.widget_backend, backendLabel)

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            manager.updateAppWidget(widgetId, views)
        }
    }
}
