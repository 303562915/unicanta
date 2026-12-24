package io.github.samolego.canta.data.learning

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.time.Instant

/** 一个条目的真实学习记录。 */
@Serializable
data class ItemProgress(
    val seen: Int = 0,
    val exposures: Int = 0,
    val correct: Int = 0,
    val wrong: Int = 0,
    val fuzzy: Int = 0,
    val streak: Int = 0,
    val lastReviewedAt: Long = 0L,
    val dueAt: Long = 0L,
    val favorite: Boolean = false,
    val lastCorrect: Boolean? = null,
    val lastRating: WordRating? = null,
)

/** 按日聚合的真实作答数、练习轮次、复习条数与学习时长。 */
@Serializable
data class DailyStat(
    val answered: Int = 0,
    val correct: Int = 0,
    val sessions: Int = 0,
    val reviewed: Int = 0,
    val exposures: Int = 0,
    val durationSeconds: Long = 0L,
)

/** 学习设置，随学习进度一起保存在本模块自己的 JSON blob 中。 */
@Serializable
data class LearningSettings(
    val dailyGoal: Int = 20,
    val reviewGoal: Int = 20,
    val showPronunciation: Boolean = true,
    val showMeaning: Boolean = true,
    val autoPlay: Boolean = true,
    val slowSpeech: Boolean = false,
    /** TTS 重复朗读次数。 */
    val repeatCount: Int = 2,
    /** 每轮练习题数；0 表示全部条目。 */
    val quizLength: Int = 20,
    /** 每次复习最多抽取的条目数；0 表示全部到期条目。 */
    val reviewLimit: Int = 20,
    /** 提醒偏好；系统通知接入前只保存设置。 */
    val reminderEnabled: Boolean = false,
    val reminderTime: String = "20:00",
    /** Whether the first-run guide explaining the hidden return entry has been dismissed. */
    val entryGuideSeen: Boolean = false,
)

@Serializable
data class LanguageProgress(
    val selectedLanguageId: String = "en",
    val lastItemId: String? = null,
    val items: Map<String, ItemProgress> = emptyMap(),
    /** 全局按日统计（兼容旧版本并用于跨语言总览）。 */
    val daily: Map<String, DailyStat> = emptyMap(),
    /** 每个语言独立的按日统计。 */
    val languageDaily: Map<String, Map<String, DailyStat>> = emptyMap(),
    /** 每个语言独立的练习轮次。 */
    val languageSessions: Map<String, Int> = emptyMap(),
    val totalSessions: Int = 0,
    val settings: LearningSettings = LearningSettings(),
)

/**
 * 离线学习数据仓库。
 *
 * 持久化只依赖仓库现成的 [AppBlobStorage]：每个平台已经通过同一个存储工厂提供文件、
 * localStorage 或其它实现；[storage] 为 null 时只保留当前会话的内存状态，并在页面提示
 * “本次会话不落盘”，不会把内存统计伪装成持久化成绩。
 */
class LanguageLearningStore(
    private val storage: AppBlobStorage? = null,
    private val clock: () -> Long = ::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 非空表示这次会话没有成功落盘，界面必须把它展示出来。 */
    var persistenceError by mutableStateOf<String?>(null)
        private set

    private val _progress = mutableStateOf(load())
    val progress by _progress
    val items: Map<String, ItemProgress> get() = _progress.value.items
    val daily: Map<String, DailyStat> get() = _progress.value.daily
    val languageDaily: Map<String, Map<String, DailyStat>> get() = _progress.value.languageDaily
    val languageSessions: Map<String, Int> get() = _progress.value.languageSessions
    val totalSessions: Int get() = _progress.value.totalSessions
    val settings: LearningSettings get() = _progress.value.settings
    val lastItemId: String? get() = _progress.value.lastItemId

    private fun load(): LanguageProgress {
        val bytes = try {
            storage?.read()
        } catch (e: Exception) {
            persistenceError = "读取学习记录失败：${e.message ?: e::class.simpleName}"
            null
        } ?: return LanguageProgress()
        return try {
            migrate(json.decodeFromString<LanguageProgress>(bytes.decodeToString()))
        } catch (e: Exception) {
            persistenceError = "学习记录格式无法解析，已使用空记录：${e.message ?: e::class.simpleName}"
            LanguageProgress()
        }
    }

    private fun migrate(p: LanguageProgress): LanguageProgress {
        if (p.languageDaily.isEmpty() && p.daily.isNotEmpty()) {
            return p.copy(
                languageDaily = mapOf(p.selectedLanguageId to p.daily),
                languageSessions = mapOf(p.selectedLanguageId to p.totalSessions),
            )
        }
        return p
    }

    suspend fun selectLanguage(id: String): Boolean = update { it.copy(selectedLanguageId = id) }

    suspend fun updateSettings(transform: (LearningSettings) -> LearningSettings): Boolean =
        update { it.copy(settings = transform(it.settings)) }

    suspend fun dismissEntryGuide(): Boolean =
        updateSettings { it.copy(entryGuideSeen = true) }

    suspend fun toggleFavorite(itemId: String): Boolean = update { state ->
        val p = state.items[itemId] ?: ItemProgress()
        state.copy(items = state.items + (itemId to p.copy(favorite = !p.favorite)))
    }

    /** 记录字母/假名/音节被实际打开学习的次数，不伪装成答题正确。 */
    suspend fun recordExposure(
        itemId: String,
        languageId: String = languageIdOf(itemId),
        now: Long = clock(),
    ): Boolean = update { state ->
        val old = state.items[itemId] ?: ItemProgress()
        val next = old.copy(exposures = old.exposures + 1, lastReviewedAt = now)
        val day = localDay(now)
        val daily = (state.daily[day] ?: DailyStat()).let { it.copy(exposures = it.exposures + 1) }
        val langDays = state.languageDaily[languageId].orEmpty()
        val langDaily = (langDays[day] ?: DailyStat()).let { it.copy(exposures = it.exposures + 1) }
        state.copy(
            lastItemId = itemId,
            items = state.items + (itemId to next),
            daily = state.daily + (day to daily),
            languageDaily = state.languageDaily + (languageId to (langDays + (day to langDaily))),
        )
    }

    /**
     * 记录一次真实作答。调用方必须传当前条目的 id 和是否正确；错题/答对都立即影响
     * 掌握度、到期时间、当日统计和对应语言的独立统计。
     */
    suspend fun answer(
        itemId: String,
        correct: Boolean,
        languageId: String = languageIdOf(itemId),
        now: Long = clock(),
    ): Boolean = update { state ->
        val old = state.items[itemId] ?: ItemProgress()
        val next = if (correct) {
            val streak = old.streak + 1
            old.copy(
                seen = old.seen + 1,
                correct = old.correct + 1,
                streak = streak,
                lastReviewedAt = now,
                dueAt = now + intervalForStreak(streak),
                lastCorrect = true,
                lastRating = WordRating.KNOWN,
            )
        } else {
            old.copy(
                seen = old.seen + 1,
                wrong = old.wrong + 1,
                streak = 0,
                lastReviewedAt = now,
                dueAt = now + 10 * 60_000L,
                lastCorrect = false,
                lastRating = WordRating.UNKNOWN,
            )
        }
        val day = localDay(now)
        val daily = bumpDaily(state.daily[day] ?: DailyStat(), correct)
        val langDays = state.languageDaily[languageId].orEmpty()
        val langDaily = bumpDaily(langDays[day] ?: DailyStat(), correct)
        state.copy(
            lastItemId = itemId,
            items = state.items + (itemId to next),
            daily = state.daily + (day to daily),
            languageDaily = state.languageDaily +
                (languageId to (langDays + (day to langDaily))),
        )
    }

    /**
     * 单词卡三档自评：不认识/模糊/认识。三档都会计入真实作答统计与到期时间。
     */
    suspend fun rateWord(
        itemId: String,
        rating: WordRating,
        languageId: String = languageIdOf(itemId),
        now: Long = clock(),
    ): Boolean = update { state ->
        val old = state.items[itemId] ?: ItemProgress()
        val correct = rating == WordRating.KNOWN
        val interval = when (rating) {
            WordRating.UNKNOWN -> 10 * 60_000L
            WordRating.FUZZY -> 12 * 60 * 60_000L
            WordRating.KNOWN -> intervalForStreak(old.streak + 1)
        }
        val next = old.copy(
            seen = old.seen + 1,
            correct = old.correct + if (correct) 1 else 0,
            wrong = old.wrong + if (rating == WordRating.UNKNOWN) 1 else 0,
            fuzzy = old.fuzzy + if (rating == WordRating.FUZZY) 1 else 0,
            streak = if (correct) old.streak + 1 else 0,
            lastReviewedAt = now,
            dueAt = now + interval,
            lastCorrect = correct,
            lastRating = rating,
        )
        val day = localDay(now)
        val daily = bumpDaily(state.daily[day] ?: DailyStat(), correct)
        val langDays = state.languageDaily[languageId].orEmpty()
        val langDaily = bumpDaily(langDays[day] ?: DailyStat(), correct)
        state.copy(
            lastItemId = itemId,
            items = state.items + (itemId to next),
            daily = state.daily + (day to daily),
            languageDaily = state.languageDaily +
                (languageId to (langDays + (day to langDaily))),
        )
    }

    private fun bumpDaily(old: DailyStat, correct: Boolean): DailyStat = old.copy(
        answered = old.answered + 1,
        correct = old.correct + if (correct) 1 else 0,
    )

    /** 结束一轮学习；学习时长由页面活跃时间片单独记录，不在这里重复计算。 */
    suspend fun finishSession(
        languageId: String,
        countSession: Boolean = true,
        reviewedCount: Int = 0,
    ): Boolean = update { state ->
        val now = clock()
        val day = localDay(now)
        val reviews = reviewedCount.coerceAtLeast(0)
        val daily = (state.daily[day] ?: DailyStat()).let {
            it.copy(
                sessions = it.sessions + if (countSession) 1 else 0,
                reviewed = it.reviewed + reviews,
            )
        }
        val langDays = state.languageDaily[languageId].orEmpty()
        val langDaily = (langDays[day] ?: DailyStat()).let {
            it.copy(
                sessions = it.sessions + if (countSession) 1 else 0,
                reviewed = it.reviewed + reviews,
            )
        }
        state.copy(
            daily = state.daily + (day to daily),
            languageDaily = state.languageDaily + (languageId to (langDays + (day to langDaily))),
            languageSessions = state.languageSessions +
                (languageId to ((state.languageSessions[languageId] ?: 0) + if (countSession) 1 else 0)),
            totalSessions = state.totalSessions + if (countSession) 1 else 0,
        )
    }

    /** 记录一段学习时长，不计入练习轮次（页面活跃时间片）。 */
    suspend fun addStudySeconds(languageId: String, seconds: Long): Boolean {
        val secs = seconds.coerceAtLeast(0L)
        if (secs == 0L) return true
        return update { state ->
            val day = localDay(clock())
            val daily = (state.daily[day] ?: DailyStat()).let {
                it.copy(durationSeconds = it.durationSeconds + secs)
            }
            val langDays = state.languageDaily[languageId].orEmpty()
            val langDaily = (langDays[day] ?: DailyStat()).let {
                it.copy(durationSeconds = it.durationSeconds + secs)
            }
            state.copy(
                daily = state.daily + (day to daily),
                languageDaily = state.languageDaily + (languageId to (langDays + (day to langDaily))),
            )
        }
    }

    /** 清空本模块的学习记录；只影响 LanguageLearningStore 自己的 blob。 */
    suspend fun reset(): Boolean = update { LanguageProgress() }

    /** 清除学习记录但保留当前语言与学习设置。 */
    suspend fun clearProgress(): Boolean = update { state ->
        state.copy(
            lastItemId = null,
            items = emptyMap(),
            daily = emptyMap(),
            languageDaily = emptyMap(),
            languageSessions = emptyMap(),
            totalSessions = 0,
        )
    }

    private suspend fun update(transform: (LanguageProgress) -> LanguageProgress): Boolean {
        return mutex.withLock {
            val next = transform(_progress.value)
            try {
                storage?.write(json.encodeToString(next).encodeToByteArray())
                _progress.value = next
                persistenceError = null
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                persistenceError = "写入学习记录失败：${e.message ?: e::class.simpleName}"
                false
            }
        }
    }

    companion object {
        /** 从 itemId 解析语言：letter:en:... / word:en:FOOD:...。 */
        fun languageIdOf(itemId: String): String =
            itemId.split(':').getOrNull(1) ?: "en"

        /** 按设备本地时区产生 yyyy-mm-dd 日键；所有今日/连续/日历/统计共用这一口径。 */
        fun localDay(now: Long): String =
            Instant.fromEpochMilliseconds(now)
                .toLocalDateTime(TimeZone.currentSystemDefault())
                .date
                .toString()

        /** 最近 [count] 天的日键，从早到晚。 */
        fun recentDays(now: Long, count: Int): List<String> {
            val dayMs = 86_400_000L
            return (count - 1 downTo 0).map { localDay(now - it * dayMs) }
        }

        private fun hasStudyActivity(stat: DailyStat?): Boolean =
            stat != null && (stat.answered > 0 || stat.exposures > 0)

        /** 连续学习天数：今天有学习从今天起算，否则从昨天起算。 */
        fun streakDays(daily: Map<String, DailyStat>, now: Long): Int {
            val dayMs = 86_400_000L
            var cursor = now
            if (!hasStudyActivity(daily[localDay(cursor)])) cursor -= dayMs
            var streak = 0
            while (hasStudyActivity(daily[localDay(cursor)])) {
                streak++
                cursor -= dayMs
            }
            return streak
        }

        fun intervalForStreak(streak: Int): Long = when {
            streak <= 0 -> 10 * 60_000L
            streak == 1 -> 24 * 60 * 60_000L
            streak == 2 -> 3 * 24 * 60 * 60_000L
            streak == 3 -> 7 * 24 * 60 * 60_000L
            streak == 4 -> 14 * 24 * 60 * 60_000L
            else -> 30 * 24 * 60 * 60_000L
        }
    }
}

/** 纯函数工具，供 UI 与后续单元测试复用。 */
object LanguageLearningMath {
    fun accuracy(progress: ItemProgress): Float =
        if (progress.seen == 0) 0f else progress.correct.toFloat() / progress.seen.toFloat()

    fun shuffledChoices(
        right: String,
        pool: List<String>,
        count: Int = 4,
        random: Random = Random.Default,
    ): List<String> {
        val distractors = pool.filter { it != right }.distinct().shuffled(random)
            .take((count - 1).coerceAtLeast(0))
        return (listOf(right) + distractors).shuffled(random)
    }
}
