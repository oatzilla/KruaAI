package com.kruaai.app

import android.app.Application
import com.kruaai.app.data.db.KruaDbHelper
import com.kruaai.app.data.repo.KruaRepository

class KruaAiApp : Application() {
    lateinit var dbHelper: KruaDbHelper
        private set
    lateinit var repository: KruaRepository
        private set

    override fun onCreate() {
        super.onCreate()
        dbHelper = KruaDbHelper(this)
        repository = KruaRepository(this, dbHelper)
    }
}
