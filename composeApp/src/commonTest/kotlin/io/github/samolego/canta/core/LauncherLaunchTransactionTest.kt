package io.github.samolego.canta.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LauncherLaunchTransactionTest {
    private class Fixture {
        var state = 2
        var pending = false
        var persistFails = false
        var restoreFails = false
        var enableFailsAfterWrite = false
        val writes = mutableListOf<Int>()
        fun transaction() = LauncherLaunchTransaction(
            previous = 2, temporary = 1, read = { state },
            write = { next ->
                if (next == 2 && restoreFails) error("restore failed")
                writes += next
                state = next
                if (next == 1 && enableFailsAfterWrite) error("binder reply lost")
            },
            persistPending = {
                if (persistFails) error("journal fsync failed")
                pending = true
            },
            clearPending = { pending = false },
        )
    }

    @Test
    fun successStartsOnlyAfterJournalAndEnableThenRestoresExactOverride() {
        val f = Fixture()
        val launched = f.transaction().launch {
            assertTrue(f.pending)
            assertEquals(1, f.state)
            true
        }
        assertTrue(launched)
        assertEquals(listOf(1, 2), f.writes)
        assertEquals(2, f.state)
        assertFalse(f.pending)
    }

    @Test
    fun failedJournalNeverEnablesOrStarts() {
        val f = Fixture().apply { persistFails = true }
        assertFailsWith<IllegalStateException> { f.transaction().launch { error("must not start") } }
        assertTrue(f.writes.isEmpty())
        assertEquals(2, f.state)
    }

    @Test
    fun failedEnableReplyStillRestoresItsAppliedWrite() {
        val f = Fixture().apply { enableFailsAfterWrite = true }
        assertFailsWith<IllegalStateException> { f.transaction().launch { error("must not start") } }
        assertEquals(listOf(1, 2), f.writes)
        assertFalse(f.pending)
    }

    @Test
    fun startExceptionRestoresBeforeItEscapes() {
        val f = Fixture()
        assertFailsWith<IllegalArgumentException> { f.transaction().launch { throw IllegalArgumentException("start failed") } }
        assertEquals(2, f.state)
        assertFalse(f.pending)
    }

    @Test
    fun startReportsFailureButStillRestores() {
        val f = Fixture()
        assertFalse(f.transaction().launch { false })
        assertEquals(2, f.state)
        assertFalse(f.pending)
    }

    @Test
    fun failedRestoreRetainsJournalAndNeverReturnsSuccess() {
        val f = Fixture().apply { restoreFails = true }
        assertFailsWith<IllegalStateException> { f.transaction().launch { true } }
        assertEquals(1, f.state)
        assertTrue(f.pending)
        f.restoreFails = false
        LauncherLaunchTransaction.restore(2, 1, { f.state }, { f.state = it })
        assertEquals(2, f.state)
    }

    @Test
    fun differentExternalOverrideIsPreservedWithRecoveryRecord() {
        val f = Fixture()
        assertFailsWith<IllegalStateException> {
            f.transaction().launch { f.state = 3; true }
        }
        assertEquals(3, f.state)
        assertEquals(listOf(1), f.writes)
        assertTrue(f.pending)
    }

    @Test
    fun stateMismatchBeforeTransactionDoesNotWriteAnything() {
        val f = Fixture().apply { state = 0 }
        assertFailsWith<IllegalStateException> { f.transaction().launch { true } }
        assertTrue(f.writes.isEmpty())
        assertFalse(f.pending)
    }

    @Test
    fun stateChangedWhilePersistingIsNotOverwrittenOrStarted() {
        var state = 2
        var pending = false
        val writes = mutableListOf<Int>()
        val transaction = LauncherLaunchTransaction(
            previous = 2, temporary = 1, read = { state }, write = { writes += it; state = it },
            persistPending = { pending = true; state = 3 }, clearPending = { pending = false },
        )
        assertFailsWith<IllegalStateException> { transaction.launch { error("must not start") } }
        assertEquals(3, state)
        assertTrue(writes.isEmpty())
        assertTrue(pending)
    }

    @Test
    fun failedJournalCleanupDoesNotReturnLaunchSuccess() {
        var state = 2
        val transaction = LauncherLaunchTransaction(
            previous = 2, temporary = 1, read = { state }, write = { state = it },
            persistPending = {}, clearPending = { error("journal delete failed") },
        )
        assertFailsWith<IllegalStateException> { transaction.launch { true } }
        assertEquals(2, state)
    }

    @Test
    fun startRequiresExplicitSuccessEvenForZeroExit() {
        assertTrue(launcherStartConfirmed(0, "Starting: Intent { cmp=com.example/.Main }\nStatus: ok\nComplete"))
        assertFalse(launcherStartConfirmed(0, "Status: timeout\nComplete"))
        assertFalse(launcherStartConfirmed(0, "Error type 3\nError: Activity class does not exist."))
        assertFalse(launcherStartConfirmed(0, "Status: ok\njava.lang.SecurityException: denied"))
        assertFalse(launcherStartConfirmed(1, "Status: ok"))
        assertFalse(launcherStartConfirmed(0, "Starting: Intent {}"))
    }
}
