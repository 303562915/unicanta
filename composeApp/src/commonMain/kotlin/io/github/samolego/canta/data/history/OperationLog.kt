package io.github.samolego.canta.data.history

import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.data.app.PackageSnapshot
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Instant

/**
 * What Canta did to a package. The first two remove and put back; the last two freeze and
 * unfreeze, which is the same intent with a reachable way out — the package is still there, so
 * undoing needs no copy of it.
 */
@Serializable
enum class OperationKind { UNINSTALL, REINSTALL, DISABLE, ENABLE }

/**
 * One operation on one package, as it happened: what was done, to which app, when, whether it
 * worked, and which batch it belonged to.
 *
 * A batch is one tap on the action button: [batchId] is the moment it started and [batchSize] how
 * many apps were in it, so a log read weeks later still shows "3 of the 8 I removed that evening".
 */
@Serializable
data class OperationRecord(
    /** Epoch milliseconds of the operation. */
    val timestamp: Long,
    val kind: OperationKind,
    val packageName: String,
    /** Display name of the app at the moment of the operation; the package may be gone by now. */
    val label: String,
    val success: Boolean,
    /** The handler's own words when it failed; empty on success. */
    val message: String = "",
    /**
     * What the failure means, in the user's language, worked out from the status code and
     * [message] at the moment it happened. Empty on success, and empty for records written
     * before this was added — the row falls back to [message] for those.
     */
    val reason: String = "",
    /** What to try next, when there is something worth trying. */
    val advice: String = "",
    /**
     * The package as it was before the operation: version, installer, first install time. Only
     * uninstalls carry one — that is the direction where knowing what was there matters — and
     * records written before snapshots existed simply have none.
     */
    val snapshot: PackageSnapshot? = null,
    val batchId: Long = 0L,
    val batchIndex: Int = 0,
    val batchSize: Int = 1,
    /** An updated system app was rolled back to its factory version instead of removed. */
    val resetToFactory: Boolean = false,
    /** Model/ROM of the phone, so records from two devices don't get mixed up. */
    val device: String = "",
    /** Android user the package was removed for, when the platform has that choice. */
    val user: Int? = null,
)

/**
 * The batch that was running when the app last stopped, kept beside the log in the same blob: a
 * resume needs both the packages that never got an answer and what the batch was doing to them.
 *
 * The kind is stored by name rather than by ordinal so a record written by a newer build cannot be
 * misread as a different operation: an unknown name falls back to [OperationKind.UNINSTALL], which
 * is also what a blob written before this field existed means — those versions only ever
 * remembered uninstall batches.
 */
@Serializable
private data class PendingBatchBlob(
    val packages: List<String> = emptyList(),
    val startedAt: Long = 0L,
    val kind: String = "",
) {
    /** The batch as a candidate, or null when nothing is pending. */
    fun candidate(): ResumeCandidate? {
        if (packages.isEmpty() || startedAt <= 0) return null
        return ResumeCandidate(
            packages = packages,
            startedAt = startedAt,
            kind = runCatching { OperationKind.valueOf(kind) }.getOrDefault(OperationKind.UNINSTALL),
        )
    }

    companion object {
        fun of(packages: List<String>, startedAt: Long, kind: OperationKind) =
            PendingBatchBlob(packages = packages, startedAt = startedAt, kind = kind.name)

        /** Anything still undecided: a batch that was answered in full, or one never started. */
        val NONE = PendingBatchBlob()
    }
}

@Serializable
private data class OperationLogBlob(
    val records: List<OperationRecord> = emptyList(),
    val pendingByUser: Map<String, PendingBatchBlob> = emptyMap(),
    val pending: PendingBatchBlob? = null,
)

/**
 * The record of everything Canta uninstalled or put back: shown on the records tab and mirrored
 * to a CSV the user can pull out of the device by themselves (Download/Canta on Android).
 * Records and interrupted batches are partitioned by Android user, so a space's tab only shows its own actions.
 *
 * The CSV is a durable copy of the active Android user's log — it is rewritten on every operation
 * and can be kept outside the app's storage — while the blob holds every user's newest [MAX_RECORDS]
 * records for the list. Switching users replaces the CSV with that user's snapshot.
 */
class OperationLogStore(
    private val storage: AppBlobStorage,
    private val platform: CantaPlatform,
    initialUserId: Int? = 0,
) {

    companion object {
        private const val TAG = "OperationLog"

        /** Records kept in the blob and the list; the CSV keeps everything. */
        const val MAX_RECORDS = 500

        /** Name of the CSV under the platform's download folder. */
        const val FILE_NAME = "canta-operations.csv"

        /**
         * The rescue script the settings page hands to the share sheet: a Windows batch file that
         * puts back what was removed, since that has to run on a computer with adb, not here.
         */
        const val RESTORE_FILE_NAME = "canta-restore.bat"

        /** The same, but for "put every removed package back" without consulting the records. */
        const val RESTORE_ALL_FILE_NAME = "canta-restore-all.bat"

        /** What the share sheet is told the rescue script is; `.bat` has no registered MIME. */
        private const val RESTORE_MIME = "application/octet-stream"

        private const val CSV_HEADER =
            "time,action,result,package,label,batch_index,batch_size,reset_to_factory,device,user," +
                "message,reason,advice,version_name,version_code,is_system,installer,first_install_time"
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val persistMutex = Mutex()

    private val _records = MutableStateFlow<List<OperationRecord>>(emptyList())
    private val recordsByUser = mutableMapOf<Int?, List<OperationRecord>>()
    private val pendingByUser = mutableMapOf<Int?, PendingBatchBlob>()
    private var currentUser: Int? = initialUserId
    private var legacyPending: PendingBatchBlob? = null

    /** Updates the visible user partition; records in all other partitions remain intact. */
    suspend fun selectUser(user: Int?) {
        ensureReady()
        mutex.withLock {
            if (user == currentUser && user != null && legacyPending != null) {
                pendingByUser[user] = legacyPending!!
                legacyPending = null
            }
            currentUser = user
            _records.value = recordsByUser[user].orEmpty()
        }
    }

    fun currentUserId(): Int? = currentUser

    suspend fun recordsForUser(user: Int?): List<OperationRecord> {
        ensureReady()
        return mutex.withLock { recordsByUser[user].orEmpty() }
    }

    /** All Android-user partitions, newest first; used by the explicit cross-user history view. */
    suspend fun recordsForAllUsers(): List<OperationRecord> {
        ensureReady()
        return mutex.withLock {
            recordsByUser.values.flatten().sortedByDescending { it.timestamp }
        }
    }

    /** Clears every Android-user partition, including persisted legacy rows, and rewrites the CSV. */
    suspend fun clearAll() {
        ensureReady()
        persistMutex.withLock {
            val (allRecords, pendingNow) = mutex.withLock {
                recordsByUser.keys.toList().forEach { recordsByUser[it] = emptyList() }
                pendingByUser.keys.toList().forEach { pendingByUser[it] = PendingBatchBlob.NONE }
                legacyPending = null
                _records.value = emptyList()
                loaded = true
                mergedAllRecords() to pendingBlob()
            }
            // clearUser=-1 is an internal sentinel meaning clear every partition in persisted data.
            persistLocked(allRecords, pendingNow, clearUser = -1)
            LogUtils.i(TAG, "Operation log cleared for all users")
        }
    }

    /** Newest first, as the records tab shows them, for the selected Android user. */
    val records: StateFlow<List<OperationRecord>> = _records.asStateFlow()

    private var loaded = false

    /** Reads the blob once; every entry point calls it before answering. */
    suspend fun ensureReady() {
        mutex.withLock {
            if (loaded) return@withLock
            runCatching {
                storage.read()?.decodeToString()?.let { text ->
                    val blob = json.decodeFromString(OperationLogBlob.serializer(), text)
                    blob.records.map { record ->
                        if (record.user == null) record.copy(user = 0) else record
                    }.groupBy { it.user }.forEach { (user, records) ->
                        recordsByUser[user] = records.sortedByDescending { it.timestamp }.take(MAX_RECORDS)
                    }
                    blob.pendingByUser.forEach { (user, pending) ->
                        val userId = user.toIntOrNull()
                        if (userId != null) pendingByUser[userId] = pending
                    }
                    // Legacy blobs had a single pending batch and no user owner. Keep it with the
                    // legacy/main-space bucket rather than exposing it in every user space.
                    if (blob.pending != null) legacyPending = blob.pending
                    if (currentUser == 0 && pendingByUser[0] == null && legacyPending != null) {
                        // Legacy batches predate user partitioning; retain them in the primary-user bucket.
                        pendingByUser[currentUser] = legacyPending!!
                        legacyPending = null
                    }
                    _records.value = recordsByUser[currentUser].orEmpty()
                }
            }.onFailure { LogUtils.e(TAG, "Could not read the operation log", it) }
            loaded = true
        }
    }

    /**
     * Adds [records] (one batch) to the log and writes it out: the blob for the list, the CSV for
     * the user. The newest [MAX_RECORDS] are kept in memory.
     */
    suspend fun record(records: List<OperationRecord>) {
        if (records.isEmpty()) return
        ensureReady()
        val user = records.first().user ?: 0
        selectUser(user)
        val (allRecords, pendingNow) = mutex.withLock {
            val normalized = records.map { if (it.user == null) it.copy(user = user) else it }
            val merged = (normalized.sortedByDescending { it.timestamp } + recordsByUser[user].orEmpty())
                .take(MAX_RECORDS)
            recordsByUser[user] = merged
            if (user == currentUser) _records.value = merged
            mergedAllRecords() to pendingBlob()
        }
        persist(allRecords, pendingNow)
        LogUtils.i(TAG, "Recorded ${records.size} operation(s)")
    }

    /**
     * Remembers the batch that is starting, together with what it is doing, so a batch cut short by
     * the app dying still knows which apps it never reached and what to do to them.
     *
     * @param packages the whole list; the finished ones are dropped as their answers arrive.
     * @param startedAt the batch id, which is also when it started.
     */
    suspend fun startPendingBatch(packages: List<String>, startedAt: Long, kind: OperationKind, user: Int? = currentUser) {
        if (packages.isEmpty()) return
        ensureReady()
        selectUser(user)
        val next = PendingBatchBlob.of(packages, startedAt, kind)
        val (allRecords, pendingNow) = mutex.withLock {
            pendingByUser[user] = next
            mergedAllRecords() to pendingBlob()
        }
        persist(allRecords, pendingNow)
        LogUtils.i(TAG, "Remembered a ${kind.name.lowercase()} batch of ${packages.size} package(s)")
    }

    /**
     * The stored batch, or null when the last one was answered in full. The caller still has to
     * drop the packages that do have a record: this only says what was remembered.
     */
    suspend fun pendingBatch(user: Int? = currentUser): ResumeCandidate? {
        ensureReady()
        return mutex.withLock {
            pendingByUser[user] ?: if (user == currentUser) legacyPending else null
        }.let { (it ?: PendingBatchBlob.NONE).candidate() }
    }

    /** The batch finished (or was abandoned): nothing is left to resume. */
    suspend fun clearPendingBatch(user: Int? = currentUser) {
        ensureReady()
        val (allRecords, pendingNow) = mutex.withLock {
            if (pendingByUser[user] == null && !(user == currentUser && legacyPending != null)) return@withLock null
            pendingByUser[user] = PendingBatchBlob.NONE
            if (user == currentUser) legacyPending = null
            mergedAllRecords() to pendingBlob()
        } ?: return
        persist(allRecords, pendingNow)
    }

    /** Forgets every record: the blob and the CSV both start over. */
    suspend fun clear(user: Int? = currentUser) {
        ensureReady()
        persistMutex.withLock {
            val (allRecords, pendingNow) = mutex.withLock {
                recordsByUser[user] = emptyList()
                if (user == currentUser) _records.value = emptyList()
                // Clearing is limited to the selected user partition.
                pendingByUser[user] = PendingBatchBlob.NONE
                if (user == currentUser) legacyPending = null
                loaded = true
                mergedAllRecords() to pendingBlob()
            }
            persistLocked(allRecords, pendingNow, clearUser = user)
            LogUtils.i(TAG, "Operation log cleared")
        }
    }

    /**
     * Writes the log to the user's download folder now and returns where it landed, or null on a
     * platform without one (the web build). The mirror is normally already up to date; this is for
     * "save it where I can see it" on demand.
     */
    suspend fun export(user: Int? = currentUser): String? {
        ensureReady()
        // The shared CSV mirrors the selected Android user, just like the automatic snapshot.
        return writeCsv(recordsForUser(user))
    }

    /**
     * 最近被 Canta 删掉、到现在还没装回来的包名，最新的在前。
     *
     * 每个包只看最后一条卸载/恢复记录：最后一条是成功卸载的，才算"这台手机现在没有它"。
     * 冻结/解冻不算，它们不改包在不在。
     */
    suspend fun recentlyRemovedPackages(user: Int? = currentUser): List<String> {
        val records = recordsForUser(user)
        val latest = LinkedHashMap<String, OperationRecord>()
        records.sortedByDescending { it.timestamp }.forEach { record ->
            if (record.kind == OperationKind.UNINSTALL || record.kind == OperationKind.REINSTALL) {
                // Newest first: the first record seen for a package is its last word.
                if (!latest.containsKey(record.packageName)) latest[record.packageName] = record
            }
        }
        return latest.filterValues { it.kind == OperationKind.UNINSTALL && it.success }.keys.toList()
    }

    /**
     * 生成恢复脚本，交给分享面板发到电脑上双击运行。
     *
     * 为什么是一个文件而不是一页清单：`install-existing` 只能在电脑上通过 adb 打，
     * 手机自己救不了自己；而人手里真正要的是"插上数据线、双击、等它跑完"。
     *
     * [RestoreMode.REMOVED] 先按记录逐个恢复，再保底把系统里所有已卸载的包恢复一遍；
     * [RestoreMode.ALL] 不要记录，直接就是那一遍保底——删的时候 Canta 不在、记录被清过，
     * 或者包是别的手机删的，都走这个。
     */
    suspend fun shareRestoreScript(
        mode: RestoreMode = RestoreMode.REMOVED,
        user: Int? = currentUser,
    ): RestoreExport {
        ensureReady()
        // 「导出全部」不看记录：它要的就是系统里所有已卸载的都装回来。
        val packages = if (mode == RestoreMode.REMOVED) recentlyRemovedPackages(user) else emptyList()
        val fileName = if (mode == RestoreMode.ALL) RESTORE_ALL_FILE_NAME else RESTORE_FILE_NAME
        // 拼字符串放后台；分享面板得在调用者的线程上开（Android 从应用上下文启 Activity 要主线程）。
        val targetUser = user ?: 0
        val script = withContext(Dispatchers.Default) { restoreScript(packages, mode, targetUser) }
        val shared = runCatching { platform.shareFile(fileName, script, RESTORE_MIME) }
            .getOrDefault(false)
        // 没有分享面板的构建（桌面、网页）至少把文件放到用户找得到的地方。
        val path = if (shared) {
            null
        } else {
            runCatching { platform.exportLog(fileName, script) }.getOrNull()
        }
        return RestoreExport(packages = packages.size, shared = shared, path = path, mode = mode)
    }

    /** The batch file itself; CRLF because it is a Windows script, whoever writes it. */
    private fun restoreScript(packages: List<String>, mode: RestoreMode, user: Int): String = buildString {
        val all = mode == RestoreMode.ALL
        append("@echo off\r\n")
        append("chcp 65001 >nul\r\n")
        append("title Canta - 应用恢复\r\n")
        append(
            "rem ==== " + (if (all) "Canta 一键恢复脚本" else "Canta 恢复脚本") +
                "（生成于 ${OperationTime.stamp(currentTimeMillis())}）====\r\n"
        )
        append("rem 用法：手机打开「USB 调试」，用数据线连上电脑，然后双击本文件。\r\n")
        if (all) {
            append("rem 不看 Canta 的记录：把系统里所有「已卸载但文件还在」的包全部装回来。\r\n")
        } else {
            append("rem 先按 Canta 的记录把删掉的包装回来，再保底把系统里所有「已卸载但文件还在」\r\n")
            append("rem 的包恢复一次。\r\n")
        }
        append("rem 都是 install-existing，不碰数据，不会清手机。\r\n")
        append("setlocal\r\n")
        append("set \"CANTA_SCRIPT_DIR=%~dp0\"\r\n")
        append("set \"ADB=adb\"\r\n")
        append("set \"RESTORE_USER=$user\"\r\n")
        append("\r\n")
        append("\"%ADB%\" version >nul 2>&1\r\n")
        append("if not errorlevel 1 goto adb_found_in_path\r\n")
        append("set \"ADB=%CANTA_SCRIPT_DIR%adb.exe\"\r\n")
        append("\"%ADB%\" version >nul 2>&1\r\n")
        append("if not errorlevel 1 goto adb_found_in_folder\r\n")
        append("set \"ADB=%CANTA_SCRIPT_DIR%platform-tools\\adb.exe\"\r\n")
        append("\"%ADB%\" version >nul 2>&1\r\n")
        append("if not errorlevel 1 goto adb_found_in_folder\r\n")
        append("echo 没找到 adb，正在下载 Android 官方 Platform Tools...\r\n")
        append(
            "powershell.exe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -Command \"" +
                "\$ErrorActionPreference='Stop'; \$scriptDir=\$env:CANTA_SCRIPT_DIR; " +
                "\$zip=Join-Path \$scriptDir 'canta-platform-tools.zip'; " +
                "if (Test-Path \$zip) { Remove-Item -LiteralPath \$zip -Force }; " +
                "[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; " +
                "\$attempt=0; do { try { Invoke-WebRequest -UseBasicParsing -Uri 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' -OutFile \$zip -TimeoutSec 60; break } " +
                "catch { \$attempt++; if (\$attempt -ge 3) { throw }; Start-Sleep -Seconds 1 } } while (\$attempt -lt 3); " +
                "Expand-Archive -LiteralPath \$zip -DestinationPath \$scriptDir -Force; " +
                "Remove-Item -LiteralPath \$zip -Force\" >nul\r\n"
        )
        append("if errorlevel 1 goto adb_setup_failed\r\n")
        append("\"%ADB%\" version >nul 2>&1\r\n")
        append("if errorlevel 1 goto adb_setup_failed\r\n")
        append("echo 已准备好 adb，开始恢复。\r\n")
        append("goto adb_ready\r\n")
        append(":adb_found_in_path\r\n")
        append("echo 已检测到 PATH 中有 adb，跳过下载安装。\r\n")
        append("goto adb_ready\r\n")
        append(":adb_found_in_folder\r\n")
        append("echo 已检测到脚本文件夹中有 adb，跳过下载安装。\r\n")
        append("goto adb_ready\r\n")
        append(":adb_setup_failed\r\n")
        append("echo [x] adb 下载或解压失败，请检查网络后重新运行此脚本。\r\n")
        append("pause\r\n")
        append("exit /b 1\r\n")
        append(":adb_ready\r\n")
        append("\"%ADB%\" start-server >nul 2>&1\r\n")
        append("echo 正在等待手机 ADB 连接，连接后会立即开始恢复...\r\n")
        append("\"%ADB%\" wait-for-device >nul 2>&1\r\n")
        append("\r\n")
        if (!all) {
            if (packages.isEmpty()) {
                append("rem 记录里没有未恢复的卸载，直接走保底。\r\n")
            } else {
                append("echo [1/2] 按 Canta 的记录恢复 ${packages.size} 个包...\r\n")
                append("for %%P in (\r\n")
                packages.forEach { append(it).append("\r\n") }
                append(") do (\r\n")
                append("  echo   %%P\r\n")
                append("  call :restore_package %%P\r\n")
                append(")\r\n")
                append("\r\n")
            }
        }
        append(
            if (all) {
                "echo [1/1] 一键恢复系统里所有已卸载的包...\r\n"
            } else {
                "echo [2/2] 保底：恢复系统里所有已卸载的包...\r\n"
            }
        )
        // 循环放在手机上跑：adb 的输出带 CRLF，批处理的 for /f 会把行尾回车一起读进变量，
        // 拼出来的包名带着 \r 传给 install-existing 必然对不上。主机侧在 ADB 会话中断后
        // 重跑这段幂等恢复，手机侧逐个尝试，避免一次短连接窗口只恢复到一半。
        append(
            ":retry_all_packages\r\n" +
                "\"%ADB%\" wait-for-device >nul 2>&1\r\n" +
                "\"%ADB%\" shell \"pm list packages -u | cut -d: -f2 | while read p; do " +
                "echo   \$p; cmd package install-existing --user $user \$p; done\"\r\n" +
                "if errorlevel 1 (\r\n" +
                "  \"%ADB%\" shell echo connected >nul 2>&1\r\n" +
                "  if errorlevel 1 (\r\n" +
                "    echo [!] ADB 连接中断，正在重新执行保底恢复...\r\n" +
                "    goto retry_all_packages\r\n" +
                "  )\r\n" +
                "  echo [!] 部分恢复命令失败，但 ADB 仍在线，请查看上方设备返回信息。\r\n" +
                ")\r\n"
        )
        append("\r\n")
        append("echo.\r\n")
        append("echo 跑完了，重启手机看看应用回来没有。\r\n")
        append("pause\r\n")
        append("exit /b 0\r\n")
        append("\r\n")
        append(":restore_package\r\n")
        append("set \"PACKAGE=%~1\"\r\n")
        append(":retry_package\r\n")
        append("\"%ADB%\" wait-for-device >nul 2>&1\r\n")
        append("\"%ADB%\" shell cmd package install-existing --user %RESTORE_USER% %PACKAGE%\r\n")
        append("if errorlevel 1 (\r\n")
        append("  \"%ADB%\" shell echo connected >nul 2>&1\r\n")
        append("  if errorlevel 1 (\r\n")
        append("    echo [!] ADB 连接中断，正在等待手机并重试 %PACKAGE%...\r\n")
        append("    goto retry_package\r\n")
        append("  )\r\n")
        append("  echo [x] %PACKAGE% 恢复命令失败，但 ADB 仍在线，继续处理后续包。\r\n")
        append(")\r\n")
        append("exit /b 0\r\n")
    }

    private fun mergedAllRecords(): List<OperationRecord> =
        recordsByUser.values.flatten().sortedByDescending { it.timestamp }

    private fun pendingBlob(): Map<String, PendingBatchBlob> =
        pendingByUser.mapKeys { (user, _) -> user?.toString() ?: "unknown" }

    private suspend fun persist(
        records: List<OperationRecord>,
        pending: Map<String, PendingBatchBlob>,
        clearUser: Int? = null,
    ) = withContext(Dispatchers.Default) {
        persistMutex.withLock { persistLocked(records, pending, clearUser) }
    }

    private suspend fun persistLocked(
        records: List<OperationRecord>,
        pending: Map<String, PendingBatchBlob>,
        clearUser: Int? = null,
    ) = withContext(Dispatchers.Default) {
            val state = mutex.withLock { Triple(mergedAllRecords(), pendingBlob(), currentUser) }
            runCatching {
                val preserved = storage.read()?.decodeToString()?.let { stored ->
                    runCatching { json.decodeFromString(OperationLogBlob.serializer(), stored).records }.getOrDefault(emptyList())
                }.orEmpty()
                val normalizedPreserved = preserved.map { if (it.user == null) it.copy(user = 0) else it }
                val latestRecords = state.first
                val currentPending = state.second
                val activeUser = state.third
                val mergedRecords = (latestRecords + normalizedPreserved)
                    .filterNot { record ->
                        val recordUser = record.user ?: 0
                        clearUser == -1 || (clearUser != null && recordUser == clearUser)
                    }
                    .distinctBy { "${it.user ?: 0}:${it.timestamp}:${it.batchId}:${it.batchIndex}:${it.packageName}:${it.kind}" }
                    .sortedByDescending { it.timestamp }
                    .groupBy { it.user ?: 0 }
                    // Keep the deterministic numeric user-key order without SortedMap APIs,
                    // which are not available across every common/WASM stdlib target.
                    .entries
                    .sortedBy { (user, _) -> user }
                    .flatMap { (_, userRecords) -> userRecords.take(MAX_RECORDS) }
                    .sortedByDescending { it.timestamp }
                storage.write(
                    json.encodeToString(
                        OperationLogBlob.serializer(),
                        OperationLogBlob(records = mergedRecords, pendingByUser = currentPending),
                    ).encodeToByteArray()
                )
                writeCsv(mergedRecords.filter { (it.user ?: 0) == (activeUser ?: 0) })
            }.onFailure { LogUtils.e(TAG, "Could not store the operation log", it) }
    }

    private suspend fun writeCsv(records: List<OperationRecord>): String? = withContext(Dispatchers.Default) {
        runCatching { platform.exportLog(FILE_NAME, toCsv(records)) }
            .onFailure { LogUtils.e(TAG, "Could not mirror the operation log to the download folder", it) }
            .getOrNull()
    }

    /** The whole log, oldest first, one operation per line. */
    private fun toCsv(records: List<OperationRecord>): String = buildString {
        append(CSV_HEADER)
        append('\n')
        records.asReversed().forEach { record ->
            append(OperationTime.stamp(record.timestamp))
            append(',')
            append(record.kind.name.lowercase())
            append(',')
            append(if (record.success) "ok" else "failed")
            append(',')
            append(record.packageName.csvCell())
            append(',')
            append(record.label.csvCell())
            append(',')
            append(record.batchIndex)
            append(',')
            append(record.batchSize)
            append(',')
            append(if (record.resetToFactory) "yes" else "no")
            append(',')
            append(record.device.csvCell())
            append(',')
            append(record.user?.toString().orEmpty())
            append(',')
            append(record.message.csvCell())
            append(',')
            append(record.reason.csvCell())
            append(',')
            append(record.advice.csvCell())
            // The snapshot columns: what the package was before it left, so a CSV pulled off the
            // device still answers "which build was that?" months later.
            append(',')
            append(record.snapshot?.versionName.orEmpty().csvCell())
            append(',')
            append(record.snapshot?.versionCode?.toString().orEmpty())
            append(',')
            append(if (record.snapshot?.isSystem == true) "yes" else "no")
            append(',')
            append(record.snapshot?.installerPackage.orEmpty().csvCell())
            append(',')
            append(
                record.snapshot?.firstInstallTime
                    ?.takeIf { it > 0 }
                    ?.let(OperationTime::stamp)
                    .orEmpty()
            )
            append('\n')
        }
    }

    /** Quotes a cell only when it needs it, doubling the quotes inside. */
    private fun String.csvCell(): String =
        if (any { it == ',' || it == '"' || it == '\n' }) "\"" + replace("\"", "\"\"") + "\"" else this
}

/**
 * 导出哪一种恢复脚本。
 *
 * [REMOVED] 只认 Canta 自己的记录：先按记录逐个装回来，再保底全量恢复一次。
 * [ALL] 不看记录，一键把系统里所有「已卸载但文件还在」的包装回来——记录丢了、
 * 或者包是别的工具/别的手机删的，都靠它。
 */
enum class RestoreMode { REMOVED, ALL }

/**
 * 分享恢复脚本的结果：脚本里写进了几个包名、分享面板有没有打开、以及没有面板时文件落在了哪里。
 */
data class RestoreExport(
    val packages: Int,
    val shared: Boolean,
    val path: String?,
    val mode: RestoreMode,
)

/**
 * Wall-clock formatting for the record list and its CSV, in the phone's own time zone: a log read
 * on another machine should still say what time it was here.
 */
object OperationTime {
    private fun local(timestamp: Long) =
        Instant.fromEpochMilliseconds(timestamp).toLocalDateTime(TimeZone.currentSystemDefault())

    /** "2026-11-19": the day a record belongs to, sorted and grouped by. */
    fun day(timestamp: Long): String = local(timestamp).date.toString()

    /** Whole days since 1970-01-01, so "today" and "yesterday" need no date arithmetic. */
    fun dayIndex(timestamp: Long): Long = local(timestamp).date.toEpochDays()

    /** "01:12:33": the time of day, with seconds, because a batch can take a while. */
    fun clock(timestamp: Long): String {
        val time = local(timestamp)
        return buildString {
            append(time.hour.pad())
            append(':')
            append(time.minute.pad())
            append(':')
            append(time.second.pad())
        }
    }

    /** "2026-11-19T01:12:33": the CSV's own column, unambiguous without a locale. */
    fun stamp(timestamp: Long): String = day(timestamp) + "T" + clock(timestamp)

    private fun Int.pad(): String = toString().padStart(2, '0')
}
