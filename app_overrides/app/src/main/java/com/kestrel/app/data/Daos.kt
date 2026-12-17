package com.kestrel.app.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<SessionEntity>>
    @Query("SELECT * FROM sessions WHERE id=:id LIMIT 1")
    suspend fun get(id: String): SessionEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SessionEntity)
    @Query("DELETE FROM sessions WHERE id=:id")
    suspend fun delete(id: String)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE sessionId=:sessionId ORDER BY createdAt")
    fun observe(sessionId: String): Flow<List<MessageEntity>>
    @Query("SELECT * FROM messages WHERE sessionId=:sessionId ORDER BY createdAt")
    suspend fun all(sessionId: String): List<MessageEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: MessageEntity)
    @Query("DELETE FROM messages WHERE sessionId=:sessionId")
    suspend fun deleteForSession(sessionId: String)
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories ORDER BY pinned DESC, updatedAt DESC")
    fun observeAll(): Flow<List<MemoryEntity>>
    @Query("SELECT * FROM memories WHERE scope=:scope ORDER BY updatedAt DESC")
    suspend fun byScope(scope: String): List<MemoryEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MemoryEntity)
    @Query("DELETE FROM memories WHERE id=:id")
    suspend fun delete(id: String)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<NoteEntity>>
    @Query("SELECT * FROM notes WHERE title LIKE '%' || :q || '%' OR body LIKE '%' || :q || '%' ORDER BY updatedAt DESC")
    suspend fun search(q: String): List<NoteEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: NoteEntity)
    @Query("DELETE FROM notes WHERE id=:id")
    suspend fun delete(id: String)
}

@Dao
interface WorkspaceDao {
    @Query("SELECT * FROM workspaces ORDER BY lastOpenedAt DESC")
    fun observeAll(): Flow<List<WorkspaceEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: WorkspaceEntity)
}

@Dao
interface TodoDao {
    @Query("SELECT * FROM todos WHERE sessionId=:sessionId ORDER BY sortOrder")
    fun observe(sessionId: String): Flow<List<TodoEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<TodoEntity>)
    @Query("DELETE FROM todos WHERE sessionId=:sessionId")
    suspend fun clear(sessionId: String)
}

@Dao
interface CheckpointDao {
    @Query("SELECT * FROM checkpoints WHERE sessionId=:sessionId ORDER BY createdAt DESC")
    suspend fun forSession(sessionId: String): List<CheckpointEntity>
    @Insert
    suspend fun insert(item: CheckpointEntity)
    @Query("DELETE FROM checkpoints WHERE id=:id")
    suspend fun delete(id: String)
}

@Dao
interface GenericDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHook(item: HookEntity)
    @Query("SELECT * FROM hooks ORDER BY event, toolPattern")
    suspend fun hooks(): List<HookEntity>
    @Query("DELETE FROM hooks WHERE id=:id")
    suspend fun deleteHook(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSchedule(item: ScheduleEntity)
    @Query("SELECT * FROM schedules ORDER BY nextRunAt")
    suspend fun schedules(): List<ScheduleEntity>
    @Query("DELETE FROM schedules WHERE id=:id")
    suspend fun deleteSchedule(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProvider(item: ProviderMetadataEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFile(item: FileIndexEntity)
    @Query("DELETE FROM file_index WHERE workspaceId=:workspaceId")
    suspend fun clearFileIndex(workspaceId: String)
    @Query("SELECT * FROM file_index WHERE workspaceId=:workspaceId ORDER BY path")
    suspend fun files(workspaceId: String): List<FileIndexEntity>
}
