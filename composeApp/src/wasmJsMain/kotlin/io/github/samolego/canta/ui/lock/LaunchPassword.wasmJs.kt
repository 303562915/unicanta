package io.github.samolego.canta.ui.lock

import org.kotlincrypto.hash.sha2.SHA256
import kotlin.random.Random

/** Wasm fallback: salted iterative SHA-256 chain, never a bare password digest. */
internal actual fun platformPasswordDerive(password: String, salt: ByteArray, iterations: Int): ByteArray {
    var current = SHA256().digest(salt + password.encodeToByteArray())
    repeat(iterations.coerceAtLeast(1) - 1) { current = SHA256().digest(current) }
    return current
}

internal actual fun platformSecureRandomBytes(bytes: ByteArray) {
    Random.nextBytes(bytes)
}
