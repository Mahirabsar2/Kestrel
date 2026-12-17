package com.kestrel.app.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL(
            """
            CREATE TABLE IF NOT EXISTS capability_profiles (
                providerId TEXT NOT NULL,
                model TEXT NOT NULL,
                nativeTools INTEGER NOT NULL,
                parallelToolCalls INTEGER NOT NULL,
                streaming INTEGER NOT NULL,
                streamingToolCalls INTEGER NOT NULL,
                systemRole INTEGER NOT NULL,
                toolRole INTEGER NOT NULL,
                vision INTEGER NOT NULL,
                jsonMode INTEGER NOT NULL,
                reasoningFields TEXT NOT NULL,
                maxTokensField TEXT NOT NULL,
                supportsTemperature INTEGER NOT NULL,
                contextWindowTokens INTEGER,
                probedAt INTEGER,
                probeVersion INTEGER NOT NULL,
                textProtocolWorks INTEGER NOT NULL,
                PRIMARY KEY(providerId, model)
            )
            """.trimIndent()
        )
    }
}
