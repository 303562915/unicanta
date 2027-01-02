package io.github.samolego.canta.data.battery

import io.github.samolego.canta.data.community.EDGE_API_BASE_URL
import io.github.samolego.canta.data.community.EdgeWrite
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt
import kotlin.time.ExperimentalTime

/**
 * 小米 bugreport 里解析出的一组电池数据。
 *
 * 字段名与 Ozx-68102/XiaomiLog2Battery 的 `ANALYSIS_RESULTS_FIELDS` 一致（同一套正则、同一套幂等键），
 * 服务器 `battery_reports` 表也按同名列存。
 */
@Serializable
data class BatteryRecord(
    val log_capture_time: Long,
    val estimated_battery_capacity: Int,
    val last_learned_battery_capacity: Int,
    val min_learned_battery_capacity: Int,
    val max_learned_battery_capacity: Int,
    val phone_brand: String,
    val nickname: String,
    val system_version: String,
    val design_capacity: Int,
    val cycle_count: Int,
    val hardware_capacity: Int,
    val market_name: String = "",
    val screen_vendor: String = "",
    val screen_size: String = "",
    val memory_size_gb: Int = 0,
    val memory_vendor: String = "",
    val storage_size_gb: Int = 0,
    val storage_vendor: String = "",
    val storage_model: String = "",
    val storage_health_a: String = "",
    val storage_health_b: String = "",
) {
    /**
     * 参考项目 visualizer 的「当前容量」：已学习容量三项 + 硬件满充容量的平均（不含预估）。
     * 健康度 = 当前容量 / 设计容量 × 100。
     */
    val averageCapacity: Double
        get() = (last_learned_battery_capacity + min_learned_battery_capacity +
            max_learned_battery_capacity + hardware_capacity) / 4.0

    val healthPercent: Double
        get() = if (design_capacity > 0) (averageCapacity / design_capacity * 100.0).coerceAtLeast(0.0) else 0.0
}

/** 刚解析/上传的一条记录也能直接拿详情页来画（id / created_at 由服务器补齐前先留默认值）。 */
fun BatteryRecord.toHistoryRow(): BatteryHistoryRow = BatteryHistoryRow(
    log_capture_time = log_capture_time,
    estimated_battery_capacity = estimated_battery_capacity,
    last_learned_battery_capacity = last_learned_battery_capacity,
    min_learned_battery_capacity = min_learned_battery_capacity,
    max_learned_battery_capacity = max_learned_battery_capacity,
    phone_brand = phone_brand,
    nickname = nickname,
    system_version = system_version,
    design_capacity = design_capacity,
    cycle_count = cycle_count,
    hardware_capacity = hardware_capacity,
    market_name = market_name,
    screen_vendor = screen_vendor,
    screen_size = screen_size,
    memory_size_gb = memory_size_gb,
    memory_vendor = memory_vendor,
    storage_size_gb = storage_size_gb,
    storage_vendor = storage_vendor,
    storage_model = storage_model,
    storage_health_a = storage_health_a,
    storage_health_b = storage_health_b,
)

/** 服务器返回的一条历史记录（比上传多 id / created_at / updated_at）。 */
@Serializable
data class BatteryHistoryRow(
    val id: Long = 0,
    val log_capture_time: Long = 0,
    val estimated_battery_capacity: Int = 0,
    val last_learned_battery_capacity: Int = 0,
    val min_learned_battery_capacity: Int = 0,
    val max_learned_battery_capacity: Int = 0,
    val phone_brand: String = "",
    val nickname: String = "",
    val system_version: String = "",
    val design_capacity: Int = 0,
    val cycle_count: Int = 0,
    val hardware_capacity: Int = 0,
    val market_name: String = "",
    val screen_vendor: String = "",
    val screen_size: String = "",
    val memory_size_gb: Int = 0,
    val memory_vendor: String = "",
    val storage_size_gb: Int = 0,
    val storage_vendor: String = "",
    val storage_model: String = "",
    val storage_health_a: String = "",
    val storage_health_b: String = "",
    val created_at: String = "",
    val updated_at: String = "",
) {
    val averageCapacity: Double
        get() = (last_learned_battery_capacity + min_learned_battery_capacity +
            max_learned_battery_capacity + hardware_capacity) / 4.0

    val healthPercent: Double
        get() = if (design_capacity > 0) (averageCapacity / design_capacity * 100.0).coerceAtLeast(0.0) else 0.0
}

@Serializable
private data class BatteryUploadRequest(val v: Int = 1, val record: BatteryRecord)

@Serializable
private data class BatteryHistoryResponse(val records: List<BatteryHistoryRow> = emptyList())

@Serializable
private data class BatteryErrorResponse(val error: String = "")

/** 「我的排名」：同机型 + 相近循环（±10%，至少 ±100 次）的报告里的统计与我最近 50 份。 */
@Serializable
data class BatteryRanking(
    val model: String = "",
    val phone_brand: String = "",
    val cycle_count: Int = 0,
    val cycle_min: Int = 0,
    val cycle_max: Int = 0,
    val my_health: Double = 0.0,
    val total: Int = 0,
    val average_health: Double = 0.0,
    val rank: Int = 0,
    val beat_percent: Double = 0.0,
    val recent: List<BatteryHistoryRow> = emptyList(),
)

/** 上传与历史记录。身份是请求头里的 token，归属由服务端按 token 解析出的 user_id 决定。 */
class BatteryHealthStore(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val identityToken: suspend () -> String? = { null },
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val edgeWrite = EdgeWrite(client, baseUrl)
    private val base = baseUrl.trim().trimEnd('/')

    /** 最近一次操作的失败原因：`no_identity` / `network` / `bad_response`；成功为 null。 */
    var lastError: String? = null
        private set

    private suspend fun token(): String? {
        val raw = try {
            identityToken()?.trim().orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
        return raw.takeIf { it.isNotEmpty() }
    }

    suspend fun upload(record: BatteryRecord): Boolean {
        lastError = null
        val proof = token()
        if (proof == null) {
            lastError = "no_identity"
            return false
        }
        val body = json.encodeToString(BatteryUploadRequest(record = record))
        val answer = edgeWrite.postJson("/api/v1/battery-reports", body, proof)
        if (answer == null) {
            lastError = "network"
            return false
        }
        return true
    }

    /** 自己的历史记录，新的在前；拿不到返回 null 并把原因写进 [lastError]。 */
    suspend fun history(limit: Int = 100): List<BatteryHistoryRow>? {
        lastError = null
        val proof = token()
        if (proof == null) {
            lastError = "no_identity"
            return null
        }
        val text = try {
            withTimeoutOrNull(10_000L) {
                val response = client.get("$base/api/v1/battery-reports?limit=$limit") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                    header("X-Canta-Token", proof)
                }
                if (response.status.isSuccess()) response.bodyAsText() else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (text.isNullOrBlank()) {
            lastError = "network"
            return null
        }
        val decoded = runCatching { json.decodeFromString<BatteryHistoryResponse>(text) }.getOrNull()
        if (decoded == null) {
            lastError = "bad_response"
            return null
        }
        return decoded.records
    }

    /**
     * 我的排名：服务端取这个身份最近一条报告，在「同机型 + 相近循环」里排名。
     * 还没有任何报告时 `lastError = "no_report"` 并返回 null。
     */
    suspend fun ranking(): BatteryRanking? {
        lastError = null
        val proof = token()
        if (proof == null) {
            lastError = "no_identity"
            return null
        }
        val pair = try {
            withTimeoutOrNull(10_000L) {
                val response = client.get("$base/api/v1/battery-ranking") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                    header("X-Canta-Token", proof)
                }
                when {
                    response.status.value == 404 -> Pair(404, response.bodyAsText())
                    response.status.isSuccess() -> Pair(200, response.bodyAsText())
                    else -> Pair(response.status.value, "")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (pair == null) {
            lastError = "network"
            return null
        }
        if (pair.first == 404) {
            // 只有后端明确回 `{"error":"no_report"}` 才是「还没测过」；路由没部署等 404 不算。
            val error = runCatching { json.decodeFromString<BatteryErrorResponse>(pair.second).error }.getOrNull()
            lastError = if (error == "no_report") "no_report" else "bad_response"
            return null
        }
        if (pair.first != 200 || pair.second.isBlank()) {
            lastError = "network"
            return null
        }
        val decoded = runCatching { json.decodeFromString<BatteryRanking>(pair.second) }.getOrNull()
        if (decoded == null) {
            lastError = "bad_response"
            return null
        }
        return decoded
    }
}

private val TIMESTAMP_LINE = Regex("^== dumpstate: (\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})")
private val TIMEZONE_LINE = Regex("^\\[persist\\.sys\\.timezone]: \\[(.*?)]")
private val FINGERPRINT_LINE = Regex("Build fingerprint: '([^']+)'")
private val CAPACITY_LINE = Regex(
    "(Estimated battery capacity|Last learned battery capacity|Min learned battery capacity|Max learned battery capacity):\\s*([\\d.]+)\\s*mAh",
)
private val DESIGN_CAPACITY_LINE = Regex("batteryFullChargeDesignCapacityUah:\\s*(\\d+)")
private val CYCLE_LINE = Regex("cycle count:\\s*(\\d+)")
private val FULL_CHARGE_LINE = Regex("Full charge:\\s*(\\d+)")
private val FINGERPRINT_DETAILS = Regex("([^/]+):\\d+/\\S+/([^:]+(?:\\.[^/]+)+)(?=:)")

private const val HEALTH_SERVICE_START = "DUMP OF SERVICE android.hardware.health.IHealth/default:"
private const val HEALTH_INFO_START = "getHealthInfo -> HealthInfo{"

private const val CAP_ESTIMATED = "Estimated battery capacity"
private const val CAP_LAST_LEARNED = "Last learned battery capacity"
private const val CAP_MIN_LEARNED = "Min learned battery capacity"
private const val CAP_MAX_LEARNED = "Max learned battery capacity"
private val STORAGE_SIZE_PATTERN = Regex("(?i)\\b(\\d{2,4})\\s*(GB|GiB)\\b")
private val SCREEN_SIZE_PATTERN = Regex("(?i)(\\d(?:\\.\\d+)?)\\s*(?:inches|inch|英寸|\\\")")
private val BRACKET_PROPERTY_PATTERN = Regex("^\\s*\\[([^]]+)]\\s*:\\s*\\[(.*?)]")
private val UFS_MV_PATTERN = Regex("(?i)^U:\\s*0x[0-9a-f]+\\s+(\\d+)\\s+([A-Z0-9][A-Z0-9 _-]{5,80})$")
private val UFS_HEALTH_PATTERN = Regex("(?i)bDeviceLifeTimeEst([AB])\\s*=\\s*0x([0-9a-f]+)")
private val DISPLAY_VIEWPORT_PATTERN = Regex("(?i)xDpi=([0-9.]+), yDpi=([0-9.]+),.*?physicalFrame=Rect\\(0, 0 - (\\d+), (\\d+)\\)")
private val DISPLAY_DEVICE_INFO_PATTERN = Regex("(?i)DisplayDeviceInfo\\{.*?,\\s*(\\d+)\\s*x\\s*(\\d+),.*?density\\s+\\d+,\\s*([0-9.]+)\\s*x\\s*([0-9.]+)\\s*dpi")
private val WEAR_A_PATTERN = Regex("(?i)(?:^|[ ,，])A\\s*([0-9.]+\\s*%\\s*(?:[~–—-]\\s*[0-9.]+\\s*%)?)")
private val WEAR_B_PATTERN = Regex("(?i)(?:^|[ ,，])B\\s*([0-9.]+\\s*%\\s*(?:[~–—-]\\s*[0-9.]+\\s*%)?)")

/** First matching colon-delimited key/value property from bugreport text. */
private fun propertyValue(line: String): String? = line.substringAfter(':', "").trim().takeIf { it.isNotEmpty() }

private fun memoryVendorOf(value: String): String {
    val upper = value.uppercase()
    return when {
        "MICRON" in upper -> "Micron"
        "SAMSUNG" in upper && "CSOT" in upper -> "Samsung (CSOT)"
        "SAMSUNG" in upper -> "Samsung"
        "SK HYNIX" in upper || "HYNIX" in upper -> "SK hynix"
        "KINGSTON" in upper -> "Kingston"
        "YMTC" in upper -> "YMTC"
        "KIOXIA" in upper || "TOSHIBA" in upper -> "Kioxia"
        "SANDISK" in upper || Regex("\\bWD\\b").containsMatchIn(upper) -> "Western Digital"
        else -> ""
    }
}

/**
 * Hardware metadata that Xiaomi's health mini-program shows beside battery measurements.
 * Values not present in a dump stay blank/zero; no device inventory is queried outside the file.
 */
@Serializable
data class BatteryDeviceDetails(
    val marketName: String = "",
    val screenVendor: String = "",
    val screenSize: String = "",
    val memorySizeGb: Int = 0,
    val memoryVendor: String = "",
    val storageSizeGb: Int = 0,
    val storageVendor: String = "",
    val storageModel: String = "",
    val storageHealthA: String = "",
    val storageHealthB: String = "",
)

/**
 * 逐行喂入 bugreport 文本，结束时产出 [BatteryRecord]；字段口径逐条照抄参考项目
 * `src/analysis/parser.py`（缺失任意一个字段就返回 null）。
 */
@OptIn(ExperimentalTime::class)
class BatteryLogParser {
    private var captureTimeRaw: String? = null
    private var timezoneName: String? = null
    private var fingerprint: String? = null
    private val capacities = mutableMapOf<String, Int>()
    private var designCapacity: Int? = null
    private var hardwareCapacity: Int? = null
    private var cycleCount: Int? = null
    private var marketName = ""
    private var screenVendor = ""
    private var screenSize = ""
    private var memorySizeGb = 0
    private var memoryVendor = ""
    private var storageSizeGb = 0
    private var storageVendor = ""
    private var storageModel = ""
    private var storageHealthA = ""
    private var storageHealthB = ""
    private val seenHardwareKeys = mutableSetOf<String>()
    private var lastHardwareSection = ""
    private var inUfsHealthDescriptor = false
    private var inUfsCapacity = false
    private var inHealthBlock = false
    private var healthBlockClosed = false

    fun feed(line: String) {
        if (captureTimeRaw == null) TIMESTAMP_LINE.find(line)?.let { captureTimeRaw = it.groupValues[1] }
        if (timezoneName == null) TIMEZONE_LINE.find(line)?.let { timezoneName = it.groupValues[1].trim() }
        if (fingerprint == null) FINGERPRINT_LINE.find(line)?.let { fingerprint = it.groupValues[1] }

        CAPACITY_LINE.find(line)?.let { match ->
            val key = match.groupValues[1]
            val value = match.groupValues[2].toDoubleOrNull()?.toInt()
            // 与参考项目 `re.search` 一致：整份日志里只认第一次出现。
            if (value != null && key !in capacities) capacities[key] = value
        }
        if (designCapacity == null) {
            DESIGN_CAPACITY_LINE.find(line)?.let { match ->
                match.groupValues[1].toLongOrNull()?.let { designCapacity = (it / 1000L).toInt() }
            }
        }

        val normalizedLine = line.trim()
        if (normalizedLine.startsWith("------ UFS health desc (")) inUfsHealthDescriptor = true
        else if (inUfsHealthDescriptor && (normalizedLine.startsWith("------ ") || normalizedLine.startsWith("*** Error dumping"))) {
            inUfsHealthDescriptor = false
        }
        if (normalizedLine.startsWith("------ UFS capacity (")) inUfsCapacity = true
        else if (inUfsCapacity && (normalizedLine.startsWith("------ ") || normalizedLine.startsWith("*** Error dumping"))) {
            inUfsCapacity = false
        }
        if (inUfsCapacity && storageSizeGb == 0 && normalizedLine.startsWith("0x")) {
            normalizedLine.toLongOrNull(16)?.let { blocks ->
                // This Qualcomm raw_device_capacity node reports 512-byte logical blocks.
                storageSizeGb = (blocks * 512.0 / 1_000_000_000.0).roundToInt()
            }
        }
        if (lastHardwareSection == "display" && screenSize.isBlank()) {
            DISPLAY_VIEWPORT_PATTERN.find(line)?.let { match ->
                val xDpi = match.groupValues[1].toDoubleOrNull()
                val yDpi = match.groupValues[2].toDoubleOrNull()
                val width = match.groupValues[3].toDoubleOrNull()
                val height = match.groupValues[4].toDoubleOrNull()
                if (xDpi != null && yDpi != null && xDpi > 0 && yDpi > 0 && width != null && height != null) {
                    val diagonalInches = kotlin.math.sqrt((width / xDpi) * (width / xDpi) + (height / yDpi) * (height / yDpi))
                    screenSize = "${(diagonalInches * 10).roundToInt() / 10.0} inch"
                }
            }
        }
        if (lastHardwareSection == "display" && screenSize.isBlank()) {
            DISPLAY_DEVICE_INFO_PATTERN.find(line)?.let { match ->
                val width = match.groupValues[1].toDoubleOrNull()
                val height = match.groupValues[2].toDoubleOrNull()
                val xDpi = match.groupValues[3].toDoubleOrNull()
                val yDpi = match.groupValues[4].toDoubleOrNull()
                if (width != null && height != null && xDpi != null && yDpi != null && xDpi > 0 && yDpi > 0) {
                    val diagonalInches = kotlin.math.sqrt((width / xDpi) * (width / xDpi) + (height / yDpi) * (height / yDpi))
                    screenSize = "${(diagonalInches * 10).roundToInt() / 10.0} inch"
                }
            }
        }
        if (line.trimStart().startsWith("DUMP OF SERVICE ")) {
            seenHardwareKeys.clear()
            if (line.trim() == HEALTH_SERVICE_START) {
                lastHardwareSection = "battery"
                inHealthBlock = true
                return
            }
            val section = line.trim().removePrefix("DUMP OF SERVICE ").substringBefore(':').lowercase()
            lastHardwareSection = when {
                section.contains("display") || section.contains("screen") -> "display"
                section.contains("meminfo") || section.contains("memory") -> "memory"
                section.contains("storage") || section.contains("ufs") || section.contains("vold") -> "storage"
                else -> "other"
            }
            inHealthBlock = false
            return
        }
        readHardwareField(line)
        if (inHealthBlock) {
            if (line.trimStart().startsWith(HEALTH_INFO_START)) {
                inHealthBlock = false
                healthBlockClosed = true
                return
            }
            if (cycleCount == null) {
                CYCLE_LINE.find(line)?.let { match ->
                    match.groupValues[1].toLongOrNull()?.let { cycleCount = it.toInt() }
                }
            }
            if (hardwareCapacity == null) {
                FULL_CHARGE_LINE.find(line)?.let { match ->
                    match.groupValues[1].toLongOrNull()?.let { hardwareCapacity = (it / 1000L).toInt() }
                }
            }
        }
    }

    private fun captureWear(value: String) {
        if (storageHealthA.isBlank()) storageHealthA = WEAR_A_PATTERN.find(value)?.groupValues?.getOrNull(1).orEmpty()
        if (storageHealthB.isBlank()) storageHealthB = WEAR_B_PATTERN.find(value)?.groupValues?.getOrNull(1).orEmpty()
    }

    /** Parse only bounded, first-seen hardware values from the user-selected bugreport. */
    private fun readHardwareField(line: String) {
        val normalizedLine = line.trim()
        if (inUfsHealthDescriptor) {
            UFS_HEALTH_PATTERN.find(line)?.let { match ->
                val estimate = match.groupValues[2].toIntOrNull(16)
                val range = when {
                    estimate == null -> ""
                    estimate == 0 -> "0%~10%"
                    estimate >= 0x0B -> ">100%"
                    else -> "${(estimate - 1) * 10}%~${estimate * 10}%"
                }
                when (match.groupValues[1].uppercase()) {
                    "A" -> if (storageHealthA.isBlank()) storageHealthA = range
                    "B" -> if (storageHealthB.isBlank()) storageHealthB = range
                }
            }
        }
        if (normalizedLine.startsWith("U: ")) UFS_MV_PATTERN.matchEntire(normalizedLine)?.let { match ->
            if (storageSizeGb == 0) storageSizeGb = match.groupValues[1].toIntOrNull() ?: 0
            if (storageModel.isBlank()) storageModel = match.groupValues[2].trim().take(100)
        }
        val bracket = BRACKET_PROPERTY_PATTERN.find(line)
        val key = bracket?.groupValues?.getOrNull(1)?.trim()?.lowercase()
            ?: line.substringBefore(':', "").trim().lowercase()
        if (key.isEmpty() || key in seenHardwareKeys) return
        val value = bracket?.groupValues?.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
            ?: propertyValue(line)
            ?: return
        seenHardwareKeys += key

        when {
            key in setOf("ro.product.marketname", "ro.oplus.market.name", "ro.vivo.market.name", "persist.private.device_name") -> marketName = value.take(80)
            key == "memtotal" || key == "total ram" -> {
                val kb = Regex("[0-9,]+\\s*k", RegexOption.IGNORE_CASE).find(value)?.value
                    ?.replace(Regex("[^0-9]"), "")?.toLongOrNull()
                if (kb != null && memorySizeGb == 0) {
                    val gib = kb / 1024.0 / 1024.0
                    val commonSizes = listOf(2, 3, 4, 6, 8, 12, 16, 18, 24, 32)
                    commonSizes.minByOrNull { kotlin.math.abs(it - gib) }?.let { memorySizeGb = it }
                }
            }
            key == "ro.vendor.display.type" && value.contains("oled", ignoreCase = true) -> screenVendor = "OLED"
            lastHardwareSection == "display" && key in setOf("screen", "display", "panel") -> {
                val size = SCREEN_SIZE_PATTERN.find(value)?.groupValues?.getOrNull(1)
                val vendor = listOf("Samsung (CSOT)", "Samsung", "CSOT", "Tianma", "BOE", "Visionox", "Everdisplay")
                    .firstOrNull { value.contains(it, ignoreCase = true) }
                if (vendor != null) screenVendor = vendor
                if (size != null) screenSize = "$size inch"
            }
            lastHardwareSection == "display" && key in setOf("screen size", "screen diagonal", "diagonal size", "logical display sizes", "physical size") -> {
                val size = SCREEN_SIZE_PATTERN.find(value)?.groupValues?.getOrNull(1)
                screenSize = size?.let { "$it inch" } ?: value.take(40)
            }
            lastHardwareSection in setOf("", "display", "memory", "storage", "other") && key == "ro.vendor.display.type" -> {
                if (value.contains("oled", ignoreCase = true)) screenVendor = "OLED"
                else if (value.contains("lcd", ignoreCase = true)) screenVendor = "LCD"
            }
            lastHardwareSection == "display" && key.contains("ro.vendor.display") -> {
                SCREEN_SIZE_PATTERN.find(value)?.groupValues?.getOrNull(1)?.let { screenSize = "$it inch" }
                val vendor = listOf("Samsung (CSOT)", "Samsung", "CSOT", "Tianma", "BOE", "Visionox", "Everdisplay")
                    .firstOrNull { value.contains(it, ignoreCase = true) }
                if (vendor != null) screenVendor = vendor
            }
            lastHardwareSection == "display" && key in setOf("screen vendor", "display vendor", "panelinfo") -> {
                val vendor = listOf("Samsung (CSOT)", "Samsung", "CSOT", "Tianma", "BOE", "Visionox", "Everdisplay")
                    .firstOrNull { value.contains(it, ignoreCase = true) }
                if (vendor != null) screenVendor = vendor
            }
            lastHardwareSection == "memory" && (key.contains("memory") || key.contains("ram")) -> {
                val size = STORAGE_SIZE_PATTERN.find(value)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val vendor = memoryVendorOf(value)
                if (size != null && memorySizeGb == 0) memorySizeGb = size
                if (vendor.isNotBlank() && memoryVendor.isBlank()) memoryVendor = vendor.take(40)
            }
            lastHardwareSection == "memory" && key.contains("ddr") && key.contains("size") -> {
                STORAGE_SIZE_PATTERN.find(value)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { memorySizeGb = it }
            }
            lastHardwareSection == "memory" && key.contains("ddr") && key.contains("vendor") -> {
                memoryVendorOf(value).takeIf { it.isNotBlank() }?.let { memoryVendor = it.take(40) }
            }
            lastHardwareSection == "storage" && key in setOf("ufs", "storage", "internal storage", "flash storage") -> {
                val size = STORAGE_SIZE_PATTERN.find(value)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (size != null && storageSizeGb == 0) storageSizeGb = size
                val vendor = memoryVendorOf(value)
                val hasModelSignal = size != null && vendor.isNotBlank()
                val hasModelLikeToken = value.any(Char::isDigit) && value.length in 8..100 &&
                    !WEAR_A_PATTERN.containsMatchIn(value) && !WEAR_B_PATTERN.containsMatchIn(value)
                if (storageModel.isBlank() && hasModelSignal && hasModelLikeToken) storageModel = value.take(100)
                if (vendor.isNotBlank() && storageVendor.isBlank()) storageVendor = vendor
                captureWear(value)
            }
            lastHardwareSection == "storage" && key.contains("ufs") && key.contains("size") -> {
                STORAGE_SIZE_PATTERN.find(value)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { storageSizeGb = it }
                captureWear(value)
            }
            lastHardwareSection == "storage" && key.contains("ufs") && (key.contains("vendor") || key.contains("manufacturer")) -> {
                memoryVendorOf(value).takeIf { it.isNotBlank() }?.let { storageVendor = it }
            }
            lastHardwareSection == "storage" && key.contains("ufs") && key.contains("model") &&
                value.length in 8..100 && value.any(Char::isDigit) -> storageModel = value.take(100)
            lastHardwareSection == "storage" && (key.contains("wear") || key.contains("health") || key.contains("life")) -> captureWear(value)
        }
    }

    fun finish(): BatteryRecord? {
        if (!healthBlockClosed) return null
        val timeRaw = captureTimeRaw ?: return null
        val zone = timezoneName ?: return null
        val fp = fingerprint ?: return null
        val estimated = capacities[CAP_ESTIMATED] ?: return null
        val lastLearned = capacities[CAP_LAST_LEARNED] ?: return null
        val minLearned = capacities[CAP_MIN_LEARNED] ?: return null
        val maxLearned = capacities[CAP_MAX_LEARNED] ?: return null
        val design = designCapacity ?: return null
        val hardware = hardwareCapacity ?: return null
        val cycles = cycleCount ?: return null

        val epoch = runCatching {
            LocalDateTime.parse(timeRaw.replace(' ', 'T'))
                .toInstant(TimeZone.of(zone))
                .toEpochMilliseconds() / 1000L
        }.getOrNull() ?: return null

        val brand = fp.substringBefore("/")
        val details = FINGERPRINT_DETAILS.find(fp) ?: return null
        val nickname = details.groupValues[1]
        val rawSystem = details.groupValues[2]
        val systemVersion = if (rawSystem.startsWith("V816")) {
            "OS1." + rawSystem.substringAfter(".", "")
        } else {
            rawSystem
        }
        if (brand.isBlank() || nickname.isBlank() || systemVersion.isBlank()) return null

        return BatteryRecord(
            log_capture_time = epoch,
            estimated_battery_capacity = estimated,
            last_learned_battery_capacity = lastLearned,
            min_learned_battery_capacity = minLearned,
            max_learned_battery_capacity = maxLearned,
            phone_brand = brand,
            nickname = nickname,
            system_version = systemVersion,
            design_capacity = design,
            cycle_count = cycles,
            hardware_capacity = hardware,
            market_name = marketName,
            screen_vendor = screenVendor,
            screen_size = screenSize,
            memory_size_gb = memorySizeGb,
            memory_vendor = memoryVendor,
            storage_size_gb = storageSizeGb,
            storage_vendor = storageVendor,
            storage_model = storageModel,
            storage_health_a = storageHealthA,
            storage_health_b = storageHealthB,
        )
    }
}
