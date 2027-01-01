package com.example

import android.app.Application
import com.example.data.db.AppDatabase
import com.example.data.prefs.AppSettingsRepository
import com.example.data.repository.FailoverRepository

class V2FailoverApp : Application() {
    lateinit var repository: FailoverRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val db = AppDatabase.getInstance(this)
        val settingsRepo = AppSettingsRepository(this)
        repository = FailoverRepository(
            context = this,
            database = db,
            settingsRepo = settingsRepo
        )
    }
}
