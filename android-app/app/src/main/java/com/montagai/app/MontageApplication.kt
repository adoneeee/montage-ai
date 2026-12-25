package com.montagai.app

import android.app.Application
import com.montagai.app.data.ProjectRepository
import com.montagai.app.data.SecureSettings
import com.montagai.app.data.MontageDatabase

class MontageApplication : Application() {
    lateinit var secure: SecureSettings
        private set
    lateinit var repository: ProjectRepository
        private set

    override fun onCreate() {
        super.onCreate()
        secure = SecureSettings(this)
        repository = ProjectRepository(this, MontageDatabase.get(this).dao())
    }
}
