package io.github.samolego.canta.ui.lock

import org.kotlincrypto.hash.sha2.SHA256
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** JVM/Android PBKDF2-HMAC-SHA256 derivation for launch-password verifiers. */
internal actual fun platformPasswordDerive(password: String, salt: ByteArray, iterations: Int): ByteArray {
    return try {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } catch (_: Throwable) {
        // Conservative fallback for constrained JVM runtimes; still salted and iterative.
        var current = SHA256().digest(salt + password.encodeToByteArray())
        repeat(iterations.coerceAtLeast(1) - 1) { current = SHA256().digest(current) }
        current
    }
}

internal actual fun platformSecureRandomBytes(bytes: ByteArray) {
    SecureRandom().nextBytes(bytes)
}
