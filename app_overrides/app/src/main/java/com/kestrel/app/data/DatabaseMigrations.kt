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
                nativeTools INTEGER NOT NULL DEFAULT 0,
                parallelToolCalls INTEGER NOT NULL DEFAULT 0,
                streaming INTEGER NOT NULL DEFAULT 0,
                streamingToolCalls INTEGER NOT NULL DEFAULT 0,
                systemRole INTEGER NOT NULL DEFAULT 0,
                toolRole INTEGER NOT NULL DEFAULT 0,
                vision INTEGER NOT NULL DEFAULT 0,
                jsonMode INTEGER NOT NULL DEFAULT 0,
                reasoningFields TEXT NOT NULL DEFAULT 'NONE',
                maxTokensField TEXT NOT NULL DEFAULT 'MAX_TOKENS',
                supportsTemperature INTEGER NOT NULL DEFAULT 0,
                contextWindowTokens INTEGER,
                probedAt INTEGER,
                probeVersion INTEGER NOT NULL DEFAULT 1,
                textProtocolWorks INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(providerId, model)
            )
            """.trimIndent()
        )
    }
}
