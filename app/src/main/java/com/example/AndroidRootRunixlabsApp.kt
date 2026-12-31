package com.example

import android.app.Application
import com.example.di.AppContainer
import com.topjohnwu.superuser.Shell

class AndroidRootRunixlabsApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        // Configure topjohnwu/libsu global shell pool once per process
        runCatching {
            Shell.enableVerboseLogging = BuildConfig.DEBUG
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_MOUNT_MASTER)
                    .setTimeout(10L)
            )
        }
    }
}
