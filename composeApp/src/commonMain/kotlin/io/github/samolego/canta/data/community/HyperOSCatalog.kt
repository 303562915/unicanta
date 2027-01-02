package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.util.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.serializer

/** Hub 的渲染图与机型 JSON 共用唯一 slug；零售别名不一定等于硬件 codename。 */
const val HYPEROS_HUB_IMAGE_BASE_URL = "https://api.miuier.com/images"

fun hyperOSDeviceImageUrl(codename: String): String =
    "$HYPEROS_HUB_IMAGE_BASE_URL/${codename.trim().lowercase()}.png"

fun hyperOSDeviceImageUrl(device: HyperOSDevice): String =
    hyperOSDeviceImageUrl(hyperOSHubDeviceSlug(device))

internal fun hyperOSHubDeviceSlug(device: HyperOSDevice): String {
    val sourceSlug = runCatching {
        val url = Url(device.sourceUrl)
        if (url.protocol.name == "https" && url.host.equals("api.miuier.com", ignoreCase = true)) {
            Regex("^/api/v3/devices/([A-Za-z0-9_-]+)\\.json$")
                .matchEntire(url.encodedPath)?.groupValues?.get(1)?.lowercase()
        } else null
    }.getOrNull()
    val codename = device.codename.trim().lowercase()
    // Older cached rows used the shared hardware codename even for the K100 retail alias.
    return when {
        codename == "warsaw" && device.deviceName.contains("K100", ignoreCase = true) && (sourceSlug == null || sourceSlug == "warsaw") -> "warsaw_k100"
        else -> sourceSlug ?: codename
    }
}

internal fun isHyperOSMainlandRelease(region: String, version: String): Boolean =
    region.trim().equals("cn", ignoreCase = true) || version.trim().endsWith("CNXM", ignoreCase = true)

/** Keep every retail model that has a China-mainland row; overseas variants do not disqualify it. */
internal fun isHyperOSMainlandDevice(device: HyperOSDevice): Boolean =
    device.regions.any { it.trim().equals("cn", ignoreCase = true) } &&
        device.supports.any {
            it.trim().startsWith("OS", ignoreCase = true) || it.trim().startsWith("HyperOS", ignoreCase = true)
        }

private const val HUB_API_BASE_URL = "https://api.miuier.com/api/v3"
private const val HUB_DEVICES_INDEX_URL = "$HUB_API_BASE_URL/index.json"
private const val HUB_ROMS_INDEX_URL = "$HUB_API_BASE_URL/roms/index.json"
private const val HUB_ROMS_BASE_URL = "$HUB_API_BASE_URL/roms"
private const val HYPEROS_HUB_TIMEOUT_MS = 12_000L
private const val HYPEROS_HUB_CONCURRENCY = 3
private const val HYPEROS_SUMMARY_OS_LIMIT = 4
private val HYPEROS_OS_FILE = Regex("^OS[1-4]$")
private const val HYPEROS_CATALOG_CACHE_KEY = "hyperos.catalog.summaries"
private const val HYPEROS_CATALOG_FETCHED_AT_KEY = "hyperos.catalog.summaries.at"
private const val HYPEROS_CATALOG_TTL_MS = 6 * 60 * 60 * 1000L
private const val HYPEROS_FIRMWARE_TTL_MS = 10 * 60 * 1000L

/** True when the cached Hub summary is missing or older than its automatic refresh window. */
internal fun isHyperOSCatalogStale(nowMillis: Long = currentTimeMillis()): Boolean {
    val cached = ScreenCache.get<List<HyperOSRelease>>(HYPEROS_CATALOG_CACHE_KEY)
    if (cached.isNullOrEmpty()) return true
    val fetchedAt = ScreenCache.get<Long>(HYPEROS_CATALOG_FETCHED_AT_KEY) ?: return true
    return nowMillis - fetchedAt >= HYPEROS_CATALOG_TTL_MS
}

@Serializable
data class HyperOSReleaseDevice(
    val codename: String = "",
    val deviceName: String = "",
    val android: String = "",
    val recovery: String = "",
    val fastboot: String = "",
)

@Serializable
data class HyperOSRelease(
    val id: String,
    val week: String = "",
    val title: String,
    val updateVersion: String,
    val releaseType: String = "stable",
    val releaseDate: String = "",
    val region: String = "",
    val branchName: String = "",
    val description: String = "",
    val sourceUrl: String,
    val devices: List<HyperOSReleaseDevice> = emptyList(),
)

/** Compare version components numerically (100.10 is newer than 100.9). */
internal fun compareHyperOSVersions(left: String, right: String): Int {
    val parts = Regex("\\d+|\\D+")
    val a = parts.findAll(left.trim()).map { it.value }.toList()
    val b = parts.findAll(right.trim()).map { it.value }.toList()
    for (index in 0 until minOf(a.size, b.size)) {
        val x = a[index].toLongOrNull()
        val y = b[index].toLongOrNull()
        val result = if (x != null && y != null) x.compareTo(y) else a[index].compareTo(b[index], ignoreCase = true)
        if (result != 0) return result
    }
    return a.size.compareTo(b.size)
}

internal fun hyperOSReleaseOrder(): Comparator<HyperOSRelease> = Comparator { left, right ->
    val date = left.releaseDate.compareTo(right.releaseDate)
    if (date != 0) date else compareHyperOSVersions(left.updateVersion, right.updateVersion)
}

@Serializable
data class HyperOSDevice(
    val codename: String,
    val deviceName: String,
    val brand: String,
    val sourceUrl: String,
    val series: List<String> = emptyList(),
    val supports: List<String> = emptyList(),
    val android: List<String> = emptyList(),
    val regions: List<String> = emptyList(),
    val launchDate: String = "",
)

@Serializable
private data class HubIndexDevice(
    val device: String = "",
    val codename: String = "",
    val name: HubLocalizedName = HubLocalizedName(),
    val brand: List<String> = emptyList(),
    val series: List<HubSeries> = emptyList(),
    val supports: List<String> = emptyList(),
    val android: List<String> = emptyList(),
    val regions: List<String> = emptyList(),
    val launchDate: String = "",
)

@Serializable
private data class HyperOSFansDeviceIndex(
    val mi: HyperOSFansDeviceGroup = HyperOSFansDeviceGroup(),
    val redmi: HyperOSFansDeviceGroup = HyperOSFansDeviceGroup(),
)

@Serializable
private data class HyperOSFansDeviceGroup(
    val brand: String = "",
    val devices: List<HyperOSFansDevice> = emptyList(),
)

@Serializable
private data class HyperOSFansDevice(
    val code: String = "",
    val image: String = "",
    val name: HubLocalizedName = HubLocalizedName(),
    val series: HubLocalizedName = HubLocalizedName(),
    val supports: List<String> = emptyList(),
    val android: List<String> = emptyList(),
)

private const val HYPEROS_FANS_DEVICE_INDEX_URL = "https://api.miuier.com/api/v2/devices.json"
private const val HYPEROS_FANS_DEVICE_PAGE_BASE_URL = "https://hyperos.fans/zh/devices"

/** Keep only China-device-index codenames; a mainland Redmi alias wins over an overseas Xiaomi T-name. */
internal fun selectHyperOSMainlandModels(
    devices: List<HyperOSDevice>,
    mainlandCodenames: Set<String>,
): List<HyperOSDevice> {
    val redmiCodes = devices.asSequence()
        .filter { it.brand.equals("Redmi", ignoreCase = true) }
        .map { it.codename.lowercase() }
        .toSet()
    val retailNames = mapOf(
        "warsaw" to "REDMI K90 至尊版",
        "warsaw_k100" to "REDMI K100",
        "prague" to "REDMI K90 Max",
        "vermeer" to "Redmi K70",
        "manet" to "Redmi K70 Pro",
        "duchamp" to "REDMI K70E",
        "rothko" to "Redmi K70 至尊版",
    )
    return devices.filter { device ->
        device.codename.lowercase() in mainlandCodenames &&
            !(device.brand.equals("Xiaomi", ignoreCase = true) && device.codename.lowercase() in redmiCodes)
    }.map { device ->
        val codename = device.codename.lowercase()
        val canonicalName = retailNames[codename] ?: device.deviceName
        device.copy(
            deviceName = canonicalName,
            brand = if (codename in retailNames) "Redmi" else device.brand,
            series = if (codename in retailNames) listOf("Redmi K系列") else device.series,
        )
    }.distinctBy { it.codename.lowercase() to it.deviceName }
}

private fun HyperOSFansDevice.toHyperOSDevice(brand: String): HyperOSDevice? {
    val code = code.trim().lowercase()
    if (code.isBlank()) return null
    return HyperOSDevice(
        codename = code,
        deviceName = name.zh.ifBlank { name.en }.ifBlank { code },
        brand = brand,
        sourceUrl = "$HYPEROS_FANS_DEVICE_PAGE_BASE_URL/$code",
        series = listOf(series.zh, series.en).filter(String::isNotBlank).distinct(),
        supports = supports,
        android = android,
        regions = listOf("cn"),
    )
}

@Serializable
private data class HubLocalizedName(val zh: String = "", val en: String = "")

@Serializable
private data class HubSeries(
    val brand: String = "",
    val zh: String = "",
    val en: String = "",
)

@Serializable
private data class HubRomIndexEntry(
    val os: String = "",
)

@Serializable
private data class HubRomRow(
    val os: String = "",
    val bigver: String = "",
    val device: String = "",
    val name: HubLocalizedName = HubLocalizedName(),
    val version: String = "",
    val android: String = "",
    val region: String = "",
    val branchName: HubLocalizedName = HubLocalizedName(),
    val release: String = "",
    val aspatch: String = "",
    val recovery: String = "",
    val fastboot: String = "",
)

private data class SummaryCandidate(
    val osKey: String,
    val deviceKey: String,
    val release: HyperOSRelease,
)

private fun HubIndexDevice.toHyperOSDevice(): HyperOSDevice? {
    val codename = device.trim().ifBlank { this.codename.trim() }
    if (codename.isBlank()) return null
    val name = name.zh.ifBlank { name.en }.ifBlank { codename }
    return HyperOSDevice(
        codename = codename,
        deviceName = name,
        brand = brand.joinToString("/"),
        sourceUrl = "$HUB_API_BASE_URL/devices/${codename}.json",
        series = series.flatMap { listOf(it.zh, it.en, it.brand) }.filter(String::isNotBlank).distinct(),
        supports = supports,
        android = android,
        regions = regions,
        launchDate = launchDate,
    )
}

private fun HubRomRow.toSummary(): SummaryCandidate {
    val mainland = isHyperOSMainlandRelease(region, version)
    val releaseRegion = if (mainland) "cn" else region
    val channelName = branchName.zh.ifBlank { branchName.en }
    val releaseType = when {
        channelName.contains("Beta", ignoreCase = true) || channelName.contains("测试") || version.contains("BETA", ignoreCase = true) -> "beta"
        channelName.contains("开发") || channelName.contains("Dev", ignoreCase = true) || version.endsWith("DEV", ignoreCase = true) -> "dev"
        else -> "stable"
    }
    val description = listOf(
        channelName,
        region.uppercase().takeIf(String::isNotBlank),
        "Android $android".takeIf { android.isNotBlank() },
        "安全补丁 $aspatch".takeIf { aspatch.isNotBlank() },
    ).filterNotNull().filter(String::isNotBlank).distinct().joinToString(" · ")
    val sourceUrl = "$HUB_ROMS_BASE_URL/${os}.json"
    val summary = HyperOSRelease(
        id = "summary:$os:$device:$releaseRegion:$channelName:$version",
        title = listOf(name.zh.ifBlank { name.en }, bigver).filter(String::isNotBlank).joinToString(" · "),
        updateVersion = version,
        releaseType = releaseType,
        releaseDate = release,
        region = releaseRegion,
        branchName = channelName,
        description = description,
        sourceUrl = sourceUrl,
        devices = listOf(HyperOSReleaseDevice(device, name.zh.ifBlank { name.en }, android, recovery, fastboot)),
    )
    return SummaryCandidate(os, device, summary)
}

/** Read-only projection of the Hub dataset synced to the Cloudflare D1 binding. */
class HyperOSCatalogStore(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val identityToken: suspend () -> String = { "" },
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 保存「邮箱 + 关注机型」到边缘 Worker（`/api/v1/hyperos-subscription`，按身份 token 归属）。
     * 失败返回 false，页面只提示保存失败，不影响本机偏好。
     */
    suspend fun saveSubscription(subscription: HyperOSEmailSubscription): Boolean {
        val token = runCatching { identityToken() }.getOrDefault("").trim()
        if (token.isBlank()) return false
        val body = json.encodeToString(
            HyperOSSubscriptionRequest(
                email = subscription.email.trim(),
                codenames = subscription.deviceCodenames.toList(),
                enabled = subscription.enabled,
                weeklyProgress = subscription.weeklyProgress,
                romAnnouncements = subscription.romAnnouncements,
                hyperosGuides = subscription.hyperosGuides,
            ),
        )
        return postSubscription(token, body)
    }

    /** 让 Worker 立刻给这个邮箱发一封测试邮件。 */
    suspend fun sendTestEmail(email: String): Boolean {
        val token = runCatching { identityToken() }.getOrDefault("").trim()
        if (token.isBlank()) return false
        val body = json.encodeToString(
            HyperOSSubscriptionRequest(email = email.trim(), codenames = emptyList(), enabled = false, test = true),
        )
        return postSubscription(token, body)
    }

    /**
     * 读取服务端按身份保存的「邮箱 + 关注机型」，进页面时回填输入框与关注状态。
     * 读不到（离线 / 未绑定身份 / 接口失败）返回 null，调用方保留本机缓存。
     */
    suspend fun subscription(): HyperOSEmailSubscription? {
        val token = runCatching { identityToken() }.getOrDefault("").trim()
        if (token.isBlank()) return null
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/hyperos-subscription") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                }
                if (!response.status.isSuccess()) return@withTimeoutOrNull null
                val subscription = Json.parseToJsonElement(response.bodyAsText()).jsonObject["subscription"]?.jsonObject
                    ?: return@withTimeoutOrNull null
                val codenames = subscription["codenames"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                HyperOSEmailSubscription(
                    email = subscription["email"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    deviceCodenames = codenames.toSet(),
                    enabled = subscription["enabled"]?.jsonPrimitive?.booleanOrNull ?: false,
                    weeklyProgress = subscription["weeklyProgress"]?.jsonPrimitive?.booleanOrNull ?: true,
                    romAnnouncements = subscription["romAnnouncements"]?.jsonPrimitive?.booleanOrNull ?: true,
                    hyperosGuides = subscription["hyperosGuides"]?.jsonPrimitive?.booleanOrNull ?: true,
                )
            }
        }.getOrNull()
    }

    private suspend fun postSubscription(token: String, body: String): Boolean {
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.post("${baseUrl.trimEnd('/')}/api/v1/hyperos-subscription") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(body)
                }
                if (response.status.isSuccess()) {
                    true
                } else {
                    null
                }
            }
        }.getOrNull() ?: false
    }

    suspend fun releases(): List<HyperOSRelease>? {
        val cached = ScreenCache.get<List<HyperOSRelease>>("hyperos.releases")
        val fetched = fetchEdgeList<HyperOSRelease>("releases")
        if (fetched != null) ScreenCache.put("hyperos.releases", fetched)
        return fetched ?: cached
    }

    /** Last successful firmware refresh per hub slug; repeat taps reuse the snapshot instead of refetching. */
    private val firmwareRefreshedAt = mutableMapOf<String, Long>()

    /** Reads the cached firmware synchronously so the detail page can paint before the network answers. */
    fun cachedFirmware(device: HyperOSDevice): List<HyperOSRelease>? = cachedHyperOSFirmware(device)

    /** Loads one device's firmware only when its detail page asks for it. */
    suspend fun firmware(device: HyperOSDevice): List<HyperOSRelease>? {
        val slug = hyperOSHubDeviceSlug(device)
        val refreshedAt = firmwareRefreshedAt[slug]
        if (refreshedAt != null && currentTimeMillis() - refreshedAt in 0L until HYPEROS_FIRMWARE_TTL_MS) {
            cachedHyperOSFirmware(device)?.let { return it }
        }
        val hub = fetchHyperOSFirmware(client, device)
        if (hub != null) {
            firmwareRefreshedAt[slug] = currentTimeMillis()
            return hub
        }
        val cached = cachedHyperOSFirmware(device)
        if (cached != null) return cached
        val fallback = releases()
            ?.filter { release -> isHyperOSMainlandRelease(release.region, release.updateVersion) }
            ?.filter { release ->
                release.devices.any { row ->
                    val rowDevice = device.copy(codename = row.codename, deviceName = row.deviceName, sourceUrl = "")
                    hyperOSHubDeviceSlug(rowDevice) == slug ||
                        (slug == "warsaw_k100" && row.codename.equals("warsaw", ignoreCase = true) &&
                            row.deviceName.contains("K100", ignoreCase = true))
                }
            }
            ?.sortedWith(
                compareBy<HyperOSRelease> {
                    when (it.releaseType.lowercase()) {
                        "stable" -> 0
                        "beta" -> 1
                        "dev" -> 2
                        else -> 3
                    }
                }.thenByDescending { it.releaseDate }.thenByDescending { it.updateVersion },
            )
        if (fallback != null) firmwareRefreshedAt[slug] = currentTimeMillis()
        return fallback
    }

    /**
     * Reads the first four HyperOS ROM files (OS4..OS1) and keeps one newest Mainland row
     * per device/channel within each OS generation. This is intentionally independent of
     * the bounded D1 projection, so older devices such as Mi 10 remain discoverable.
     */
    suspend fun catalogSummaries(forceRefresh: Boolean = false): List<HyperOSRelease>? {
        val cached = ScreenCache.get<List<HyperOSRelease>>("hyperos.catalog.summaries")
            ?.filter { isHyperOSMainlandRelease(it.region, it.updateVersion) }
        if (!forceRefresh && !cached.isNullOrEmpty()) return cached
        if (forceRefresh) ScreenCache.remove(HYPEROS_CATALOG_CACHE_KEY)
        val fetched = withContext(Dispatchers.Default) {
            runCatching {
                val index = fetchHub<List<HubRomIndexEntry>>(HUB_ROMS_INDEX_URL) ?: return@runCatching null
                val osFiles = index.asSequence().map { it.os.trim() }
                    .filter { it.matches(HYPEROS_OS_FILE) }
                    .take(HYPEROS_SUMMARY_OS_LIMIT)
                    .toList()
                if (osFiles.isEmpty()) return@runCatching null
                val osRows = osFiles.chunked(HYPEROS_HUB_CONCURRENCY).flatMap { chunk ->
                    coroutineScope {
                        chunk.map { os ->
                            async { fetchHub<List<HubRomRow>>("$HUB_ROMS_BASE_URL/$os.json") }
                        }.awaitAll()
                    }
                }
                if (osRows.any { it == null }) return@runCatching null
                val rows = osRows.filterNotNull().flatten()
                rows.asSequence()
                    .filter { it.os.matches(HYPEROS_OS_FILE) && it.device.isNotBlank() && it.version.isNotBlank() }
                    .filter { isHyperOSMainlandRelease(it.region, it.version) }
                    .map { it.toSummary() }
                    .groupBy { "${it.osKey}|${it.deviceKey}|${it.release.region}|${it.release.branchName}" }
                    .values
                    .mapNotNull { candidates -> candidates.maxWithOrNull(Comparator<SummaryCandidate> { a, b -> hyperOSReleaseOrder().compare(a.release, b.release) })?.release }
                    .sortedWith(compareByDescending<HyperOSRelease> { it.releaseDate }.thenBy { it.updateVersion })
            }.getOrNull()
        }
        if (fetched != null && fetched.isNotEmpty()) {
            ScreenCache.put(HYPEROS_CATALOG_CACHE_KEY, fetched)
            ScreenCache.put(HYPEROS_CATALOG_FETCHED_AT_KEY, currentTimeMillis())
        }
        val result = fetched?.takeIf { it.isNotEmpty() }
            ?: releases()?.filter { isHyperOSMainlandRelease(it.region, it.updateVersion) }?.takeIf { it.isNotEmpty() }
            ?: cached?.takeIf { it.isNotEmpty() }
        // A forced refresh removes the old disk entry before fetching; persist the stale fallback again
        // so a transient upstream failure does not erase the offline snapshot after process restart.
        if (forceRefresh && !result.isNullOrEmpty()) ScreenCache.put(HYPEROS_CATALOG_CACHE_KEY, result)
        return result
    }

    suspend fun devices(): List<HyperOSDevice>? {
        val cached = ScreenCache.get<List<HyperOSDevice>>("hyperos.devices.v2.cn")
            ?.filter { isHyperOSMainlandDevice(it) }
        val selected = runCatching {
            // hyperos.fans supplies the official Xiaomi/Redmi retail names and series; the existing
            // CN ROM index gates every item so overseas-only 14T/K90 variants never enter the UI.
            val retail = fetchHub<HyperOSFansDeviceIndex>(HYPEROS_FANS_DEVICE_INDEX_URL)
                ?: return@runCatching null
            val mainlandRows = fetchHub<List<HubIndexDevice>>(HUB_DEVICES_INDEX_URL)
                ?: return@runCatching null
            val mainlandCodes = mainlandRows.asSequence()
                .filter { row ->
                    val device = row.toHyperOSDevice() ?: return@filter false
                    isHyperOSMainlandDevice(device)
                }
                .map { it.device.trim().ifBlank { it.codename.trim() }.lowercase() }
                .toMutableSet()
            // HyperOS.fans exposes K100 under its own slug; older v3 snapshots only list warsaw.
            if (mainlandRows.any { it.device.equals("warsaw", true) } &&
                (retail.mi.devices + retail.redmi.devices).any { it.code.equals("warsaw_k100", true) }
            ) mainlandCodes += "warsaw_k100"
            if (mainlandCodes.isEmpty()) return@runCatching null
            val retailDevices = retail.mi.devices.mapNotNull { it.toHyperOSDevice("Xiaomi") } +
                retail.redmi.devices.mapNotNull { it.toHyperOSDevice("Redmi") }
            val retailCodes = retailDevices.map { it.codename.lowercase() }.toSet()
            // v2 sometimes lags v3 (e.g. 小米 18); keep CN devices absent from v2 with v3 names.
            val v3OnlyDevices = mainlandRows
                .filter { row -> row.device.trim().ifBlank { row.codename.trim() }.lowercase() !in retailCodes }
                .mapNotNull { it.toHyperOSDevice() }
                .filter(::isHyperOSMainlandDevice)
            selectHyperOSMainlandModels(
                devices = retailDevices + v3OnlyDevices,
                mainlandCodenames = mainlandCodes,
            ).takeIf { it.isNotEmpty() }
        }.getOrNull()
        if (selected != null) {
            ScreenCache.put("hyperos.devices.v2.cn", selected)
            return selected
        }
        return cached?.takeIf { it.isNotEmpty() }
    }

    private suspend inline fun <reified T> fetchHub(url: String): T? = runCatching {
        withTimeoutOrNull(HYPEROS_HUB_TIMEOUT_MS) {
            // Hub payloads are multi-megabyte; decode them away from the Compose main thread.
            withContext(Dispatchers.Default) {
                val response = client.get(url)
                if (!response.status.isSuccess()) return@withContext null
                json.decodeFromString<T>(response.bodyAsText())
            }
        }
    }.getOrNull()

    private suspend inline fun <reified T> fetchEdgeList(type: String): List<T>? = runCatching {
        withTimeoutOrNull(HYPEROS_HUB_TIMEOUT_MS) {
            withContext(Dispatchers.Default) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/hyperos-catalog?type=$type")
                if (!response.status.isSuccess()) return@withContext null
                val items = Json.parseToJsonElement(extractItems(response.bodyAsText()))
                json.decodeFromJsonElement(
                    kotlinx.serialization.builtins.ListSerializer(serializer<T>()),
                    items,
                )
            }
        }
    }.getOrNull()

    private fun extractItems(body: String): String {
        val root = Json.parseToJsonElement(body).jsonObject
        return root["items"]?.jsonArray?.toString() ?: "[]"
    }
}

@Serializable
internal data class HyperOSSubscriptionRequest(
    val email: String,
    val codenames: List<String>,
    val enabled: Boolean = true,
    val test: Boolean = false,
    val weeklyProgress: Boolean = true,
    val romAnnouncements: Boolean = true,
    val hyperosGuides: Boolean = true,
)
