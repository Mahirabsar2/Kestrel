package com.kestrel.app.checkpoints

import com.kestrel.app.data.CheckpointDao
import com.kestrel.app.data.CheckpointEntity
import java.util.UUID

class CheckpointStore(private val dao: CheckpointDao) {
    suspend fun save(sessionId: String, path: String, previousContent: String) {
        require(sessionId.isNotBlank()) { "A session ID is required to create a checkpoint." }
        val existing = dao.forSession(sessionId)
        val lastTimestamp = existing.maxOfOrNull { it.createdAt } ?: 0L
        val checkpointTimestamp = maxOf(System.currentTimeMillis(), lastTimestamp + 1L)
        dao.insert(
            CheckpointEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                path = path,
                previousContent = previousContent,
                createdAt = checkpointTimestamp
            )
        )
        val checkpoints = dao.forSession(sessionId).sortedBy { it.createdAt }
        var totalBytes = checkpoints.sumOf { it.previousContent.toByteArray(Charsets.UTF_8).size.toLong() }
        var count = checkpoints.size
        for (oldest in checkpoints) {
            if (count <= MAX_CHECKPOINTS && totalBytes <= MAX_BYTES) break
            dao.delete(oldest.id)
            count--
            totalBytes -= oldest.previousContent.toByteArray(Charsets.UTF_8).size
        }
    }

    suspend fun all(sessionId: String) = dao.forSession(sessionId).sortedByDescending { it.createdAt }

    suspend fun latest(sessionId: String) = all(sessionId).firstOrNull()

    suspend fun remove(checkpointId: String) = dao.delete(checkpointId)

    companion object {
        const val MAX_CHECKPOINTS = 20
        const val MAX_BYTES = 20L * 1024 * 1024
        const val NEW_FILE_MARKER = "__KESTREL_NEW_FILE_BEFORE_CHECKPOINT__"
    }
}
