package io.github.samolego.canta.data.history

import io.github.samolego.canta.testing.FakePlatform
import io.github.samolego.canta.testing.MemoryStorage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OperationLogUserPartitionTest {
    private fun record(user: Int, pkg: String, kind: OperationKind = OperationKind.UNINSTALL, at: Long) =
        OperationRecord(
            timestamp = at,
            kind = kind,
            packageName = pkg,
            label = pkg,
            success = true,
            batchId = at,
            batchIndex = 1,
            batchSize = 1,
            user = user,
        )

    @Test
    fun recordsAndClearStayWithinUserPartition() = runTest {
        val storage = MemoryStorage()
        val store = OperationLogStore(storage, FakePlatform())
        store.selectUser(0)
        store.record(listOf(record(0, "com.main", at = 10), record(0, "com.main2", at = 11)))
        store.selectUser(10)
        store.record(listOf(record(10, "com.clone", at = 12)))

        store.selectUser(10)
        assertEquals(listOf("com.clone"), store.records.value.map { it.packageName })
        assertEquals(setOf("com.main", "com.main2", "com.clone"), store.recordsForAllUsers().map { it.packageName }.toSet())
        store.clear(10)

        assertTrue(store.records.value.isEmpty())
        store.selectUser(0)
        assertEquals(setOf("com.main", "com.main2"), store.records.value.map { it.packageName }.toSet())
        val reopened = OperationLogStore(storage, FakePlatform())
        reopened.selectUser(10)
        assertTrue(reopened.records.value.isEmpty())
        reopened.selectUser(0)
        assertEquals(setOf("com.main", "com.main2"), reopened.records.value.map { it.packageName }.toSet())
        reopened.clearAll()
        assertTrue(reopened.recordsForAllUsers().isEmpty())
    }

    @Test
    fun pendingBatchAndRemovedPackagesDoNotCrossUsers() = runTest {
        val store = OperationLogStore(MemoryStorage(), FakePlatform())
        store.selectUser(0)
        store.record(listOf(record(0, "com.main", at = 1)))
        store.startPendingBatch(listOf("com.clone"), 2, OperationKind.UNINSTALL, user = 10)
        store.record(listOf(record(10, "com.clone", at = 3)))

        assertEquals(listOf("com.main"), store.recentlyRemovedPackages(0))
        assertEquals(listOf("com.clone"), store.recentlyRemovedPackages(10))
        assertNull(store.pendingBatch(0))
        assertEquals(listOf("com.clone"), store.pendingBatch(10)?.packages)
    }
}
