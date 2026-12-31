package com.example.di

import android.content.Context
import com.example.data.local.AppDatabase
import com.example.data.repository.OrchestratorRepository
import com.example.device.AdaptivePreferences
import com.example.root.MagiskBridge
import com.example.root.MagiskModuleManager
import com.example.root.RootBackend
import com.example.shizuku.ShizukuBridge
import com.example.termux.TermuxBridge

/**
 * Lightweight manual dependency container owned by [com.example.AndroidRootRunixlabsApp],
 * decoupling concrete managers/database setup from ViewModel and enabling easy test substitution.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.getDatabase(appContext) }
    val repository: OrchestratorRepository by lazy {
        OrchestratorRepository(
            taskDao = database.taskDao(),
            daemonDao = database.daemonDao(),
            optimizationDao = database.optimizationDao(),
            shizukuBridge = shizukuBridge
        )
    }
    val adaptivePreferences: AdaptivePreferences by lazy { AdaptivePreferences(appContext) }
    val shizukuBridge: ShizukuBridge by lazy { ShizukuBridge(appContext) }
    val magiskBridge: MagiskBridge get() = shizukuBridge.magiskBridge
    val rootBackend: RootBackend get() = shizukuBridge.magiskBridge
    val magiskModuleManager: MagiskModuleManager by lazy { MagiskModuleManager() }
    val termuxBridge: TermuxBridge by lazy { TermuxBridge(appContext, shizukuBridge) }
}
