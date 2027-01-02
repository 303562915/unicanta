package io.github.samolego.canta.ui.web

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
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
    /** 网站页面标题，用于区分只显示域名的登录项。 */
    val siteTitle: String = "",
    /** WebView 从站点收到的 favicon（48×48 PNG 的 base64），与密码一起本地/云端加密保存。 */
    val faviconBase64: String = "",
)

/**
 * 应用内浏览器的本地账号密码库。
 *
 * - 按 host 分开存；同一个 host 的登录页才会自动填。
 * - AES-GCM 加密后写进 SharedPreferences，密钥在 Android Keystore 里（不可导出）。
 * - 默认只在本机；用户点「云备份」时整份列表再经 [CloudVaultCrypto] 加密后上传。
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
                siteTitle = json.optString("siteTitle"),
                faviconBase64 = json.optString("favicon"),
            )
        }.getOrNull()
    }

    fun save(context: Context, credential: BrowserCredential): Boolean {
        val normalized = normalizeHost(credential.host) ?: return false
        if (credential.password.isEmpty()) return false
        return runCatching {
            val existing = get(context, normalized)
            val existingIcon = existing?.faviconBase64.orEmpty()
            val saved = credential.copy(
                host = normalized,
                siteTitle = credential.siteTitle,
                faviconBase64 = credential.faviconBase64.ifBlank { existingIcon },
            )
            val json = JSONObject()
                .put("username", saved.username)
                .put("password", saved.password)
                .put("siteTitle", saved.siteTitle)
                .put("favicon", saved.faviconBase64)
                .toString()
            prefs(context).edit().putString(normalized, encrypt(json)).apply()
            true
        }.getOrDefault(false)
    }

    fun remove(context: Context, host: String) {
        val normalized = normalizeHost(host) ?: return
        prefs(context).edit().remove(normalized).apply()
    }

    /** 本机全部已保存的账号密码，按 host 排序。 */
    fun all(context: Context): List<BrowserCredential> =
        prefs(context).all.keys
            .mapNotNull { get(context, it) }
            .sortedBy { it.host }

    /** 把从云端恢复出来的条目合并进本机（同 host 覆盖），返回本次写入的条数。 */
    fun merge(context: Context, incoming: List<BrowserCredential>): Int {
        var count = 0
        incoming.forEach { credential ->
            val existing = get(context, credential.host)
            val merged = credential.copy(
                siteTitle = credential.siteTitle.ifBlank { existing?.siteTitle.orEmpty() },
            )
            if (save(context, merged)) count++
        }
        return count
    }

    /** 明文 JSON 数组，供云备份加密前 / 手动复制用。 */
    fun toJson(credentials: List<BrowserCredential>): String {
        val array = JSONArray()
        credentials.forEach { credential ->
            array.put(
                JSONObject()
                    .put("host", credential.host)
                    .put("username", credential.username)
                    .put("password", credential.password)
                    .put("siteTitle", credential.siteTitle)
                    .put("favicon", credential.faviconBase64),
            )
        }
        return array.toString()
    }

    /** 解析 [toJson] 的产物；格式不对返回 null。 */
    fun fromJson(raw: String): List<BrowserCredential>? = runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val host = normalizeHost(item.optString("host")) ?: continue
                val password = item.optString("password")
                if (password.isEmpty()) continue
                add(
                    BrowserCredential(
                        host = host,
                        username = item.optString("username"),
                        password = password,
                        siteTitle = item.optString("siteTitle"),
                        faviconBase64 = item.optString("favicon"),
                    ),
                )
            }
        }
    }.getOrNull()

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

/** 从 Google 密码管理器导出的 CSV 中解析出的网站账号。 */
internal data class BrowserCredentialImport(
    val credentials: List<BrowserCredential>,
    val skipped: Int,
)

/**
 * 解析 Google 密码管理器的 CSV 导出（通常列为 name,url,username,password,note）。
 * 只接收 http/https 网站记录，跳过 android:// 应用凭据、空密码和无法识别域名的行。
 */
internal fun parseGooglePasswordCsv(raw: String): BrowserCredentialImport {
    val records = parseCsvRecords(raw.removePrefix("\uFEFF"))
    if (records.isEmpty()) return BrowserCredentialImport(emptyList(), 0)
    val header = records.first().map { it.trim().lowercase() }
    val urlIndex = header.indexOfFirst { it == "url" || it == "website" || it == "site" }
    val passwordIndex = header.indexOfFirst { it == "password" }
    val hasHeader = urlIndex >= 0 && passwordIndex >= 0
    val usernameIndex = if (hasHeader) header.indexOfFirst { it == "username" || it == "user" || it == "login" } else 2
    val nameIndex = if (hasHeader) header.indexOfFirst { it == "name" || it == "title" } else 0
    val rows = if (hasHeader) records.drop(1) else records
    var skipped = 0
    val byHost = LinkedHashMap<String, BrowserCredential>()
    rows.forEach { row ->
        if (row.all { it.isBlank() }) return@forEach
        val url = row.getOrNull(if (hasHeader) urlIndex else 1)?.trim().orEmpty()
        val password = row.getOrNull(if (hasHeader) passwordIndex else 3).orEmpty()
        val host = importedWebHost(url)
        if (host == null || password.isEmpty()) {
            skipped++
            return@forEach
        }
        val username = row.getOrNull(if (hasHeader) usernameIndex else 2)?.trim().orEmpty()
        val siteTitle = row.getOrNull(if (hasHeader) nameIndex else 0)?.trim().orEmpty()
        byHost[host] = BrowserCredential(
            host = host,
            username = username,
            password = password,
            siteTitle = siteTitle.ifBlank { host },
        )
    }
    return BrowserCredentialImport(byHost.values.toList(), skipped)
}

private fun importedWebHost(url: String): String? {
    val uri = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
    return uri.host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotBlank() }
}

/** 支持带引号、逗号和换行字段的标准 CSV 解析。 */
private fun parseCsvRecords(text: String): List<List<String>> {
    val records = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val field = StringBuilder()
    var inQuotes = false
    var index = 0
    while (index < text.length) {
        val char = text[index]
        if (inQuotes) {
            if (char == '"') {
                if (index + 1 < text.length && text[index + 1] == '"') {
                    field.append('"')
                    index += 2
                } else {
                    inQuotes = false
                    index++
                }
            } else {
                field.append(char)
                index++
            }
            continue
        }
        when (char) {
            '"' -> {
                inQuotes = true
                index++
            }
            ',' -> {
                row.add(field.toString())
                field.clear()
                index++
            }
            '\r' -> {
                if (index + 1 < text.length && text[index + 1] == '\n') index++
                row.add(field.toString())
                field.clear()
                records.add(row)
                row = mutableListOf()
                index++
            }
            '\n' -> {
                row.add(field.toString())
                field.clear()
                records.add(row)
                row = mutableListOf()
                index++
            }
            else -> {
                field.append(char)
                index++
            }
        }
    }
    if (field.isNotEmpty() || row.isNotEmpty()) {
        row.add(field.toString())
        records.add(row)
    }
    return records
}
