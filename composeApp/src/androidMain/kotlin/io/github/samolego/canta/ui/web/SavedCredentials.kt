package io.github.samolego.canta.ui.web

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 某个站点（按 host）保存的登录账号密码。 */
internal data class BrowserCredential(
    val host: String,
    val username: String,
    val password: String,
)

/**
 * 应用内浏览器的本地账号密码库。
 *
 * - 按 host 分开存；同一个 host 的登录页才会自动填。
 * - AES-GCM 加密后写进 SharedPreferences，密钥在 Android Keystore 里（不可导出）。
 * - 只在本机，不上传。
 */
internal object CredentialStore {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "unicanta_in_app_browser_credentials"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PREFS = "in_app_browser_credentials"

    fun get(context: Context, host: String): BrowserCredential? {
        val normalized = normalizeHost(host) ?: return null
        val blob = prefs(context).getString(normalized, null) ?: return null
        return runCatching {
            val json = JSONObject(decrypt(blob))
            BrowserCredential(
                host = normalized,
                username = json.optString("username"),
                password = json.optString("password"),
            )
        }.getOrNull()
    }

    fun save(context: Context, credential: BrowserCredential): Boolean {
        val normalized = normalizeHost(credential.host) ?: return false
        if (credential.password.isEmpty()) return false
        return runCatching {
            val json = JSONObject()
                .put("username", credential.username)
                .put("password", credential.password)
                .toString()
            prefs(context).edit().putString(normalized, encrypt(json)).apply()
            true
        }.getOrDefault(false)
    }

    fun remove(context: Context, host: String) {
        val normalized = normalizeHost(host) ?: return
        prefs(context).edit().remove(normalized).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun normalizeHost(host: String): String? {
        val cleaned = host.trim().lowercase().removePrefix("www.")
        return cleaned.takeIf { it.isNotEmpty() }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val blob = ByteArray(1 + iv.size + ciphertext.size)
        blob[0] = iv.size.toByte()
        System.arraycopy(iv, 0, blob, 1, iv.size)
        System.arraycopy(ciphertext, 0, blob, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(blob, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val blob = Base64.decode(encoded, Base64.NO_WRAP)
        val ivSize = blob[0].toInt()
        val iv = blob.copyOfRange(1, 1 + ivSize)
        val ciphertext = blob.copyOfRange(1 + ivSize, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }
}
