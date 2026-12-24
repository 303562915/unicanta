package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.data.learning.ItemKind
import io.github.samolego.canta.data.learning.ItemProgress
import io.github.samolego.canta.data.learning.LanguageCatalog
import io.github.samolego.canta.data.learning.LanguageDef
import io.github.samolego.canta.data.learning.LanguageLearningMath
import io.github.samolego.canta.data.learning.LanguageLearningStore
import io.github.samolego.canta.data.learning.LearnableItem
import io.github.samolego.canta.data.learning.LearningSettings
import io.github.samolego.canta.data.learning.ScriptChapter
import io.github.samolego.canta.data.learning.ScriptGlyph
import io.github.samolego.canta.data.learning.WordCategory
import io.github.samolego.canta.data.learning.WordRating
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.util.SpeechLocale
import io.github.samolego.canta.util.SpeechRate
import io.github.samolego.canta.util.currentTimeMillis
import io.github.samolego.canta.util.rememberTextToSpeechVoice
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * 自包含的离线语言学习页。
 *
 * @param storage 平台现有的 [AppBlobStorage] 适配器；不传时完整可学但只在本次会话保留记录，
 * 页面顶部会明确提示不落盘。
 * @param onNavigateBack 顶栏返回。
 * @param onOpenOriginalHome 首页“返回原首页”的回调。
 * @param secretEntryText 隐藏入口语义标签；首页标题“语言学习”本身是可点对象。
 * @param secretTapCount 连续点击标题的次数阈值。
 * @param onSecretEntry 隐藏入口回调；为 null 时完全不显示/不响应入口提示。
 */
@Composable
fun LanguageLearningScreen(
    storage: AppBlobStorage? = null,
    onNavigateBack: (() -> Unit)? = null,
    onOpenOriginalHome: (() -> Unit)? = null,
    secretEntryText: String = "UniCanta",
    secretTapCount: Int = 5,
    onSecretEntry: (() -> Unit)? = null,
    onReminderChange: ((Boolean, String) -> Unit)? = null,
) {
    val store = remember(storage) { LanguageLearningStore(storage) }
    val scope = rememberCoroutineScope()
    val voice = rememberTextToSpeechVoice()
    val settings = store.settings
    var reminderSynced by remember { mutableStateOf(false) }
    LaunchedEffect(settings.reminderEnabled, settings.reminderTime) {
        if (reminderSynced) {
            onReminderChange?.invoke(settings.reminderEnabled, settings.reminderTime)
        } else {
            reminderSynced = true
        }
    }
    val languageId = store.progress.selectedLanguageId
    val language = remember(languageId) { LanguageCatalog.byId(languageId) }
    val allItems = remember(language) { LanguageCatalog.allItems(language) }
    val letters = remember(language) { LanguageCatalog.letters(language) }
    val words = remember(language) { LanguageCatalog.words(language) }
    val langDaily = store.languageDaily[language.id].orEmpty()
    val now = currentTimeMillis()
    val todayKey = LanguageLearningStore.localDay(now)
    val today = langDaily[todayKey]
    val totalDuration = langDaily.values.sumOf { it.durationSeconds }
    val streak = LanguageLearningStore.streakDays(langDaily, now)
    val dueCount = allItems.count { isDue(store.items[it.id], now) }
    val learnedCount = allItems.count { (store.items[it.id]?.seen ?: 0) > 0 }
    val lastItem = allItems.firstOrNull { it.id == store.lastItemId }

    var tab by remember { mutableIntStateOf(0) }
    var learnSection by remember { mutableIntStateOf(0) }
    var letterChapter by remember { mutableStateOf<String?>(null) }
    var selectedGlyph by remember { mutableStateOf<ScriptGlyph?>(null) }
    var selectedGlyphChapterTitle by remember { mutableStateOf("") }
    var wordCategory by remember { mutableStateOf<WordCategory?>(null) }
    var expandedWordId by remember { mutableStateOf<String?>(null) }
    var practiceType by remember { mutableStateOf(QuestionType.RANDOM) }
    var practiceSession by remember { mutableStateOf<QuizSession?>(null) }
    var reviewSession by remember { mutableStateOf<QuizSession?>(null) }
    var reviewFilter by remember { mutableStateOf(ReviewFilter.DUE) }
    var notice by remember { mutableStateOf<String?>(null) }
    var secretTaps by remember { mutableIntStateOf(0) }
    var pageActive by remember { mutableStateOf(true) }
    var activeStart by remember { mutableStateOf(currentTimeMillis()) }

    val speechLocale = speechLocaleFor(language.id)
    LaunchedEffect(language.id, voice.ready) {
        if (voice.ready) voice.setLocale(speechLocale)
    }
    fun checkpointStudy() {
        if (!pageActive) return
        val nowMs = currentTimeMillis()
        val secs = ((nowMs - activeStart) / 1000L).coerceAtLeast(0L)
        activeStart = nowMs
        if (secs > 0L) {
            val langId = language.id
            scope.launch { store.addStudySeconds(langId, secs) }
        }
    }
    LaunchedEffect(pageActive, language.id) {
        while (pageActive) {
            delay(30_000L)
            checkpointStudy()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        checkpointStudy()
        pageActive = false
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        activeStart = currentTimeMillis()
        pageActive = true
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        activeStart = currentTimeMillis()
        pageActive = true
    }

    fun prepareVoice(): Boolean {
        if (!voice.ready) {
            notice = "当前平台未提供可用的语音引擎，或语音引擎尚未就绪。"
            return false
        }
        val status = voice.setLocale(speechLocale)
        if (!status.isAvailable) {
            notice = "未安装${language.name}语音数据，可在“我的”设置中打开系统语音设置。"
            return false
        }
        voice.setRate(if (store.settings.slowSpeech) SpeechRate.SLOW else SpeechRate.NORMAL)
        return true
    }

    fun speakText(text: String, repeatCount: Int = store.settings.repeatCount): Boolean {
        if (text.isBlank()) return false
        if (!prepareVoice()) return false
        val n = repeatCount.coerceIn(1, 5)
        for (i in 0 until n) {
            if (!voice.speak(text, flush = i == 0)) {
                notice = "语音播放失败，请稍后重试。"
                return false
            }
        }
        return true
    }

    fun speakSequence(texts: List<String>): Boolean {
        if (texts.isEmpty()) return false
        if (!prepareVoice()) return false
        texts.forEachIndexed { index, text ->
            if (!voice.speak(text, flush = index == 0)) {
                notice = "语音播放失败，请稍后重试。"
                return false
            }
        }
        return true
    }

    fun startSession(review: Boolean, reviewFilterForStart: ReviewFilter = reviewFilter) {
        val candidates: List<LearnableItem>
        val requested: QuestionType
        if (review) {
            candidates = filterReviewItems(allItems, store.items, reviewFilterForStart, now)
            requested = QuestionType.RANDOM
        } else {
            requested = practiceType
            candidates = when (requested) {
                QuestionType.LETTER -> letters
                QuestionType.WRONG_RETRY -> allItems.filter { item ->
                    val p = store.items[item.id]
                    p?.lastRating == WordRating.UNKNOWN || p?.lastRating == WordRating.FUZZY
                }
                QuestionType.RANDOM -> allItems
                else -> words
            }
        }
        if (candidates.isEmpty()) {
            notice = when {
                review -> "当前筛选下没有可复习条目。"
                requested == QuestionType.WRONG_RETRY -> "错题本是空的，继续练习后会自动收录错题。"
                requested == QuestionType.LETTER -> "当前语言没有字母/音节条目。"
                else -> "当前没有可练习的条目。"
            }
            return
        }
        val limit = if (review) settings.reviewLimit else settings.quizLength
        val picked = candidates.shuffled().let { if (limit > 0) it.take(limit) else it }
        val questions = picked.map { item ->
            Question(item, resolveQuestionType(requested, item))
        }
        val session = QuizSession(questions, startedAt = currentTimeMillis())
        if (review) reviewSession = session else practiceSession = session
        notice = null
    }

    fun finishSession(session: QuizSession, completed: Boolean, review: Boolean) {
        val secs = ((currentTimeMillis() - session.startedAt) / 1000L).coerceAtLeast(1L)
        scope.launch {
            store.finishSession(
                languageId = language.id,
                countSession = completed,
                reviewedCount = if (review) session.answered else 0,
            )
        }
        notice = if (completed) {
            "本轮完成：答对 ${session.correct} / ${session.questions.size}，用时 ${formatDuration(secs)}。"
        } else {
            "已记录本次学习 ${formatDuration(secs)}。"
        }
    }

    fun recordAnswer(session: QuizSession, correct: Boolean, review: Boolean) {
        val q = session.questions.getOrNull(session.index) ?: return
        scope.launch { store.answer(q.item.id, correct, language.id) }
        val updated = session.copy(
            correct = session.correct + if (correct) 1 else 0,
            answered = session.answered + 1,
        )
        if (review) reviewSession = updated else practiceSession = updated
    }

    fun nextQuestion(review: Boolean) {
        val session = (if (review) reviewSession else practiceSession) ?: return
        if (session.index + 1 >= session.questions.size) {
            finishSession(session, completed = true, review = review)
            if (review) reviewSession = null else practiceSession = null
        } else {
            val updated = session.copy(index = session.index + 1)
            if (review) reviewSession = updated else practiceSession = updated
        }
    }

    fun quitSession(review: Boolean) {
        val session = (if (review) reviewSession else practiceSession) ?: return
        finishSession(session, completed = false, review = review)
        if (review) reviewSession = null else practiceSession = null
    }

    fun continueLast() {
        if (lastItem == null) {
            tab = 0
            learnSection = 3
            return
        }
        tab = 0
        if (lastItem.kind == ItemKind.Letter) {
            learnSection = 1
            letterChapter = null
        } else {
            learnSection = 2
            wordCategory = null
            expandedWordId = lastItem.id
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = "语言学习",
                onNavigateBack = onNavigateBack,
            )
        },
        bottomBar = {
            BottomNav(
                tab = tab,
                onSelect = {
                    tab = it
                    secretTaps = 0
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                LanguagePicker(
                    current = language,
                    onSelect = { picked ->
                        checkpointStudy()
                        scope.launch {
                            store.selectLanguage(picked.id)
                            expandedWordId = null
                            practiceSession = null
                            reviewSession = null
                            wordCategory = null
                            letterChapter = null
                            selectedGlyph = null
                            selectedGlyphChapterTitle = ""
                        }
                    },
                )
            }
            if (onSecretEntry != null && !settings.entryGuideSeen) {
                item {
                    EntryGuideCard(
                        entryText = secretEntryText.ifBlank { "UniCanta" },
                        taps = secretTapCount.coerceIn(1, 20),
                        onDismiss = { scope.launch { store.dismissEntryGuide() } },
                    )
                }
            }
            if (store.persistenceError != null || storage == null) {
                item {
                    NoticeCard(
                        text = store.persistenceError
                            ?: "本次会话未接入平台存储：学习过程可用，统计和进度在退出后会丢失。",
                        isError = store.persistenceError != null,
                    )
                }
            }
            if (notice != null) {
                item { NoticeCard(text = notice ?: "", isError = false) }
            }
            item {
                SummaryCard(
                    language = language,
                    todayAnswered = today?.answered ?: 0,
                    dailyGoal = settings.dailyGoal,
                    reviewToday = today?.reviewed ?: 0,
                    reviewGoal = settings.reviewGoal,
                    learnedCount = learnedCount,
                    totalItems = allItems.size,
                    streak = streak,
                    duration = today?.durationSeconds ?: 0L,
                    continueLabel = lastItem?.let { "继续上次学习：${it.prompt}" } ?: "开始第一轮学习",
                    onContinue = { continueLast() },
                )
            }
            item {
                if (tab == 0) {
                    LearningSectionSelector(section = learnSection) {
                        learnSection = it
                        secretTaps = 0
                    }
                }
            }
            when (tab) {
                0 -> when (learnSection) {
                    0 -> item {
                        HomeContent(
                            language = language,
                            todayAnswered = today?.answered ?: 0,
                            dueCount = dueCount,
                            favorites = words.count { store.items[it.id]?.favorite == true },
                            streak = streak,
                            totalDuration = totalDuration,
                            onGrid = { learnSection = 1 },
                            onWords = { learnSection = 2 },
                            onQuiz = { learnSection = 3 },
                            onReview = { tab = 2 },
                            onStats = { tab = 1 },
                            onSettings = { tab = 3 },
                            onOpenOriginalHome = onOpenOriginalHome,
                            secretText = if (onSecretEntry != null) secretEntryText.ifBlank { "语言学习" } else null,
                            onSecretTap = {
                                secretTaps += 1
                                if (secretTaps >= secretTapCount.coerceAtLeast(1)) {
                                    secretTaps = 0
                                    onSecretEntry?.invoke()
                                }
                            },
                        )
                    }
                    1 -> {
                        item {
                            LetterChapterFilter(
                                chapters = language.chapters,
                                selected = letterChapter,
                                onSelect = { letterChapter = it },
                            )
                        }
                        val chapters = if (letterChapter == null) language.chapters
                        else language.chapters.filter { it.title == letterChapter }
                        item {
                            val glyph = selectedGlyph
                            if (glyph != null) {
                                GlyphDetailCard(
                                    chapterTitle = selectedGlyphChapterTitle,
                                    glyph = glyph,
                                    language = language,
                                    onSpeak = { speakText(speakableGlyph(language.id, glyph)) },
                                )
                            }
                        }
                        items(chapters, key = { it.title }) { chapter ->
                            LetterChapterCard(
                                chapter = chapter,
                                language = language,
                                progress = store.items,
                                repeatCount = settings.repeatCount,
                                onGlyph = { glyph ->
                                    selectedGlyph = glyph
                                    selectedGlyphChapterTitle = chapter.title
                                    val itemId = "letter:${language.id}:${chapter.title}:${glyph.glyph}"
                                    scope.launch { store.recordExposure(itemId, language.id) }
                                    val ok = speakText(speakableGlyph(language.id, glyph))
                                    if (ok) {
                                        notice = "${glyph.glyph}  ·  ${glyph.romanization}" +
                                            if (glyph.pronunciation.isNotBlank() && glyph.pronunciation != glyph.romanization) "  (${glyph.pronunciation})" else ""
                                    }
                                },
                                onSpeakChapter = {
                                    speakSequence(chapter.glyphs.map { speakableGlyph(language.id, it) })
                                },
                            )
                        }
                    }
                    2 -> {
                        item {
                            WordCategoryFilter(
                                selected = wordCategory,
                                onSelect = { wordCategory = it },
                            )
                        }
                        val filtered = if (wordCategory == null) words
                        else words.filter { it.category == wordCategory }
                        items(filtered, key = { it.id }) { item ->
                            WordCard(
                                item = item,
                                progress = store.items[item.id],
                                expanded = expandedWordId == item.id,
                                showPronunciation = settings.showPronunciation,
                                showMeaningDefault = settings.showMeaning,
                                onClick = {
                                    expandedWordId = if (expandedWordId == item.id) null else item.id
                                },
                                onFavorite = { scope.launch { store.toggleFavorite(item.id) } },
                                onSpeak = { speakText(item.prompt) },
                                onRate = { rating ->
                                    scope.launch { store.rateWord(item.id, rating, language.id) }
                                },
                            )
                        }
                    }
                    else -> item {
                        if (practiceSession == null) {
                            PracticeIntroCard(
                                language = language,
                                allItems = allItems,
                                settings = settings,
                                selectedType = practiceType,
                                onType = { practiceType = it },
                                onStart = { startSession(review = false) },
                            )
                        } else {
                            val session = practiceSession
                            if (session != null) {
                                QuizCard(
                                    session = session,
                                    language = language,
                                    allItems = allItems,
                                    settings = settings,
                                    voiceReady = voice.ready,
                                    onSpeak = { speakText(it) },
                                    onRecord = { correct -> recordAnswer(session, correct, review = false) },
                                    onNext = { nextQuestion(review = false) },
                                    onQuit = { quitSession(review = false) },
                                )
                            }
                        }
                    }
                }
                1 -> item {
                    StatsContent(
                        store = store,
                        language = language,
                        allItems = allItems,
                        now = now,
                        settings = settings,
                    )
                }
                2 -> {
                    val reviewItems = filterReviewItems(allItems, store.items, reviewFilter, now)
                    item {
                        ReviewFilterRow(selected = reviewFilter, onSelect = { reviewFilter = it })
                    }
                    if (reviewSession == null) {
                        item {
                            ReviewIntroCard(
                                dueCount = reviewItems.size,
                                total = allItems.size,
                                limit = settings.reviewLimit,
                                reviewGoal = settings.reviewGoal,
                                reviewToday = today?.reviewed ?: 0,
                                filterLabel = reviewFilter.label,
                                onStart = { startSession(review = true, reviewFilterForStart = reviewFilter) },
                            )
                        }
                        if (reviewItems.isEmpty()) {
                            item {
                                NoticeCard(text = "${reviewFilter.label}：当前没有条目。", isError = false)
                            }
                        } else {
                            items(reviewItems, key = { it.id }) { item ->
                                ReviewItemRow(
                                    item = item,
                                    progress = store.items[item.id],
                                    onSpeak = { speakText(item.prompt) },
                                )
                            }
                        }
                    } else {
                        item {
                            val session = reviewSession
                            if (session != null) {
                                QuizCard(
                                    session = session,
                                    language = language,
                                    allItems = allItems,
                                    settings = settings,
                                    voiceReady = voice.ready,
                                    onSpeak = { speakText(it) },
                                    onRecord = { correct -> recordAnswer(session, correct, review = true) },
                                    onNext = { nextQuestion(review = true) },
                                    onQuit = { quitSession(review = true) },
                                )
                            }
                        }
                    }
                }
                else -> item {
                    SettingsContent(
                        settings = settings,
                        language = language,
                        voiceReady = voice.ready,
                        speechLocale = speechLocale,
                        onUpdate = { transform ->
                            scope.launch { store.updateSettings(transform) }
                        },
                        onSelectLanguage = { id ->
                            checkpointStudy()
                            scope.launch {
                                store.selectLanguage(id)
                                expandedWordId = null
                                practiceSession = null
                                reviewSession = null
                                wordCategory = null
                                letterChapter = null
                                selectedGlyph = null
                                selectedGlyphChapterTitle = ""
                            }
                        },
                        onSpeechRate = { slow ->
                            scope.launch { store.updateSettings { it.copy(slowSpeech = slow) } }
                            if (voice.ready) {
                                voice.setRate(if (slow) SpeechRate.SLOW else SpeechRate.NORMAL)
                            }
                        },
                        onOpenInstall = {
                            if (!voice.openInstallInterface()) {
                                notice = "当前平台没有可打开的系统语音设置。"
                            }
                        },
                        onSpeak = { speakText(it) },
                        onClear = {
                            scope.launch {
                                store.clearProgress()
                                practiceSession = null
                                reviewSession = null
                                expandedWordId = null
                                notice = "学习记录已清除。"
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun speechLocaleFor(id: String): SpeechLocale = when (id) {
    "ja" -> SpeechLocale.JAPANESE
    "ko" -> SpeechLocale.KOREAN
    "de" -> SpeechLocale.GERMAN
    "ru" -> SpeechLocale.RUSSIAN
    "zh" -> SpeechLocale.CHINESE_SIMPLIFIED
    else -> SpeechLocale.ENGLISH
}

/**
 * Turns a script-table cell into text the installed TTS engine pronounces naturally.
 * Latin/Cyrillic alphabet rows carry both cases ("A a"); Chinese pinyin cells are mapped to
 * representative characters because a zh-CN engine otherwise reads Latin letters as English.
 */
private fun speakableGlyph(languageId: String, glyph: ScriptGlyph): String {
    val raw = glyph.glyph.trim()
    if (raw.isEmpty()) return raw
    if (languageId == "en" || languageId == "de" || languageId == "ru") {
        return raw.substringBefore(' ').trim().ifEmpty { raw }
    }
    if (languageId != "zh") return raw
    return chinesePinyinSpeech[raw.lowercase()] ?: raw
}

private val chinesePinyinSpeech = mapOf(
    "b" to "玻", "p" to "坡", "m" to "摸", "f" to "佛", "d" to "得", "t" to "特",
    "n" to "讷", "l" to "勒", "g" to "哥", "k" to "科", "h" to "喝", "j" to "鸡",
    "q" to "七", "x" to "西", "zh" to "知", "ch" to "吃", "sh" to "诗", "r" to "日",
    "z" to "资", "c" to "雌", "s" to "思", "y" to "衣", "w" to "乌",
    "a" to "啊", "o" to "喔", "e" to "鹅", "i" to "衣", "u" to "乌", "ü" to "迂",
    "ai" to "哀", "ei" to "诶", "ui" to "威", "ao" to "熬", "ou" to "欧", "iu" to "优",
    "ie" to "耶", "üe" to "约", "er" to "儿", "an" to "安", "en" to "恩", "in" to "因",
    "un" to "温", "ün" to "晕", "ang" to "昂", "eng" to "鞥", "ing" to "英", "ong" to "东",
    "zhi" to "知", "shi" to "诗", "ri" to "日", "zi" to "资", "ci" to "雌", "si" to "思",
    "yi" to "衣", "wu" to "乌", "yu" to "鱼", "ye" to "耶", "yue" to "约", "yuan" to "冤",
    "yin" to "因", "yun" to "晕", "ying" to "英",
    "mā" to "妈", "má" to "麻", "mǎ" to "马", "mà" to "骂", "ma" to "吗",
)

private fun formatDuration(seconds: Long): String {
    val s = seconds.coerceAtLeast(0L)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "${h}小时${m}分" else if (m > 0) "${m}分${sec}秒" else "${sec}秒"
}

private fun formatDayShort(day: String): String = day.substringAfterLast('-').trimStart('0').ifBlank { "0" }

private enum class ReviewFilter(val label: String) {
    DUE("今日待复习"),
    NEW_WORDS("生词本"),
    FAVORITES("收藏"),
    WRONG("错题本"),
    MASTERED("已掌握"),
    ALL("全部记录"),
}

private fun filterReviewItems(
    items: List<LearnableItem>,
    progress: Map<String, ItemProgress>,
    filter: ReviewFilter,
    now: Long,
): List<LearnableItem> = when (filter) {
    ReviewFilter.DUE -> items.filter { isDue(progress[it.id], now) }
    ReviewFilter.NEW_WORDS -> items.filter { item ->
        val p = progress[item.id]
        p != null && (
            p.lastRating == WordRating.UNKNOWN || p.lastRating == WordRating.FUZZY ||
                (p.seen > 0 && p.streak < 3)
            )
    }
    ReviewFilter.FAVORITES -> items.filter { progress[it.id]?.favorite == true }
    ReviewFilter.WRONG -> items.filter { item ->
        val p = progress[item.id]
        p != null && (p.lastCorrect == false || p.wrong > 0)
    }
    ReviewFilter.MASTERED -> items.filter { (progress[it.id]?.streak ?: 0) >= 3 }
    ReviewFilter.ALL -> items.filter { progress[it.id] != null }
}

private fun isDue(progress: ItemProgress?, now: Long): Boolean =
    progress != null && progress.dueAt > 0L && progress.dueAt <= now

private fun correctAnswer(item: LearnableItem, type: QuestionType): String = when (type) {
    QuestionType.WORD_TO_MEANING -> item.meaning
    QuestionType.MEANING_TO_WORD, QuestionType.LISTENING -> item.prompt
    QuestionType.LETTER -> item.romanization.ifBlank { item.pronunciation }
    else -> item.meaning
}

private fun choicePool(item: LearnableItem, type: QuestionType, allItems: List<LearnableItem>): List<String> =
    when (type) {
        QuestionType.WORD_TO_MEANING -> allItems.filter { it.kind == ItemKind.Word }.map { it.meaning }
        QuestionType.MEANING_TO_WORD, QuestionType.LISTENING ->
            allItems.filter { it.kind == ItemKind.Word }.map { it.prompt }
        QuestionType.LETTER -> allItems.filter { it.kind == ItemKind.Letter }
            .map { it.romanization.ifBlank { it.pronunciation } }
        else -> listOf(correctAnswer(item, type))
    }

private enum class QuestionType(val label: String) {
    WORD_TO_MEANING("词→释义"),
    MEANING_TO_WORD("释义→词"),
    LISTENING("听音选词"),
    LETTER("字母/音节"),
    RANDOM("随机"),
    WRONG_RETRY("错题重练"),
}

private fun resolveQuestionType(requested: QuestionType, item: LearnableItem, random: Random = Random.Default): QuestionType {
    if (item.kind == ItemKind.Letter) return QuestionType.LETTER
    return when (requested) {
        QuestionType.RANDOM, QuestionType.WRONG_RETRY, QuestionType.LETTER ->
            listOf(QuestionType.WORD_TO_MEANING, QuestionType.MEANING_TO_WORD, QuestionType.LISTENING)
                .random(random)
        else -> requested
    }
}

private data class Question(val item: LearnableItem, val type: QuestionType) {
    val key: String get() = "${item.id}:${type.name}"
}

private data class QuizSession(
    val questions: List<Question>,
    val index: Int = 0,
    val correct: Int = 0,
    val answered: Int = 0,
    val startedAt: Long,
)

@Composable
private fun LanguagePicker(current: LanguageDef, onSelect: (LanguageDef) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(LanguageCatalog.languages, key = { it.id }) { language ->
            val selected = language.id == current.id
            Card(
                modifier = Modifier
                    .width(108.dp)
                    .clickable { onSelect(language) },
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        language.nativeName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(language.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun EntryGuideCard(entryText: String, taps: Int, onDismiss: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("欢迎使用语言学习模式", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "这里是 UniCanta 内置的离线语言学习主页，支持英语、日语、韩语、德语、俄语、中文的字母/音节、单词、练习、复习和统计。",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "要回到原来的 UniCanta：连续点击首页上的「$entryText」$taps 次。默认会直接进入原主页；如果开启了隐藏入口验证，会再要求九宫格、密码或生物识别。",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "隐藏入口文字、点击次数和验证方式可在 UniCanta 原版设置页修改。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text("知道了，开始学习")
            }
        }
    }
}

@Composable
private fun NoticeCard(text: String, isError: Boolean) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(12.dp),
            color = if (isError) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SummaryCard(
    language: LanguageDef,
    todayAnswered: Int,
    dailyGoal: Int,
    reviewToday: Int,
    reviewGoal: Int,
    learnedCount: Int,
    totalItems: Int,
    streak: Int,
    duration: Long,
    continueLabel: String,
    onContinue: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(language.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("${language.nativeName} · ${language.scriptLabel}", style = MaterialTheme.typography.bodySmall)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("已学 $learnedCount / $totalItems", style = MaterialTheme.typography.labelLarge)
                    Text("连续 $streak 天", style = MaterialTheme.typography.labelSmall)
                }
            }
            Text("今日目标 $todayAnswered / $dailyGoal 题 · 复习 $reviewToday / $reviewGoal 条 · 今日 ${formatDuration(duration)}", style = MaterialTheme.typography.bodySmall)
            ProgressBar(fraction = if (dailyGoal <= 0) 1f else (todayAnswered.toFloat() / dailyGoal).coerceIn(0f, 1f))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Metric("已学", "$learnedCount")
                Metric("今日作答", todayAnswered.toString())
                Metric("今日复习", reviewToday.toString())
            }
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text(continueLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(8.dp)
                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)),
        )
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(value, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LearningSectionSelector(section: Int, onSelect: (Int) -> Unit) {
    val labels = listOf("首页", "字母", "单词", "练习")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        labels.forEachIndexed { index, label ->
            val modifier = Modifier.weight(1f)
            if (section == index) {
                Button(onClick = { onSelect(index) }, modifier = modifier, contentPadding = PaddingValues(vertical = 8.dp)) {
                    Text(label, maxLines = 1)
                }
            } else {
                OutlinedButton(onClick = { onSelect(index) }, modifier = modifier, contentPadding = PaddingValues(vertical = 8.dp)) {
                    Text(label, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun BottomNav(tab: Int, onSelect: (Int) -> Unit) {
    val labels = listOf("学习", "记录", "复习", "我的")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val modifier = Modifier.weight(1f)
            if (tab == index) {
                Button(onClick = { onSelect(index) }, modifier = modifier, contentPadding = PaddingValues(vertical = 8.dp)) {
                    Text(label, maxLines = 1)
                }
            } else {
                OutlinedButton(onClick = { onSelect(index) }, modifier = modifier, contentPadding = PaddingValues(vertical = 8.dp)) {
                    Text(label, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun HomeContent(
    language: LanguageDef,
    todayAnswered: Int,
    dueCount: Int,
    favorites: Int,
    streak: Int,
    totalDuration: Long,
    onGrid: () -> Unit,
    onWords: () -> Unit,
    onQuiz: () -> Unit,
    onReview: () -> Unit,
    onStats: () -> Unit,
    onSettings: () -> Unit,
    onOpenOriginalHome: (() -> Unit)?,
    secretText: String?,
    onSecretTap: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (secretText != null) {
            Text(
                text = secretText,
                modifier = Modifier.fillMaxWidth().clickable { onSecretTap() }.padding(vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("学习入口", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        HomeTile("字母 / 假名 / 音节", "${language.scriptLabel} · 点击卡片听发音") { onGrid() }
        HomeTile("单词卡", "${LanguageCatalog.words(language).size} 个常用词，按分类浏览") { onWords() }
        HomeTile("练习", "六种题型：词义、拼写、听力、字母音节、随机、错题重练") { onQuiz() }
        HomeTile("复习", if (dueCount == 0) "现在没有到期条目" else "$dueCount 个条目已到期") { onReview() }
        HomeTile("统计", "今日 $todayAnswered 题 · 连续 $streak 天 · 累计 ${formatDuration(totalDuration)}") { onStats() }
        HomeTile("学习设置", "每日目标、发音/语速、题量、答案展示") { onSettings() }
        if (favorites > 0) {
            Text("已收藏 $favorites 个单词", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onOpenOriginalHome != null) {
            HomeTile("返回原首页", "回到 UniCanta 主功能") { onOpenOriginalHome() }
        }
    }
}

@Composable
private fun HomeTile(title: String, subtitle: String, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@Composable
private fun LetterChapterFilter(
    chapters: List<ScriptChapter>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            if (selected == null) Button(onClick = { onSelect(null) }) { Text("全部") }
            else OutlinedButton(onClick = { onSelect(null) }) { Text("全部") }
        }
        items(chapters, key = { it.title }) { chapter ->
            if (selected == chapter.title) Button(onClick = { onSelect(chapter.title) }) { Text(chapter.title) }
            else OutlinedButton(onClick = { onSelect(chapter.title) }) { Text(chapter.title) }
        }
    }
}

@Composable
private fun LetterChapterCard(
    chapter: ScriptChapter,
    language: LanguageDef,
    progress: Map<String, ItemProgress>,
    repeatCount: Int,
    onGlyph: (ScriptGlyph) -> Unit,
    onSpeakChapter: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(chapter.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(chapter.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSpeakChapter, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                    Text("顺序朗读", maxLines = 1)
                }
                Text(
                    "点击字母听发音 · 重复 ${repeatCount.coerceIn(1, 5)} 次",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
            chapter.glyphs.chunked(5).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    row.forEach { glyph ->
                        val itemId = "letter:${language.id}:${chapter.title}:${glyph.glyph}"
                        val p = progress[itemId]
                        val exposures = p?.exposures ?: 0
                        val seen = p?.seen ?: 0
                        val mastered = (p?.streak ?: 0) >= 3
                        val learning = exposures > 0 || seen > 0
                        val stateLabel = when {
                            mastered -> "已掌握"
                            learning -> "学习中"
                            else -> "未学习"
                        }
                        Card(
                            modifier = Modifier.weight(1f).height(88.dp).clickable { onGlyph(glyph) },
                            colors = CardDefaults.cardColors(
                                containerColor = when {
                                    mastered -> MaterialTheme.colorScheme.tertiaryContainer
                                    learning -> MaterialTheme.colorScheme.secondaryContainer
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                },
                            ),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(glyph.glyph, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(glyph.romanization, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("$stateLabel · ${exposures}次", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun GlyphDetailCard(
    chapterTitle: String,
    glyph: ScriptGlyph,
    language: LanguageDef,
    onSpeak: () -> Unit,
) {
    val example = remember(glyph.glyph, language.id) { findGlyphExample(glyph.glyph, language) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(glyph.glyph, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("$chapterTitle · 字母详情", style = MaterialTheme.typography.labelMedium)
                    Text("罗马音/拼音：${glyph.romanization.ifBlank { "—" }}", style = MaterialTheme.typography.bodyMedium)
                    Text("音标/发音：${glyph.pronunciation.ifBlank { glyph.romanization.ifBlank { "—" } }}", style = MaterialTheme.typography.bodyMedium)
                }
                TextButton(onClick = onSpeak) { Text("再听一次") }
            }
            Text(
                "发音说明：${glyph.hint.ifBlank { "点击卡片即可听发音，注意口型和声调。" }}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (!example.isNullOrBlank()) {
                Text("示例单词：$example", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun findGlyphExample(glyph: String, language: LanguageDef): String? {
    if (language.id == "ja" || language.id == "ko" || language.id == "ru" ||
        language.id == "zh" || language.id == "de"
    ) {
        val direct = language.words.firstOrNull { w ->
            w.term.contains(glyph, ignoreCase = true) ||
                (w.romanization.isNotBlank() && glyph.isNotBlank() &&
                    w.romanization.lowercase().startsWith(glyph.lowercase()))
        }
        if (direct != null) return "${direct.term}（${direct.meaning}）"
    }
    val key = glyph.trim().substringAfterLast(' ').lowercase()
    if (key.isBlank()) return null
    return language.words.firstOrNull { w ->
        w.term.lowercase().startsWith(key) || w.term.lowercase().contains(key)
    }?.let { "${it.term}（${it.meaning}）" }
}

@Composable
private fun WordCategoryFilter(selected: WordCategory?, onSelect: (WordCategory?) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            if (selected == null) Button(onClick = { onSelect(null) }) { Text("全部") }
            else OutlinedButton(onClick = { onSelect(null) }) { Text("全部") }
        }
        items(WordCategory.entries.toList(), key = { it.name }) { category ->
            if (selected == category) Button(onClick = { onSelect(category) }) { Text(category.label) }
            else OutlinedButton(onClick = { onSelect(category) }) { Text(category.label) }
        }
    }
}

@Composable
private fun WordCard(
    item: LearnableItem,
    progress: ItemProgress?,
    expanded: Boolean,
    showPronunciation: Boolean,
    showMeaningDefault: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
    onSpeak: () -> Unit,
    onRate: (WordRating) -> Unit,
) {
    var revealed by remember(item.id, showMeaningDefault) { mutableStateOf(showMeaningDefault) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.prompt, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    if (showPronunciation) {
                        val pron = item.pronunciation.ifBlank { item.romanization }
                        if (pron.isNotBlank()) {
                            Text(pron, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                TextButton(onClick = onSpeak) { Text("发音") }
                TextButton(onClick = onFavorite) { Text(if (progress?.favorite == true) "★" else "☆") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { revealed = !revealed }) { Text(if (revealed) "隐藏释义" else "显示释义") }
                if (revealed) {
                    Text(item.meaning, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                } else {
                    Text("释义已隐藏", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (item.category != null) {
                Text(item.category!!.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { onRate(WordRating.UNKNOWN) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 6.dp)) {
                    Text("不认识", maxLines = 1)
                }
                OutlinedButton(onClick = { onRate(WordRating.FUZZY) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 6.dp)) {
                    Text("模糊", maxLines = 1)
                }
                Button(onClick = { onRate(WordRating.KNOWN) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 6.dp)) {
                    Text("认识", maxLines = 1)
                }
            }
            val ratingText = when (progress?.lastRating) {
                WordRating.UNKNOWN -> "上次：不认识"
                WordRating.FUZZY -> "上次：模糊"
                WordRating.KNOWN -> "上次：认识"
                null -> "尚未自评"
            }
            Text(
                "$ratingText · 复习 ${progress?.seen ?: 0} 次 · 连续 ${progress?.streak ?: 0}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onClick) { Text(if (expanded) "收起例句" else "展开例句") }
            if (expanded) {
                if (item.example.isNotBlank()) Text(item.example, style = MaterialTheme.typography.bodySmall)
                if (item.exampleTranslation.isNotBlank()) {
                    Text(item.exampleTranslation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PracticeIntroCard(
    language: LanguageDef,
    allItems: List<LearnableItem>,
    settings: LearningSettings,
    selectedType: QuestionType,
    onType: (QuestionType) -> Unit,
    onStart: () -> Unit,
) {
    Card {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${language.name} 练习", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("题型", style = MaterialTheme.typography.labelMedium)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                QuestionType.entries.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEach { type ->
                            val modifier = Modifier.weight(1f)
                            if (type == selectedType) Button(onClick = { onType(type) }, modifier = modifier, contentPadding = PaddingValues(vertical = 8.dp)) {
                                Text(type.label, maxLines = 1)
                            } else OutlinedButton(onClick = { onType(type) }, modifier = modifier, contentPadding = PaddingValues(vertical = 8.dp)) {
                                Text(type.label, maxLines = 1)
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            val limitText = if (settings.quizLength > 0) "本轮最多 ${settings.quizLength} 题" else "本轮覆盖全部候选条目"
            Text("共 ${allItems.size} 个条目；$limitText。听力题依赖系统语音引擎。", style = MaterialTheme.typography.bodySmall)
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("开始练习") }
        }
    }
}

@Composable
private fun ReviewFilterRow(selected: ReviewFilter, onSelect: (ReviewFilter) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(ReviewFilter.entries.toList(), key = { it.name }) { filter ->
            if (filter == selected) Button(onClick = { onSelect(filter) }) { Text(filter.label) }
            else OutlinedButton(onClick = { onSelect(filter) }) { Text(filter.label) }
        }
    }
}

@Composable
private fun ReviewItemRow(item: LearnableItem, progress: ItemProgress?, onSpeak: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.prompt, fontWeight = FontWeight.SemiBold)
                Text(item.meaning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val status = when {
                    (progress?.streak ?: 0) >= 3 -> "已掌握"
                    progress?.lastRating == WordRating.UNKNOWN -> "不认识"
                    progress?.lastRating == WordRating.FUZZY -> "模糊"
                    (progress?.seen ?: 0) > 0 -> "学习中"
                    else -> "未学习"
                }
                Text(
                    "$status · 学习 ${progress?.exposures ?: 0} 次 · 复习 ${progress?.seen ?: 0} 次",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            TextButton(onClick = onSpeak) { Text("发音") }
            if (progress?.favorite == true) Text("★")
        }
    }
}

@Composable
private fun ReviewIntroCard(
    dueCount: Int,
    total: Int,
    limit: Int,
    reviewGoal: Int,
    reviewToday: Int,
    filterLabel: String,
    onStart: () -> Unit,
) {
    Card {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("复习 · $filterLabel", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("今日复习目标 $reviewToday / $reviewGoal 条", style = MaterialTheme.typography.bodySmall)
            ProgressBar(fraction = if (reviewGoal <= 0) 1f else (reviewToday.toFloat() / reviewGoal).coerceIn(0f, 1f))
            Text(
                if (dueCount == 0) "当前筛选下没有条目（共 $total 条）。可切换上方筛选查看生词、收藏、错题、已掌握和全部记录。"
                else "当前筛选有 $dueCount 条" + if (limit > 0) "，本轮最多复习 $limit 条。" else "。",
            )
            Button(onClick = onStart, enabled = dueCount > 0, modifier = Modifier.fillMaxWidth()) { Text("开始本轮复习") }
        }
    }
}

@Composable
private fun QuizCard(
    session: QuizSession,
    language: LanguageDef,
    allItems: List<LearnableItem>,
    settings: LearningSettings,
    voiceReady: Boolean,
    onSpeak: (String) -> Unit,
    onRecord: (Boolean) -> Unit,
    onNext: () -> Unit,
    onQuit: () -> Unit,
) {
    val q = session.questions[session.index]
    val item = q.item
    val answer = correctAnswer(item, q.type)
    val options = remember(q.key, language.id) {
        LanguageLearningMath.shuffledChoices(answer, choicePool(item, q.type, allItems), 4)
    }
    var selected by remember(q.key) { mutableStateOf<String?>(null) }
    var recorded by remember(q.key) { mutableStateOf(false) }
    val isLast = session.index + 1 >= session.questions.size
    val shouldAutoSpeak = voiceReady && settings.autoPlay && when (q.type) {
        QuestionType.LISTENING, QuestionType.LETTER, QuestionType.WORD_TO_MEANING -> true
        else -> false
    }
    LaunchedEffect(q.key, settings.autoPlay, voiceReady) {
        if (shouldAutoSpeak) onSpeak(item.prompt)
    }
    Card {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${session.index + 1} / ${session.questions.size}", modifier = Modifier.weight(1f))
                TextButton(onClick = onQuit) { Text("退出") }
            }
            Text(q.type.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            when (q.type) {
                QuestionType.LISTENING -> {
                    Text("听发音，选择你听到的词", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onSpeak(item.prompt) },
                            enabled = voiceReady,
                        ) { Text("播放 / 再听一次") }
                        if (settings.showPronunciation) {
                            Text(
                                if (selected == null) "答案在选择后显示" else item.pronunciation.ifBlank { item.romanization },
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                    }
                    if (!voiceReady) {
                        Text("当前平台没有可用语音，听力题暂时只能靠猜测；可在设置中查看语音状态。", style = MaterialTheme.typography.bodySmall)
                    }
                }
                QuestionType.MEANING_TO_WORD -> {
                    Text("根据释义选择对应单词", style = MaterialTheme.typography.labelSmall)
                    Text(item.meaning, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
                QuestionType.WORD_TO_MEANING -> {
                    Text(item.prompt, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    if (settings.showPronunciation) {
                        val pron = item.pronunciation.ifBlank { item.romanization }
                        if (pron.isNotBlank()) Text(pron, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                QuestionType.LETTER -> {
                    Text(item.prompt, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onSpeak(item.prompt) }, enabled = voiceReady) { Text("听发音") }
                        Text("选择读音", style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterVertically))
                    }
                }
                else -> Text(item.prompt, style = MaterialTheme.typography.headlineSmall)
            }
            options.forEach { option ->
                val isRight = option == answer
                val tint = when {
                    selected == null -> MaterialTheme.colorScheme.surfaceVariant
                    isRight -> MaterialTheme.colorScheme.tertiaryContainer
                    selected == option -> MaterialTheme.colorScheme.errorContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
                OutlinedButton(
                    onClick = {
                        if (selected == null) {
                            selected = option
                            if (!recorded) {
                                recorded = true
                                onRecord(isRight)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        option,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tint, RoundedCornerShape(8.dp))
                            .padding(8.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (selected != null) {
                val right = selected == answer
                Text(
                    if (right) "回答正确" else "回答错误，正确答案：$answer",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (right) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                if (item.kind == ItemKind.Word) {
                    if (item.example.isNotBlank()) Text(item.example, style = MaterialTheme.typography.bodySmall)
                    if (item.exampleTranslation.isNotBlank()) {
                        Text(item.exampleTranslation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val pron = item.pronunciation.ifBlank { item.romanization }
                    if (settings.showPronunciation && pron.isNotBlank()) {
                        Text("读音：$pron", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    if (item.romanization.isNotBlank()) Text("读音：${item.romanization}", style = MaterialTheme.typography.bodySmall)
                    if (item.pronunciation.isNotBlank() && item.pronunciation != item.romanization) {
                        Text(item.pronunciation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Button(onClick = onNext, modifier = Modifier.fillMaxWidth()) {
                    Text(if (isLast) "完成本轮" else "下一题")
                }
            }
        }
    }
}

@Composable
private fun StatsContent(
    store: LanguageLearningStore,
    language: LanguageDef,
    allItems: List<LearnableItem>,
    now: Long,
    settings: LearningSettings,
) {
    val langDaily = store.languageDaily[language.id].orEmpty()
    val todayKey = LanguageLearningStore.localDay(now)
    val today = langDaily[todayKey]
    val answered = langDaily.values.sumOf { it.answered }
    val correct = langDaily.values.sumOf { it.correct }
    val duration = langDaily.values.sumOf { it.durationSeconds }
    val due = allItems.count { isDue(store.items[it.id], now) }
    val mastered = allItems.count { (store.items[it.id]?.streak ?: 0) >= 3 }
    val streak = LanguageLearningStore.streakDays(langDaily, now)
    val wordItems = allItems.filter { it.kind == ItemKind.Word }
    val letterItems = allItems.filter { it.kind == ItemKind.Letter }
    val learnedWords = wordItems.count { item ->
        val p = store.items[item.id]
        p != null && (p.seen > 0 || p.exposures > 0)
    }
    val wordStudyCount = wordItems.sumOf { store.items[it.id]?.seen ?: 0 }
    val letterExposureCount = letterItems.sumOf { store.items[it.id]?.exposures ?: 0 }
    val reviewedTotal = langDaily.values.sumOf { it.reviewed }
    val studyDays = langDaily.values.count { it.answered > 0 || it.reviewed > 0 || it.exposures > 0 }
    val days = LanguageLearningStore.recentDays(now, 28)
    var trendRange by remember { mutableIntStateOf(7) }
    val trendDays = remember(now, trendRange) { LanguageLearningStore.recentDays(now, trendRange) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${language.name} 统计", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Metric("累计作答", answered.toString())
                    Metric("正确率", if (answered == 0) "—" else "${correct * 100 / answered}%")
                    Metric("掌握条目", "$mastered / ${allItems.size}")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Metric("到期复习", due.toString())
                    Metric("练习轮次", (store.languageSessions[language.id] ?: 0).toString())
                    Metric("连续天数", streak.toString())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Metric("累计时长", formatDuration(duration))
                    Metric("今日时长", formatDuration(today?.durationSeconds ?: 0L))
                    Metric("今日复习", "${today?.reviewed ?: 0}/${settings.reviewGoal}")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Metric("累计学习单词", "$learnedWords / ${wordItems.size}")
                    Metric("单词学习次数", wordStudyCount.toString())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Metric("字母学习次数", letterExposureCount.toString())
                    Metric("复习次数", reviewedTotal.toString())
                    Metric("累计学习天数", studyDays.toString())
                }
            }
        }
        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("学习日历 · 最近 28 天", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                days.chunked(7).forEach { week ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        week.forEach { day ->
                            val stat = langDaily[day]
                            val count = stat?.answered ?: 0
                            val level = when {
                                count >= 20 -> 4
                                count >= 10 -> 3
                                count >= 5 -> 2
                                count >= 1 -> 1
                                else -> 0
                            }
                            val tint = when (level) {
                                4 -> MaterialTheme.colorScheme.primary
                                3 -> MaterialTheme.colorScheme.primaryContainer
                                2 -> MaterialTheme.colorScheme.secondaryContainer
                                1 -> MaterialTheme.colorScheme.surfaceVariant
                                else -> MaterialTheme.colorScheme.surface
                            }
                            Card(
                                modifier = Modifier.weight(1f).height(40.dp),
                                colors = CardDefaults.cardColors(containerColor = tint),
                            ) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        formatDayShort(day),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (level == 4) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                        repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("学习趋势", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (trendRange == 7) Button(onClick = { trendRange = 7 }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("7天") }
                    else OutlinedButton(onClick = { trendRange = 7 }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("7天") }
                    Spacer(Modifier.width(6.dp))
                    if (trendRange == 30) Button(onClick = { trendRange = 30 }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("30天") }
                    else OutlinedButton(onClick = { trendRange = 30 }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("30天") }
                }
                val maxAnswered = trendDays.maxOfOrNull { langDaily[it]?.answered ?: 0 }?.coerceAtLeast(1) ?: 1
                trendDays.forEach { day ->
                    val stat = langDaily[day]
                    val count = stat?.answered ?: 0
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(day.substring(5), style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(44.dp))
                        Box(
                            modifier = Modifier.weight(1f).height(10.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(5.dp)),
                        ) {
                            if (count > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth((count.toFloat() / maxAnswered).coerceIn(0f, 1f))
                                        .height(10.dp)
                                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(5.dp)),
                                )
                            }
                        }
                        Text("$count", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(32.dp), textAlign = TextAlign.End)
                    }
                }
            }
        }
        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("各语言总览", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                LanguageCatalog.languages.forEach { lang ->
                    val d = store.languageDaily[lang.id].orEmpty()
                    val a = d.values.sumOf { it.answered }
                    val secs = d.values.sumOf { it.durationSeconds }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(lang.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Text("$a 题 · ${formatDuration(secs)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsContent(
    settings: LearningSettings,
    language: LanguageDef,
    voiceReady: Boolean,
    speechLocale: SpeechLocale,
    onUpdate: ((LearningSettings) -> LearningSettings) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onSpeechRate: (Boolean) -> Unit,
    onOpenInstall: () -> Unit,
    onSpeak: (String) -> Unit,
    onClear: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("学习目标", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                ChoiceRow(
                    label = "每日题量目标",
                    options = listOf(10, 20, 30, 50),
                    selected = settings.dailyGoal,
                    format = { "$it 题" },
                    onSelect = { value -> onUpdate { it.copy(dailyGoal = value) } },
                )
                ChoiceRow(
                    label = "每日复习目标",
                    options = listOf(10, 20, 30, 50),
                    selected = settings.reviewGoal,
                    format = { "$it 条" },
                    onSelect = { value -> onUpdate { it.copy(reviewGoal = value) } },
                )
                ChoiceRow(
                    label = "每轮练习题量",
                    options = listOf(10, 20, 30, 0),
                    selected = settings.quizLength,
                    format = { if (it == 0) "全部" else "$it 题" },
                    onSelect = { value -> onUpdate { it.copy(quizLength = value) } },
                )
                ChoiceRow(
                    label = "每次复习上限",
                    options = listOf(10, 20, 0),
                    selected = settings.reviewLimit,
                    format = { if (it == 0) "全部" else "$it 条" },
                    onSelect = { value -> onUpdate { it.copy(reviewLimit = value) } },
                )
            }
        }
        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("发音与显示", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                ToggleRow("显示 IPA / 罗马音 / 拼音", settings.showPronunciation) { value ->
                    onUpdate { it.copy(showPronunciation = value) }
                }
                ToggleRow("单词卡默认显示释义", settings.showMeaning) { value ->
                    onUpdate { it.copy(showMeaning = value) }
                }
                ToggleRow("自动播放发音", settings.autoPlay) { value ->
                    onUpdate { it.copy(autoPlay = value) }
                }
                ToggleRow("慢速语音（0.5x）", settings.slowSpeech) { value ->
                    onSpeechRate(value)
                }
                ChoiceRow(
                    label = "重复朗读次数",
                    options = listOf(1, 2, 3, 5),
                    selected = settings.repeatCount,
                    format = { "$it 次" },
                    onSelect = { value -> onUpdate { it.copy(repeatCount = value) } },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("语音状态：", style = MaterialTheme.typography.bodySmall)
                    Text(
                        if (voiceReady) "就绪（$speechLocale）" else "不可用 / 未就绪",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (voiceReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
                if (voiceReady) {
                    TextButton(onClick = { onSpeak(sampleSpeech(language.id)) }) { Text("试听当前语言") }
                } else {
                    OutlinedButton(onClick = onOpenInstall, modifier = Modifier.fillMaxWidth()) {
                        Text("打开系统语音设置 / 安装语音数据")
                    }
                }
            }
        }
        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("学习提醒", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                ToggleRow("开启每日提醒", settings.reminderEnabled) { value ->
                    onUpdate { it.copy(reminderEnabled = value) }
                }
                Text("提醒时间", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("08:00", "12:00", "20:00", "22:00").forEach { time ->
                        val modifier = Modifier.weight(1f)
                        if (settings.reminderTime == time) Button(onClick = { onUpdate { it.copy(reminderTime = time) } }, modifier = modifier, contentPadding = PaddingValues(vertical = 6.dp)) {
                            Text(time, maxLines = 1)
                        } else OutlinedButton(onClick = { onUpdate { it.copy(reminderTime = time) } }, modifier = modifier, contentPadding = PaddingValues(vertical = 6.dp)) {
                            Text(time, maxLines = 1)
                        }
                    }
                }
                Text("开启后由系统在设定时间发送本地提醒；请确保系统已允许 UniCanta 发送通知。", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("默认语言", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("当前学习语言；切换后会立即作为本模块保存的选中语言。", style = MaterialTheme.typography.bodySmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(LanguageCatalog.languages, key = { it.id }) { lang ->
                        if (lang.id == language.id) Button(onClick = { onSelectLanguage(lang.id) }) { Text(lang.name) }
                        else OutlinedButton(onClick = { onSelectLanguage(lang.id) }) { Text(lang.name) }
                    }
                }
            }
        }
        Card {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("数据", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("清除学习记录会删除所有语言的作答、收藏、时长、日历与统计，但保留当前学习设置。", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("清除学习记录")
                }
            }
        }
        Text(
            "学习设置会随进度一起写入本模块自己的离线存储；不会修改 UniCanta 的设置 proto。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清除学习记录？") },
            text = { Text("此操作只清除语言学习模块的记录，不能撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClear()
                }) { Text("确认清除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }
}

private fun sampleSpeech(languageId: String): String = when (languageId) {
    "ja" -> "こんにちは"
    "ko" -> "안녕하세요"
    "de" -> "Hallo"
    "ru" -> "Привет"
    "zh" -> "你好"
    else -> "Hello"
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (checked) Button(onClick = { onChange(false) }) { Text("开") }
        else OutlinedButton(onClick = { onChange(true) }) { Text("关") }
    }
}

@Composable
private fun ChoiceRow(
    label: String,
    options: List<Int>,
    selected: Int,
    format: (Int) -> String,
    onSelect: (Int) -> Unit,
) {
    Text(label, style = MaterialTheme.typography.labelMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        options.forEach { option ->
            val modifier = Modifier.weight(1f)
            if (option == selected) Button(onClick = { onSelect(option) }, modifier = modifier) { Text(format(option), maxLines = 1) }
            else OutlinedButton(onClick = { onSelect(option) }, modifier = modifier) { Text(format(option), maxLines = 1) }
        }
    }
}
