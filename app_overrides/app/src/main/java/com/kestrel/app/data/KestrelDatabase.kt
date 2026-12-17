package com.kestrel.app.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        SessionEntity::class, MessageEntity::class, ToolCallEntity::class,
        CheckpointEntity::class, MemoryEntity::class, TodoEntity::class,
        ScheduleEntity::class, HookEntity::class, NoteEntity::class,
        PluginDataEntity::class, WorkspaceEntity::class, FileIndexEntity::class,
        ProviderMetadataEntity::class, CapabilityProfileEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class KestrelDatabase : RoomDatabase() {
    abstract fun sessions(): SessionDao
    abstract fun messages(): MessageDao
    abstract fun memories(): MemoryDao
    abstract fun notes(): NoteDao
    abstract fun workspaces(): WorkspaceDao
    abstract fun todos(): TodoDao
    abstract fun checkpoints(): CheckpointDao
    abstract fun generic(): GenericDao
    abstract fun capabilityProfiles(): CapabilityProfileDao
}
