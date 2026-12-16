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

        if (line.trim() == HEALTH_SERVICE_START) {
            inHealthBlock = true
            return
        }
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
        )
    }
}
