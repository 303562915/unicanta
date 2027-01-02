package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.core.UpdateDownload
import io.github.samolego.canta.core.UpdateDownloadFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ApkRoutesTest {
    @Test fun stallAndSlowTransferAreDifferent() {
        val watch = ApkRouteWatch()
        assertFalse(watch.shouldSwitch(2999, 0, 0))
        assertTrue(watch.shouldSwitch(3000, 0, 0))
        val slow = ApkRouteWatch()
        for (i in 1L..5L) assertFalse(slow.shouldSwitch(i * 1000, i * 102400, 10000000))
        assertTrue(slow.shouldSwitch(6000, 614400, 10000000))
    }

    @Test fun resumedBytesAreNotSpeedAndCompletedFilesAreNotStalled() {
        val watch = ApkRouteWatch()
        assertFalse(watch.shouldSwitch(100, 5000000, 10000000))
        assertTrue(watch.shouldSwitch(3100, 5000000, 10000000))
        assertFalse(watch.shouldSwitch(9000, 10000000, 10000000))
    }

    @Test fun fastRouteMovesFirstWithoutDroppingFallbacks() {
        assertEquals(listOf("direct", "mirror", "proxy"), prioritizeApkRoute(listOf("mirror", "proxy", "direct"), "direct"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun preferredReachableRouteWinsWithinItsPriorityWindow() = runTest {
        val urls = listOf("direct", "proxy", "mirror")
        val routes = raceApkRoutes(urls) { url ->
            delay(if (url == "direct") 300L else 50L)
            true
        }
        assertEquals(urls, routes)
        assertEquals(300L, testScheduler.currentTime)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun hangingPreferredRouteOnlyDelaysReachableBackupForPriorityWindow() = runTest {
        val cancelled = mutableSetOf<String>()
        val routes = raceApkRoutes(listOf("direct", "proxy", "mirror")) { url ->
            if (url == "proxy") {
                delay(50L)
                true
            } else {
                try {
                    awaitCancellation()
                } finally {
                    cancelled += url
                }
            }
        }
        assertEquals(listOf("proxy", "direct", "mirror"), routes)
        assertEquals(450L, testScheduler.currentTime)
        assertEquals(setOf("direct", "mirror"), cancelled)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun priorityWindowStartsWhenTheFirstBackupBecomesReachable() = runTest {
        val urls = listOf("direct", "proxy")
        val routes = raceApkRoutes(urls) { url ->
            delay(if (url == "direct") 700L else 500L)
            true
        }
        assertEquals(urls, routes)
        assertEquals(700L, testScheduler.currentTime)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun reachableBackupSurvivesTheOverallProbeDeadline() = runTest {
        val routes = raceApkRoutes(listOf("direct", "proxy")) { url ->
            if (url == "proxy") {
                delay(2900L)
                true
            } else {
                awaitCancellation()
            }
        }
        assertEquals(listOf("proxy", "direct"), routes)
        assertEquals(3000L, testScheduler.currentTime)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun failedPreferredRouteReleasesItsPriorityWindowImmediately() = runTest {
        val routes = raceApkRoutes(listOf("direct", "proxy")) { url ->
            delay(if (url == "direct") 25L else 50L)
            url == "proxy"
        }
        assertEquals(listOf("proxy", "direct"), routes)
        assertEquals(50L, testScheduler.currentTime)
    }

    @Test fun noReachableProbeKeepsOriginalRouteOrder() = runTest {
        val urls = listOf("direct", "proxy", "mirror")
        assertEquals(urls, raceApkRoutes(urls) { false })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun probeBudgetIncludesPriorityWindowAndCancelsAllProbes() = runTest {
        val urls = listOf("direct", "proxy", "mirror")
        val cancelled = mutableSetOf<String>()
        val routes = raceApkRoutes(urls) { url ->
            try {
                awaitCancellation()
            } finally {
                cancelled += url
            }
        }
        assertEquals(urls, routes)
        assertEquals(3000L, testScheduler.currentTime)
        assertEquals(urls.toSet(), cancelled)
    }

    @Test fun cancellingRouteRaceWaitsForProbeCleanup() = runTest {
        val urls = listOf("direct", "proxy")
        val started = mutableSetOf<String>()
        val cancelled = mutableSetOf<String>()
        val allStarted = CompletableDeferred<Unit>()
        val result = async {
            raceApkRoutes(urls) { url ->
                started += url
                if (started.size == urls.size) allStarted.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        delay(25L)
                        cancelled += url
                    }
                }
            }
        }
        allStarted.await()
        result.cancelAndJoin()
        assertEquals(urls.toSet(), cancelled)
    }

    @Test fun lateManualClickCannotOverrideAutomaticSwitchDuringTransferCleanup() = runTest {
        assertSwitchWinner(ApkRouteSwitch.AUTO, ApkRouteSwitch.MANUAL)
    }

    @Test fun lateAutomaticSignalCannotOverrideManualSwitchDuringTransferCleanup() = runTest {
        assertSwitchWinner(ApkRouteSwitch.MANUAL, ApkRouteSwitch.AUTO)
    }

    private suspend fun assertSwitchWinner(first: ApkRouteSwitch, late: ApkRouteSwitch) = coroutineScope {
        val signal = CompletableDeferred<ApkRouteSwitch>()
        val started = CompletableDeferred<Unit>()
        val cleaning = CompletableDeferred<Unit>()
        val releaseCleanup = CompletableDeferred<Unit>()
        val result = async {
            runApkRoute(signal, MutableStateFlow(0L to 0L), autoSwitch = false) {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        cleaning.complete(Unit)
                        releaseCleanup.await()
                    }
                }
            }
        }
        started.await()
        try {
            assertTrue(signal.complete(first))
            cleaning.await()
            assertFalse(result.isCompleted)
            assertFalse(signal.complete(late))
        } finally {
            releaseCleanup.complete(Unit)
        }
        assertEquals(ApkRouteResult.Switched(first), result.await())
    }

    @Test fun unsupportedPlatformDoesNotProbeOrStartAnyRoute() = runTest {
        val routes = prepareApkRoutes(supported = false, urls = listOf("mirror", "direct")) {
            error("Unsupported platforms must not probe routes")
        }
        assertEquals(ApkRoutePlan.Unsupported, routes)
    }

    @Test fun supportedPlatformKeepsProbedRouteOrder() = runTest {
        val routes = prepareApkRoutes(supported = true, urls = listOf("mirror", "direct")) {
            assertEquals(listOf("mirror", "direct"), it)
            listOf("direct", "mirror")
        }
        assertEquals(ApkRoutePlan.Ready(listOf("direct", "mirror")), routes)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun autoCancelledZeroByteSourceIsRetriedAfterBackupFailure() = runTest {
        val queue = ApkRouteQueue(listOf("A", "B"))
        val attempts = mutableListOf<ApkRouteAttempt>()
        val completed = UpdateDownload.Done("fake.apk")
        var result: UpdateDownload? = null
        while (true) {
            val attempt = queue.next() ?: break
            attempts += attempt
            val signal = CompletableDeferred<ApkRouteSwitch>()
            val progress = MutableStateFlow(0L to 0L)
            when (val outcome = runApkRoute(signal, progress, attempt.autoSwitch, testScheduler.timeSource) {
                if (attempt.url == "B") UpdateDownload.Failed(UpdateDownloadFailure.NETWORK) else {
                    delay(4000)
                    progress.value = 1L to 1L
                    completed
                }
            }) {
                is ApkRouteResult.Switched -> {
                    assertEquals(ApkRouteSwitch.AUTO, outcome.cause)
                    assertEquals(0L, progress.value.first)
                    queue.switched(attempt, outcome.cause)
                }
                is ApkRouteResult.Finished -> if (outcome.download is UpdateDownload.Done) {
                    result = outcome.download
                    break
                }
            }
        }
        assertEquals(completed, result)
        assertEquals(listOf(ApkRouteAttempt("A", true), ApkRouteAttempt("B", true), ApkRouteAttempt("A", false)), attempts)
        assertEquals(null, queue.next())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun stalledLastNewSourceDoesNotBlockEarlierSourceRetry() = runTest {
        val queue = ApkRouteQueue(listOf("mirror", "direct"))
        val attempts = mutableListOf<ApkRouteAttempt>()
        val completed = UpdateDownload.Done("fake.apk")
        var result: UpdateDownload? = null
        withTimeout(11000L) {
            while (true) {
                val attempt = queue.next() ?: break
                attempts += attempt
                val signal = CompletableDeferred<ApkRouteSwitch>()
                val progress = MutableStateFlow(0L to 0L)
                when (val outcome = runApkRoute(signal, progress, attempt.autoSwitch, testScheduler.timeSource) {
                    if (attempt.url == "direct") awaitCancellation()
                    delay(4000)
                    progress.value = 1L to 1L
                    completed
                }) {
                    is ApkRouteResult.Switched -> {
                        assertEquals(ApkRouteSwitch.AUTO, outcome.cause)
                        queue.switched(attempt, outcome.cause)
                    }
                    is ApkRouteResult.Finished -> {
                        result = outcome.download
                        break
                    }
                }
            }
        }
        assertEquals(completed, result)
        assertEquals(listOf(ApkRouteAttempt("mirror", true), ApkRouteAttempt("direct", true), ApkRouteAttempt("mirror", false)), attempts)
        assertEquals(ApkRouteAttempt("direct", false), queue.next())
        assertEquals(null, queue.next())
    }

    @Test fun lastNewSourceWithoutSkippedAlternativesGetsFullAttempt() {
        val queue = ApkRouteQueue(listOf("failed", "remaining"))
        assertEquals(ApkRouteAttempt("failed", true), queue.next())
        assertEquals(ApkRouteAttempt("remaining", false), queue.next())
        assertEquals(null, queue.next())
        assertEquals(ApkRouteAttempt("only", false), ApkRouteQueue(listOf("only")).next())
    }

    @Test fun allSkippedSourcesGetOneFullRetryAndManualCanRevisit() {
        val queue = ApkRouteQueue(listOf("A", "B", "C"))
        for (url in listOf("A", "B", "C")) {
            val attempt = checkNotNull(queue.next())
            assertEquals(ApkRouteAttempt(url, true), attempt)
            queue.switched(attempt, ApkRouteSwitch.AUTO)
        }
        for (url in listOf("A", "B", "C")) {
            val attempt = checkNotNull(queue.next())
            assertEquals(ApkRouteAttempt(url, false), attempt)
            queue.switched(attempt, ApkRouteSwitch.AUTO)
        }
        assertEquals(null, queue.next())
        queue.switched(ApkRouteAttempt("C", false), ApkRouteSwitch.MANUAL)
        assertEquals(ApkRouteAttempt("A", false), queue.next())
        assertEquals(ApkRouteAttempt("B", false), queue.next())
        assertEquals(null, queue.next())
    }
}
