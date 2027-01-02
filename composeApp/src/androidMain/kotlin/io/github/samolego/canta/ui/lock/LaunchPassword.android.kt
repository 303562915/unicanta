package io.github.samolego.canta.ui.lock

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Android Keystore wrapper for the salted PBKDF2 verifier (the password is never persisted). */
internal object AndroidLaunchPasswordProtector {
    private const val KEY_ALIAS = "unicanta.launch-password-verifier.v1"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PREFIX = "keystore-aesgcm-v1\$"
    private const val TAG_BITS = 128

    @Volatile
    private var appContext: Context? = null

    /** Attach the app context once; encryption errors fall back to the compatible salted verifier. */
    fun attach(context: Context) {
        appContext = context.applicationContext
        LaunchPassword.installVerifierProtector(::protect, ::unwrap)
    }

    private fun protect(verifier: String): String? = runCatching {
        if (appContext == null) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val nonce = cipher.iv ?: return null
        val encrypted = cipher.doFinal(verifier.encodeToByteArray())
        "$PREFIX${nonce.toHex()}\$${encrypted.toHex()}"
    }.getOrNull()

    private fun unwrap(wrapped: String): String? = runCatching {
        if (appContext == null || !wrapped.startsWith(PREFIX)) return null
        val payload = wrapped.removePrefix(PREFIX).split('$')
        if (payload.size != 2) return null
        val nonce = payload[0].hexToBytesOrNull() ?: return null
        val ciphertext = payload[1].hexToBytesOrNull() ?: return null
        if (nonce.size != 12 || ciphertext.size < 16) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.doFinal(ciphertext).decodeToString()
    }.getOrNull()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun ByteArray.toHex(): String = joinToString("") { byte ->
        (byte.toInt() and 0xff).toString(16).padStart(2, '0')
    }

    private fun String.hexToBytesOrNull(): ByteArray? {
        if (length % 2 != 0 || any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
        return ByteArray(length / 2) { i -> substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
}
