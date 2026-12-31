package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.PlanUsageSummary
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class MyPlanUsageTest {
    @Test
    fun reopenRestoresCountsAndAnOfflineRefreshKeepsThem() = runTest {
        val owner = "usage-test-reopen"
        val key = myPlansCacheKey(owner)!! + ":usage"
        try {
            val usage = MyPlanUsage(owner)
            assertEquals(0, usage[7L])
            usage.refresh(listOf(7L, 8L)) { listOf(PlanUsageSummary(7L, 12)) }
            // 只留下落盘用的 JSON，模拟进程被回收后第一次进入。
            ScreenCache.entries.remove(ScreenCache.versioned(key))
            val reopened = MyPlanUsage(owner)
            assertEquals(12, reopened[7L])
            assertEquals(0, reopened[8L])
            assertEquals(0, MyPlanUsage("usage-test-other")[7L])
            reopened.refresh(listOf(7L, 8L)) { null }
            assertEquals(12, reopened[7L])
            reopened.refresh(listOf(7L, 8L)) { emptyList() }
            assertEquals(0, MyPlanUsage(owner)[7L])
        } finally {
            ScreenCache.remove(key)
        }
    }

    @Test
    fun removedPlanDoesNotReturnFromAnOlderSummary() = runTest {
        val owner = "usage-test-remove-race"
        try {
            val usage = MyPlanUsage(owner)
            usage.update(7L, 12)
            usage.refresh(listOf(7L, 8L)) {
                usage.remove(7L)
                listOf(PlanUsageSummary(7L, 99), PlanUsageSummary(8L, 3))
            }
            assertEquals(0, usage[7L])
            assertEquals(3, usage[8L])
        } finally {
            ScreenCache.remove(myPlansCacheKey(owner)!! + ":usage")
        }
    }

    @Test
    fun newerDetailSurvivesPendingSummaryAndDeletionDropsOnlyOneCount() = runTest {
        val owner = "usage-test-detail"
        try {
            val usage = MyPlanUsage(owner)
            usage.refresh(listOf(7L, 8L)) {
                usage.update(7L, 9)
                listOf(PlanUsageSummary(7L, 6), PlanUsageSummary(8L, 3))
            }
            assertEquals(9, MyPlanUsage(owner)[7L])
            usage.remove(7L)
            val reopened = MyPlanUsage(owner)
            assertEquals(0, reopened[7L])
            assertEquals(3, reopened[8L])
        } finally {
            ScreenCache.remove(myPlansCacheKey(owner)!! + ":usage")
        }
    }
}
