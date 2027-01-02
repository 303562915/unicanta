package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val HUB_DEVICE_BASE_URL = "https://api.miuier.com/api/v3/devices"
private const val HUB_REQUEST_TIMEOUT_MS = 12_000L

private val hubJson = Json { ignoreUnknownKeys = true }

private fun hyperOSFirmwareCacheKey(device: HyperOSDevice): String =
    "hyperos.firmware.${hyperOSHubDeviceSlug(device)}"

/** Reads the firmware snapshot stored for this device without touching the network. */
internal fun cachedHyperOSFirmware(device: HyperOSDevice): List<HyperOSRelease>? {
    // Hub's supports list uses OS1/OS2… for HyperOS. Older devices exposing only Vxx support
    // have no HyperOS firmware history to fetch; this also keeps pre-Mi 10 rows empty.
    if (device.supports.none { it.startsWith("OS") || it.startsWith("HyperOS", ignoreCase = true) }) return emptyList()
    return ScreenCache.get<List<HyperOSRelease>>(hyperOSFirmwareCacheKey(device))
        ?.filter { isHyperOSMainlandRelease(it.region, it.updateVersion) }
}

/** Downloads and parses one device's firmware file; null means the refresh failed. */
internal suspend fun fetchHyperOSFirmware(client: HttpClient, device: HyperOSDevice): List<HyperOSRelease>? {
    if (device.supports.none { it.startsWith("OS") || it.startsWith("HyperOS", ignoreCase = true) }) return emptyList()

    val slug = hyperOSHubDeviceSlug(device)
    val cacheKey = hyperOSFirmwareCacheKey(device)
    val sourceUrl = "$HUB_DEVICE_BASE_URL/$slug.json"

    val fetched = runCatching {
        withTimeoutOrNull(HUB_REQUEST_TIMEOUT_MS) {
            // These device files can be large; parsing them off the Compose main thread keeps taps responsive.
            withContext(Dispatchers.Default) {
                val response = client.get(sourceUrl)
                if (!response.status.isSuccess()) return@withContext null
                val hubDevice = hubJson.decodeFromString<HubDevice>(response.bodyAsText())
                hubDevice.toFirmwareReleases(device, sourceUrl)
            }
        }
    }.getOrNull()

    if (fetched != null) ScreenCache.put(cacheKey, fetched)
    return fetched
}

/**
 * Fetches firmware only for the selected device. The keyed snapshot keeps detail navigation offline-friendly
 * and avoids making catalogue-row requests; callers should invoke this when opening a device detail.
 *
 * Callers that want to paint before the network answers can read [cachedHyperOSFirmware] first and let this
 * refresh replace it when the response arrives.
 */
internal suspend fun loadHyperOSFirmware(client: HttpClient, device: HyperOSDevice): List<HyperOSRelease>? =
    fetchHyperOSFirmware(client, device) ?: cachedHyperOSFirmware(device)

private fun HubDevice.toFirmwareReleases(device: HyperOSDevice, sourceUrl: String): List<HyperOSRelease> =
    branches.asSequence()
        .filter { it.show != "0" }
        .flatMap { branch ->
            val type = branch.firmwareReleaseType()
            branch.roms.asSequence()
                // Keep HyperOS firmware, not the older MIUI history which is also present in Hub device files.
                .filter { it.os.startsWith("OS") && it.bigver.startsWith("HyperOS") }
                .filter { it.miui.isNotBlank() }
                .filter { isHyperOSMainlandRelease(branch.region, it.miui) || branch.tags.tag.equals("CNXM", ignoreCase = true) }
                .map { rom ->
                    val mainland = isHyperOSMainlandRelease(branch.region, rom.miui) || branch.tags.tag.equals("CNXM", ignoreCase = true)
                    FirmwareCandidate(
                        priority = when {
                            type == "stable" && mainland -> 0
                            type == "stable" -> 1
                            type == "beta" && mainland -> 2
                            type == "beta" -> 3
                            type == "dev" && mainland -> 4
                            else -> 5
                        },
                        release = HyperOSRelease(
                            id = "${branch.id.ifBlank { branch.tags.branch }}:$type:${rom.miui}",
                            title = listOf(branch.name.zh, rom.bigver).filter(String::isNotBlank).joinToString(" · "),
                            updateVersion = rom.miui,
                            releaseType = type,
                            releaseDate = rom.release,
                            region = if (mainland) "cn" else branch.region,
                            branchName = branch.name.zh.ifBlank { branch.name.en },
                            description = listOf(
                                branch.name.zh,
                                branch.region.uppercase().takeIf(String::isNotBlank),
                                branch.tags.tag.takeIf(String::isNotBlank),
                                "Android ${rom.android}".takeIf { rom.android.isNotBlank() },
                                "安全补丁 ${rom.aspatch}".takeIf { rom.aspatch.isNotBlank() },
                            ).filterNotNull().filter(String::isNotBlank).distinct().joinToString(" · "),
                            sourceUrl = sourceUrl,
                            devices = listOf(
                                HyperOSReleaseDevice(
                                    codename = device.codename,
                                    deviceName = device.deviceName,
                                    android = rom.android,
                                    recovery = rom.recovery,
                                    fastboot = rom.fastboot,
                                ),
                            ),
                        ),
                    )
                }
        }
        .distinctBy { it.release.id }
        .sortedWith(compareBy<FirmwareCandidate> { it.priority }.then(Comparator { a, b -> hyperOSReleaseOrder().compare(b.release, a.release) }))
        .map { it.release }
        .toList()

private fun HubBranch.firmwareReleaseType(): String {
    val label = name.zh.ifBlank { name.en }
    return when {
        label.contains("Beta", ignoreCase = true) || label.contains("测试") || tags.branch.endsWith("B") -> "beta"
        label.contains("开发") || label.contains("Dev", ignoreCase = true) || tags.branch.contains("Dev", ignoreCase = true) -> "dev"
        label.contains("正式版") || label.contains("Stable", true) || tags.branch.endsWith("O") -> "stable"
        else -> "other"
    }
}

private data class FirmwareCandidate(val priority: Int, val release: HyperOSRelease)

@Serializable
private data class HubDevice(val branches: List<HubBranch> = emptyList())

@Serializable
private data class HubBranch(
    val id: String = "",
    val name: HubFirmwareLocalizedName = HubFirmwareLocalizedName(),
    val region: String = "",
    val tags: HubBranchTags = HubBranchTags(),
    val show: String = "1",
    val roms: List<HubRom> = emptyList(),
)

@Serializable
private data class HubFirmwareLocalizedName(val zh: String = "", val en: String = "")

@Serializable
private data class HubBranchTags(val branch: String = "", val tag: String = "")

@Serializable
private data class HubRom(
    val miui: String = "",
    val os: String = "",
    val bigver: String = "",
    val android: String = "",
    val release: String = "",
    val aspatch: String = "",
    val recovery: String = "",
    val fastboot: String = "",
)
