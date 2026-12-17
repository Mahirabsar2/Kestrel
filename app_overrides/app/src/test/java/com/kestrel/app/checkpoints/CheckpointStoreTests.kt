package com.kestrel.app.checkpoints

import com.kestrel.app.data.CheckpointDao
import com.kestrel.app.data.CheckpointEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CheckpointStoreTests {
    @Test fun capsSessionAtTwentyCheckpoints() = runBlocking {
        val dao = FakeCheckpointDao()
        val store = CheckpointStore(dao)
        repeat(25) { index ->
            store.save("session-a", "file-$index.txt", "old-$index")
        }
        val rows = store.all("session-a")
        assertEquals(20, rows.size)
        assertTrue(rows.none { it.path == "file-0.txt" })
        assertTrue(rows.any { it.path == "file-24.txt" })
    }

    @Test fun enforcesTwentyMegabyteSessionBudget() = runBlocking {
        val dao = FakeCheckpointDao()
        val store = CheckpointStore(dao)
        val large = "x".repeat(2 * 1024 * 1024)
        repeat(11) { index ->
            store.save("session-b", "large-$index.txt", large)
        }
        val rows = store.all("session-b")
        val bytes = rows.sumOf { it.previousContent.toByteArray().size.toLong() }
        assertTrue(bytes <= CheckpointStore.MAX_BYTES)
        assertTrue(rows.size <= CheckpointStore.MAX_CHECKPOINTS)
    }

    @Test fun latestCheckpointIsRestoredFirstAndNewFileMarkerIsExplicit() = runBlocking {
        val dao = FakeCheckpointDao()
        val store = CheckpointStore(dao)
        store.save("session-c", "a.txt", "before")
        store.save("session-c", "b.txt", CheckpointStore.NEW_FILE_MARKER)
        val latest = store.latest("session-c")
        assertEquals("b.txt", latest?.path)
        assertEquals(CheckpointStore.NEW_FILE_MARKER, latest?.previousContent)
    }

    @Test fun sessionsDoNotShareCheckpoints() = runBlocking {
        val dao = FakeCheckpointDao()
        val store = CheckpointStore(dao)
        store.save("one", "a.txt", "v1")
        store.save("two", "b.txt", "v2")
        assertEquals(1, store.all("one").size)
        assertEquals(1, store.all("two").size)
    }
}

private class FakeCheckpointDao : CheckpointDao {
    private val rows = mutableListOf<CheckpointEntity>()

    override suspend fun forSession(sessionId: String): List<CheckpointEntity> =
        rows.filter { it.sessionId == sessionId }

    override suspend fun insert(item: CheckpointEntity) {
        rows.removeAll { it.id == item.id }
        rows += item
    }

    override suspend fun delete(id: String) {
        rows.removeAll { it.id == id }
    }
}
