package io.github.samolego.canta.ui.screen

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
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
}
