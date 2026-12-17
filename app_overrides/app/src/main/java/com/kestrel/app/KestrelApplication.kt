package com.kestrel.app

import android.app.Application
import androidx.room.Room
import com.kestrel.app.data.KestrelDatabase
import com.kestrel.app.data.MIGRATION_1_2

class KestrelApplication : Application() {
    lateinit var database: KestrelDatabase
        private set

    override fun onCreate() {
        super.onCreate()
        database = Room.databaseBuilder(this, KestrelDatabase::class.java, "kestrel.db")
            .addMigrations(MIGRATION_1_2)
            .fallbackToDestructiveMigration()
            .build()
    }
}
