package io.github.samolego.canta.ui.lock

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LaunchUnlockTest {
    @Test
    fun patternRequiresUniqueFixedOrder() {
        assertTrue(LaunchPattern.isValid("1234"))
        assertTrue(LaunchPattern.matches("1234", "1234"))
        assertFalse(LaunchPattern.isValid("1123"))
        assertFalse(LaunchPattern.matches("1234", "1243"))
    }

    @Test
    fun passwordVerifierIsSaltedAndRejectsLegacySha256() {
        val verifier = LaunchPassword.hash("correct-horse", ByteArray(16) { it.toByte() })
        assertTrue(verifier.startsWith("pbkdf2-sha256\$100000\$"))
        assertTrue(LaunchPassword.matches("correct-horse", verifier))
        assertFalse(LaunchPassword.matches("wrong-horse", verifier))
        assertFalse(LaunchPassword.isValidVerifier("0".repeat(64)))
    }

    @Test
    fun malformedOptInConfigFallsBackToLegacy() {
        val config = launchUnlockConfigOf("password", "", "legacy-hash")
        assertTrue(config.mode == LaunchUnlockMode.Legacy)
    }
}
