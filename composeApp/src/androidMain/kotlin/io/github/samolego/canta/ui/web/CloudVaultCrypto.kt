package io.github.samolego.canta.ui.web

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 云端备份用的对称加密。
 *
 * 密钥由当前身份 token 派生（SHA-256，固定前缀），AES-GCM 随机 IV；服务端只看到密文。
 * 同一身份（同一个 token，用恢复码找回的也是原 token）换设备后仍能解开。
 */
internal object CloudVaultCrypto {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128

    fun encrypt(plain: String, token: String): String? {
        if (token.isEmpty()) return null
        return runCatching {
            val iv = ByteArray(IV_SIZE).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, keyOf(token), GCMParameterSpec(TAG_BITS, iv))
            val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val blob = ByteArray(IV_SIZE + ciphertext.size)
            System.arraycopy(iv, 0, blob, 0, IV_SIZE)
            System.arraycopy(ciphertext, 0, blob, IV_SIZE, ciphertext.size)
            Base64.encodeToString(blob, Base64.NO_WRAP)
        }.getOrNull()
    }

    fun decrypt(blob: String, token: String): String? {
        if (token.isEmpty() || blob.isEmpty()) return null
        return runCatching {
            val bytes = Base64.decode(blob, Base64.NO_WRAP)
            if (bytes.size <= IV_SIZE) return@runCatching null
            val iv = bytes.copyOfRange(0, IV_SIZE)
            val ciphertext = bytes.copyOfRange(IV_SIZE, bytes.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, keyOf(token), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun keyOf(token: String): SecretKeySpec {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(("unicanta-browser-vault-v1:" + token).toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }
}
