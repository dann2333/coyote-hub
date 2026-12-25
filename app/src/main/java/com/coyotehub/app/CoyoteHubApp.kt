package com.coyotehub.app

import android.app.Application
import com.coyotehub.app.core.GroupController
import com.coyotehub.app.data.SettingsRepository

class CoyoteHubApp : Application() {
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var groupController: GroupController
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        groupController = GroupController(this, settingsRepository)
        groupController.initialize()
    }
}
