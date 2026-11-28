package com.example.orbi

import android.app.Application

class OrbiApplication : Application() {
    lateinit var engine: OrbiEngine
        private set

    override fun onCreate() {
        super.onCreate()
        engine = OrbiEngine(this)
    }
}
