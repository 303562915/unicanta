package io.github.samolego.canta.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InstallAttemptTest {
    @Test
    fun explicitUserCancellationEndsTheWholeAttempt() {
        val report = "root：Permission denied\nShizuku·临时目录：Failure [INSTALL_FAILED_USER_RESTRICTED: Install canceled by user]"
        assertTrue(InstallAttempt.refused(report).cancelledByUser)
        assertTrue(InstallAttempt.refused(report.replace("canceled", "cancelled")).cancelledByUser)
        assertTrue(
            InstallAttempt.refused(
                "Failure [INSTALL_FAILED_USER_RESTRICTED: User rejected permissions]",
            ).cancelledByUser,
        )
    }

    @Test
    fun policyRefusalAndInstallerHandoffAreNotUserCancellation() {
        assertFalse(InstallAttempt.refused("Failure [INSTALL_FAILED_USER_RESTRICTED: Invalid apk]").cancelledByUser)
        assertFalse(InstallAttempt.refused("INSTALL_FAILED_UPDATE_INCOMPATIBLE").cancelledByUser)
        assertFalse(InstallAttempt.handedTo("InstallerX").cancelledByUser)
        assertFalse(InstallAttempt.Success.cancelledByUser)
    }
}
