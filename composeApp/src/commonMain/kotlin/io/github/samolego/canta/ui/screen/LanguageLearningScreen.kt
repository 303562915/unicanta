package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import io.github.samolego.canta.ui.component.BottomBarItem
import io.github.samolego.canta.ui.component.FloatingPillBar
import io.github.samolego.canta.ui.component.dockBackdrop
import io.github.samolego.canta.ui.component.floatingBarInset
import io.github.samolego.canta.ui.component.rememberDockBackdrop
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSegment
import io.github.samolego.canta.ui.fl.FlSegmentedControl
import io.github.samolego.canta.util.SpeechLanguageStatus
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
 * @param onDisableLearningMode 关闭伪语言页面并回到原版 UniCanta。
 */
@Composable
fun LanguageLearningScreen(
    storage: AppBlobStorage? = null,
    onNavigateBack: (() -> Unit)? = null,
    onDisableLearningMode: (() -> Unit)? = null,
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
    val streak = LanguageLearningStore.streakDays(langDaily, now)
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
    var pageActive by remember { mutableStateOf(true) }
    var activeStart by remember { mutableStateOf(currentTimeMillis()) }

    val speechLocale = speechLocaleFor(language.id)
    var voiceStatus by remember { mutableStateOf(SpeechLanguageStatus.NOT_READY) }
    fun refreshVoiceStatus() {
        voiceStatus = if (voice.ready) voice.setLocale(speechLocale) else SpeechLanguageStatus.NOT_READY
    }
    LaunchedEffect(language.id, voice.ready) { refreshVoiceStatus() }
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
        refreshVoiceStatus()
    }

    fun prepareVoice(): Boolean {
        if (!voice.ready) {
            voiceStatus = SpeechLanguageStatus.NOT_READY
            notice = "语音引擎尚未就绪，请稍后重试。"
            return false
        }
        val status = voice.setLocale(speechLocale)
        voiceStatus = status
        if (!status.isAvailable) {
            notice = when (status) {
                SpeechLanguageStatus.MISSING_DATA -> "请先安装${language.name}语音数据，点击上方“去安装语音”。"
                else -> "当前系统语音引擎不支持${language.name}，请在系统语音设置中更换引擎或安装语音数据。"
            }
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

    val dockBackdrop = rememberDockBackdrop()
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize().dockBackdrop(dockBackdrop),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                ScreenTopBar(
                    title = "语言学习",
                    onNavigateBack = onNavigateBack,
                )
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(bottom = floatingBarInset()),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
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
            if (voice.ready && voiceStatus != SpeechLanguageStatus.NOT_READY && !voiceStatus.isAvailable) {
                item {
                    VoiceSetupCard(
                        language = language,
                        status = voiceStatus,
                        onInstall = {
                            if (!voice.openInstallInterface()) {
                                notice = "系统没有可用的语音设置页面。"
                            }
                        },
                        onRetry = { refreshVoiceStatus() },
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
            if (tab == 0) {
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
                    LearningSectionSelector(section = learnSection) {
                        learnSection = it
                    }
                }
            }
            when (tab) {
                0 -> when (learnSection) {
                    0 -> item {
                        HomeContent(
                            language = language,
                            onGrid = { learnSection = 1 },
                            onWords = { learnSection = 2 },
                            onQuiz = { learnSection = 3 },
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
                        val selected = selectedGlyph
                        if (selected != null) {
                            item {
                                GlyphDetailCard(
                                    chapterTitle = selectedGlyphChapterTitle,
                                    glyph = selected,
                                    language = language,
                                    onSpeak = { speakText(speakableGlyph(language.id, selected)) },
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
                                    voiceReady = voice.ready && voiceStatus.isAvailable,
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
                                    voiceReady = voice.ready && voiceStatus.isAvailable,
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
                        voiceStatus = voiceStatus,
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
                        onDisableLearningMode = onDisableLearningMode,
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
        FloatingPillBar(
            items = listOf(
                BottomBarItem("learn", FlGlyphs.voiceWave, "学习", tab == 0),
                BottomBarItem("stats", FlGlyphs.dashboard, "统计", tab == 1),
                BottomBarItem("review", FlGlyphs.refresh, "复习", tab == 2),
                BottomBarItem("settings", FlGlyphs.settings, "设置", tab == 3),
            ),
            onSelect = { key ->
                tab = when (key) {
                    "stats" -> 1
                    "review" -> 2
                    "settings" -> 3
                    else -> 0
                }
            },
            backdrop = dockBackdrop,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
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
private fun StudyCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
private fun ChoicePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedContainer: Color = MaterialTheme.colorScheme.primary,
    selectedContent: Color = MaterialTheme.colorScheme.onPrimary,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (selected) selectedContainer else scheme.surface,
        contentColor = if (selected) selectedContent else scheme.onSurfaceVariant,
        border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LanguagePicker(current: LanguageDef, onSelect: (LanguageDef) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(LanguageCatalog.languages, key = { it.id }) { language ->
            val selected = language.id == current.id
            Surface(
                modifier = Modifier.width(96.dp).clip(RoundedCornerShape(16.dp)).clickable { onSelect(language) },
                shape = RoundedCornerShape(16.dp),
                color = if (selected) scheme.primary else scheme.surface,
                contentColor = if (selected) scheme.onPrimary else scheme.onSurface,
                border = if (selected) null else BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = language.nativeName,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = language.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) scheme.onPrimary.copy(alpha = 0.78f) else scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceSetupCard(
    language: LanguageDef,
    status: SpeechLanguageStatus,
    onInstall: () -> Unit,
    onRetry: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val missing = status == SpeechLanguageStatus.MISSING_DATA
    StudyCard(containerColor = scheme.surface) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(modifier = Modifier.size(38.dp), shape = CircleShape, color = scheme.primaryContainer) {
                Box(contentAlignment = Alignment.Center) {
                    FlGlyphIcon(FlGlyphs.voiceWave, size = 20.dp, tint = scheme.onPrimaryContainer)
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (missing) "${language.name}语音数据未安装" else "${language.name}语音不可用",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (missing) "安装系统 ${language.name} 语音数据后即可离线播放发音，返回本页会自动重新检测。"
                    else "当前系统语音引擎不支持 ${language.name}，可在系统语音设置中更换引擎或安装语音数据。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onInstall,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 7.dp),
            ) { Text("去安装语音") }
            TextButton(onClick = onRetry) { Text("重新检测") }
        }
    }
}

@Composable
private fun NoticeCard(text: String, isError: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (isError) scheme.errorContainer.copy(alpha = 0.75f) else scheme.secondaryContainer.copy(alpha = 0.6f),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            color = if (isError) scheme.onErrorContainer else scheme.onSecondaryContainer,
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
    val scheme = MaterialTheme.colorScheme
    StudyCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(language.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "${language.nativeName} · ${language.scriptLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(shape = RoundedCornerShape(50), color = scheme.primaryContainer.copy(alpha = 0.7f)) {
                Text(
                    "连续 $streak 天",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onPrimaryContainer,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("今日学习", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text("$todayAnswered / $dailyGoal 题", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
            ProgressBar(fraction = if (dailyGoal <= 0) 1f else (todayAnswered.toFloat() / dailyGoal).coerceIn(0f, 1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            SummaryStat("已学", "$learnedCount / $totalItems", Modifier.weight(1f))
            SummaryStat("今日复习", "$reviewToday / $reviewGoal", Modifier.weight(1f))
            SummaryStat("今日时长", formatDuration(duration), Modifier.weight(1f))
        }
        Button(
            onClick = onContinue,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(continueLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SummaryStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
            .background(scheme.surfaceVariant, RoundedCornerShape(50)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(6.dp)
                .background(scheme.primary, RoundedCornerShape(50)),
        )
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LearningSectionSelector(section: Int, onSelect: (Int) -> Unit) {
    val labels = listOf("首页", "字母", "单词", "练习")
    FlSegmentedControl(
        segments = labels.mapIndexed { index, label -> FlSegment("learn-$index", label) },
        selectedIndex = section,
        onSelect = onSelect,
        insetHorizontal = 0.dp,
        verticalPadding = 0.dp,
    )
}

@Composable
private fun HomeContent(
    language: LanguageDef,
    onGrid: () -> Unit,
    onWords: () -> Unit,
    onQuiz: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column {
            HomePathRow(
                badge = "Aa",
                title = "字母与发音",
                subtitle = language.scriptLabel,
                glyph = FlGlyphs.voiceWave,
                onClick = onGrid,
            )
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.35f), modifier = Modifier.padding(horizontal = 16.dp))
            HomePathRow(
                badge = "词",
                title = "常用单词",
                subtitle = "${LanguageCatalog.words(language).size} 个高频词 · 按主题浏览",
                glyph = FlGlyphs.appsList,
                onClick = onWords,
            )
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.35f), modifier = Modifier.padding(horizontal = 16.dp))
            HomePathRow(
                badge = "练",
                title = "练习巩固",
                subtitle = "听、读、选义，六种题型随机练",
                glyph = FlGlyphs.target,
                onClick = onQuiz,
            )
        }
    }
}

@Composable
private fun HomePathRow(
    badge: String,
    title: String,
    subtitle: String,
    glyph: FlGlyph,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(modifier = Modifier.size(40.dp), shape = CircleShape, color = scheme.primaryContainer.copy(alpha = 0.65f)) {
            Box(contentAlignment = Alignment.Center) {
                Text(badge, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = scheme.onPrimaryContainer)
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        FlGlyphIcon(glyph = glyph, size = 18.dp, tint = scheme.onSurfaceVariant.copy(alpha = 0.65f))
    }
}

@Composable
private fun LetterChapterFilter(
    chapters: List<ScriptChapter>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            ChoicePill("全部", selected = selected == null, onClick = { onSelect(null) })
        }
        items(chapters, key = { it.title }) { chapter ->
            ChoicePill(chapter.title, selected = selected == chapter.title, onClick = { onSelect(chapter.title) })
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
    val scheme = MaterialTheme.colorScheme
    StudyCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(chapter.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(chapter.note, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            ChoicePill("顺序朗读", selected = false, onClick = onSpeakChapter)
        }
        Text(
            "点击字母听发音 · 重复 ${repeatCount.coerceIn(1, 5)} 次",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )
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
                        mastered -> "掌握"
                        learning -> "学习中"
                        else -> ""
                    }
                    Surface(
                        modifier = Modifier.weight(1f).height(76.dp).clip(RoundedCornerShape(14.dp)).clickable { onGlyph(glyph) },
                        shape = RoundedCornerShape(14.dp),
                        color = when {
                            mastered -> scheme.primaryContainer.copy(alpha = 0.8f)
                            learning -> scheme.secondaryContainer.copy(alpha = 0.6f)
                            else -> scheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(glyph.glyph, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Text(
                                glyph.romanization,
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (stateLabel.isNotBlank()) {
                                Text(
                                    stateLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (mastered) scheme.primary else scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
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
    val scheme = MaterialTheme.colorScheme
    val example = remember(glyph.glyph, language.id) { findGlyphExample(glyph.glyph, language) }
    StudyCard(containerColor = scheme.primaryContainer.copy(alpha = 0.45f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(glyph.glyph, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("$chapterTitle · 字母详情", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                Text("罗马音/拼音：${glyph.romanization.ifBlank { "—" }}", style = MaterialTheme.typography.bodyMedium)
                Text("音标/发音：${glyph.pronunciation.ifBlank { glyph.romanization.ifBlank { "—" } }}", style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = onSpeak) { Text("再听") }
        }
        Text(
            "发音说明：${glyph.hint.ifBlank { "点击卡片即可听发音，注意口型和声调。" }}",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        if (!example.isNullOrBlank()) {
            Text("示例：$example", style = MaterialTheme.typography.bodySmall)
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
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            ChoicePill("全部", selected = selected == null, onClick = { onSelect(null) })
        }
        items(WordCategory.entries.toList(), key = { it.name }) { category ->
            ChoicePill(category.label, selected = selected == category, onClick = { onSelect(category) })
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
    val scheme = MaterialTheme.colorScheme
    var revealed by remember(item.id, showMeaningDefault) { mutableStateOf(showMeaningDefault) }
    val rating = progress?.lastRating
    StudyCard {
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.prompt, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                if (showPronunciation) {
                    val pron = item.pronunciation.ifBlank { item.romanization }
                    if (pron.isNotBlank()) {
                        Text(pron, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                }
            }
            TextButton(onClick = onSpeak, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                FlGlyphIcon(glyph = FlGlyphs.voiceWave, size = 18.dp, tint = scheme.primary)
                Spacer(Modifier.width(4.dp))
                Text("发音", style = MaterialTheme.typography.labelMedium)
            }
            TextButton(onClick = onFavorite, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                FlGlyphIcon(
                    glyph = FlGlyphs.star,
                    size = 19.dp,
                    tint = if (progress?.favorite == true) scheme.primary else scheme.onSurfaceVariant,
                    fill = if (progress?.favorite == true) 1f else 0f,
                )
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { revealed = !revealed },
            shape = RoundedCornerShape(14.dp),
            color = scheme.surfaceVariant.copy(alpha = 0.5f),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (revealed) item.meaning else "点击查看释义",
                    style = if (revealed) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                    color = if (revealed) scheme.onSurface else scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (revealed) "收起" else "显示",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.primary,
                )
            }
        }
        if (item.category != null) {
            Surface(shape = RoundedCornerShape(50), color = scheme.secondaryContainer.copy(alpha = 0.55f)) {
                Text(
                    "分类 · ${item.category.label}",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSecondaryContainer,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            WordRatingChip("不认识", rating == WordRating.UNKNOWN, WordRating.UNKNOWN, Modifier.weight(1f)) {
                onRate(WordRating.UNKNOWN)
            }
            WordRatingChip("模糊", rating == WordRating.FUZZY, WordRating.FUZZY, Modifier.weight(1f)) {
                onRate(WordRating.FUZZY)
            }
            WordRatingChip("认识", rating == WordRating.KNOWN, WordRating.KNOWN, Modifier.weight(1f)) {
                onRate(WordRating.KNOWN)
            }
        }
        val ratingText = when (rating) {
            WordRating.UNKNOWN -> "上次：不认识"
            WordRating.FUZZY -> "上次：模糊"
            WordRating.KNOWN -> "上次：认识"
            null -> "尚未自评"
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "$ratingText · 复习 ${progress?.seen ?: 0} 次 · 连续 ${progress?.streak ?: 0}",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                Text(if (expanded) "收起例句" else "例句", style = MaterialTheme.typography.labelMedium)
            }
        }
        if (expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().background(scheme.surfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(12.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (item.example.isNotBlank()) Text(item.example, style = MaterialTheme.typography.bodySmall)
                if (item.exampleTranslation.isNotBlank()) {
                    Text(item.exampleTranslation, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun WordRatingChip(
    label: String,
    selected: Boolean,
    rating: WordRating,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val selectedContainer = when (rating) {
        WordRating.UNKNOWN -> scheme.errorContainer
        WordRating.FUZZY -> scheme.secondaryContainer
        WordRating.KNOWN -> scheme.primary
    }
    val selectedContent = when (rating) {
        WordRating.UNKNOWN -> scheme.onErrorContainer
        WordRating.FUZZY -> scheme.onSecondaryContainer
        WordRating.KNOWN -> scheme.onPrimary
    }
    ChoicePill(
        label = label,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        selectedContainer = selectedContainer,
        selectedContent = selectedContent,
    )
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
    val scheme = MaterialTheme.colorScheme
    StudyCard {
        Text("${language.name} 练习", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("选择题型", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QuestionType.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    row.forEach { type ->
                        ChoicePill(
                            label = type.label,
                            selected = type == selectedType,
                            onClick = { onType(type) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        val limitText = if (settings.quizLength > 0) "本轮最多 ${settings.quizLength} 题" else "本轮覆盖全部候选条目"
        Text(
            "共 ${allItems.size} 个条目；$limitText。听力题需要已安装对应语言的系统语音数据。",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Button(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
        ) { Text("开始练习") }
    }
}

@Composable
private fun ReviewFilterRow(selected: ReviewFilter, onSelect: (ReviewFilter) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ReviewFilter.entries.toList(), key = { it.name }) { filter ->
            ChoicePill(filter.label, selected = filter == selected, onClick = { onSelect(filter) })
        }
    }
}

@Composable
private fun ReviewItemRow(item: LearnableItem, progress: ItemProgress?, onSpeak: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    StudyCard(contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.prompt, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(item.meaning, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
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
                    color = scheme.onSurfaceVariant,
                )
            }
            if (progress?.favorite == true) {
                FlGlyphIcon(glyph = FlGlyphs.star, size = 17.dp, tint = scheme.primary, fill = 1f)
            }
            TextButton(onClick = onSpeak, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("发音", style = MaterialTheme.typography.labelMedium)
            }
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
    val scheme = MaterialTheme.colorScheme
    StudyCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("复习 · $filterLabel", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("$reviewToday / $reviewGoal", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        }
        ProgressBar(fraction = if (reviewGoal <= 0) 1f else (reviewToday.toFloat() / reviewGoal).coerceIn(0f, 1f))
        Text(
            if (dueCount == 0) "当前筛选下没有条目（共 $total 条）。可切换上方筛选查看生词、收藏、错题、已掌握和全部记录。"
            else "当前筛选有 $dueCount 条" + if (limit > 0) "，本轮最多复习 $limit 条。" else "。",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Button(
            onClick = onStart,
            enabled = dueCount > 0,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
        ) { Text("开始本轮复习") }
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
    val spokenItem = remember(item.id, language.id) {
        if (item.kind == ItemKind.Letter) {
            speakableGlyph(language.id, ScriptGlyph(item.prompt, item.romanization, item.pronunciation))
        } else {
            item.prompt
        }
    }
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
        if (shouldAutoSpeak) onSpeak(spokenItem)
    }
    val scheme = MaterialTheme.colorScheme
    StudyCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${session.index + 1} / ${session.questions.size}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            TextButton(onClick = onQuit) { Text("退出") }
        }
        Surface(shape = RoundedCornerShape(50), color = scheme.primaryContainer.copy(alpha = 0.55f)) {
            Text(
                q.type.label,
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onPrimaryContainer,
            )
        }
        when (q.type) {
            QuestionType.LISTENING -> {
                Text("听发音，选择你听到的词", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { onSpeak(spokenItem) },
                        enabled = voiceReady,
                        shape = RoundedCornerShape(50),
                    ) { Text("播放 / 再听一次") }
                    if (settings.showPronunciation) {
                        Text(
                            if (selected == null) "答案在选择后显示" else item.pronunciation.ifBlank { item.romanization },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                if (!voiceReady) {
                    Text("当前语言语音不可用，请先安装系统语音数据。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            QuestionType.MEANING_TO_WORD -> {
                Text("根据释义选择对应单词", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                Text(item.meaning, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
            QuestionType.WORD_TO_MEANING -> {
                Text(item.prompt, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                if (settings.showPronunciation) {
                    val pron = item.pronunciation.ifBlank { item.romanization }
                    if (pron.isNotBlank()) Text(pron, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
            }
            QuestionType.LETTER -> {
                Text(item.prompt, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { onSpeak(spokenItem) }, enabled = voiceReady, shape = RoundedCornerShape(50)) { Text("听发音") }
                    Text("选择读音", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            else -> Text(item.prompt, style = MaterialTheme.typography.headlineSmall)
        }
        options.forEach { option ->
            val isRight = option == answer
            val tint = when {
                selected == null -> scheme.surfaceVariant.copy(alpha = 0.55f)
                isRight -> scheme.primaryContainer.copy(alpha = 0.7f)
                selected == option -> scheme.errorContainer.copy(alpha = 0.75f)
                else -> scheme.surfaceVariant.copy(alpha = 0.35f)
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = selected == null) {
                        selected = option
                        if (!recorded) {
                            recorded = true
                            onRecord(isRight)
                        }
                    },
                shape = RoundedCornerShape(14.dp),
                color = tint,
                border = if (selected == null) BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f)) else null,
            ) {
                Text(
                    text = option,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected != null && isRight) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (selected != null) {
            val right = selected == answer
            Text(
                if (right) "回答正确" else "回答错误，正确答案：$answer",
                style = MaterialTheme.typography.titleMedium,
                color = if (right) scheme.primary else scheme.error,
            )
            if (item.kind == ItemKind.Word) {
                if (item.example.isNotBlank()) Text(item.example, style = MaterialTheme.typography.bodySmall)
                if (item.exampleTranslation.isNotBlank()) {
                    Text(item.exampleTranslation, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                val pron = item.pronunciation.ifBlank { item.romanization }
                if (settings.showPronunciation && pron.isNotBlank()) {
                    Text("读音：$pron", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            } else {
                if (item.romanization.isNotBlank()) Text("读音：${item.romanization}", style = MaterialTheme.typography.bodySmall)
                if (item.pronunciation.isNotBlank() && item.pronunciation != item.romanization) {
                    Text(item.pronunciation, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            Button(
                onClick = onNext,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(if (isLast) "完成本轮" else "下一题")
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
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        StudyCard {
            Text("${language.name} 统计", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                Metric("累计作答", answered.toString(), Modifier.weight(1f))
                Metric("正确率", if (answered == 0) "—" else "${correct * 100 / answered}%", Modifier.weight(1f))
                Metric("掌握条目", "$mastered / ${allItems.size}", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                Metric("到期复习", due.toString(), Modifier.weight(1f))
                Metric("练习轮次", (store.languageSessions[language.id] ?: 0).toString(), Modifier.weight(1f))
                Metric("连续天数", streak.toString(), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                Metric("累计时长", formatDuration(duration), Modifier.weight(1f))
                Metric("今日时长", formatDuration(today?.durationSeconds ?: 0L), Modifier.weight(1f))
                Metric("今日复习", "${today?.reviewed ?: 0}/${settings.reviewGoal}", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                Metric("累计学习单词", "$learnedWords / ${wordItems.size}", Modifier.weight(1f))
                Metric("单词学习次数", wordStudyCount.toString(), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                Metric("字母学习次数", letterExposureCount.toString(), Modifier.weight(1f))
                Metric("复习次数", reviewedTotal.toString(), Modifier.weight(1f))
                Metric("累计学习天数", studyDays.toString(), Modifier.weight(1f))
            }
        }
        StudyCard {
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
                            4 -> scheme.primary
                            3 -> scheme.primaryContainer
                            2 -> scheme.secondaryContainer
                            1 -> scheme.surfaceVariant
                            else -> scheme.surfaceVariant.copy(alpha = 0.35f)
                        }
                        Surface(
                            modifier = Modifier.weight(1f).height(38.dp),
                            shape = RoundedCornerShape(9.dp),
                            color = tint,
                        ) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    formatDayShort(day),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (level == 4) scheme.onPrimary else scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        StudyCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("学习趋势", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                ChoicePill("7天", selected = trendRange == 7, onClick = { trendRange = 7 })
                ChoicePill("30天", selected = trendRange == 30, onClick = { trendRange = 30 })
            }
            val maxAnswered = trendDays.maxOfOrNull { langDaily[it]?.answered ?: 0 }?.coerceAtLeast(1) ?: 1
            trendDays.forEach { day ->
                val stat = langDaily[day]
                val count = stat?.answered ?: 0
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(day.substring(5), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, modifier = Modifier.width(44.dp))
                    Box(
                        modifier = Modifier.weight(1f).height(8.dp)
                            .background(scheme.surfaceVariant, RoundedCornerShape(50)),
                    ) {
                        if (count > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth((count.toFloat() / maxAnswered).coerceIn(0f, 1f))
                                    .height(8.dp)
                                    .background(scheme.primary, RoundedCornerShape(50)),
                            )
                        }
                    }
                    Text("$count", style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(32.dp), textAlign = TextAlign.End)
                }
            }
        }
        StudyCard {
            Text("各语言总览", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            LanguageCatalog.languages.forEach { lang ->
                val d = store.languageDaily[lang.id].orEmpty()
                val a = d.values.sumOf { it.answered }
                val secs = d.values.sumOf { it.durationSeconds }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(lang.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text("$a 题 · ${formatDuration(secs)}", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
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
    voiceStatus: SpeechLanguageStatus,
    speechLocale: SpeechLocale,
    onUpdate: ((LearningSettings) -> LearningSettings) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onSpeechRate: (Boolean) -> Unit,
    onOpenInstall: () -> Unit,
    onSpeak: (String) -> Unit,
    onDisableLearningMode: (() -> Unit)?,
    onClear: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val voiceAvailable = voiceReady && voiceStatus.isAvailable
    val voiceStatusText = when {
        !voiceReady -> "语音引擎未就绪"
        voiceStatus == SpeechLanguageStatus.NOT_READY -> "正在检测语音数据…"
        voiceAvailable -> "已就绪（${language.name}）"
        voiceStatus == SpeechLanguageStatus.MISSING_DATA -> "需要安装${language.name}语音数据"
        else -> "当前语音引擎不支持${language.name}"
    }
    var confirmClear by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        StudyCard {
            Text("语音数据", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(9.dp)
                        .background(if (voiceAvailable) scheme.primary else scheme.error, CircleShape),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(voiceStatusText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "使用系统离线语音引擎，支持英语、日语、韩语、德语、俄语、中文。",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (voiceAvailable) {
                    TextButton(onClick = { onSpeak(sampleSpeech(language.id)) }) { Text("试听") }
                }
            }
            Button(
                onClick = onOpenInstall,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(if (voiceAvailable) "管理系统语音数据" else "去安装语音数据")
            }
        }
        StudyCard {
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
        StudyCard {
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
        }
        StudyCard {
            Text("学习提醒", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            ToggleRow("开启每日提醒", settings.reminderEnabled) { value ->
                onUpdate { it.copy(reminderEnabled = value) }
            }
            Text("提醒时间", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("08:00", "12:00", "20:00", "22:00").forEach { time ->
                    ChoicePill(
                        label = time,
                        selected = settings.reminderTime == time,
                        onClick = { onUpdate { it.copy(reminderTime = time) } },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Text(
                "开启后由系统在设定时间发送本地提醒；请确保系统已允许 UniCanta 发送通知。",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        StudyCard {
            Text("默认语言", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LanguageCatalog.languages, key = { it.id }) { lang ->
                    ChoicePill(lang.name, selected = lang.id == language.id, onClick = { onSelectLanguage(lang.id) })
                }
            }
        }
        if (onDisableLearningMode != null) {
            StudyCard {
                Text("学习模式", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("关闭后立即回到 UniCanta 原版主页。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                OutlinedButton(
                    onClick = onDisableLearningMode,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("关闭伪语言页面")
                }
            }
        }
        StudyCard {
            Text("学习数据", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "清除学习记录会删除所有语言的作答、收藏、时长、日历与统计，但保留当前学习设置。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { confirmClear = true },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("清除学习记录")
            }
        }
        Text(
            "学习设置随进度保存在本模块自己的离线存储中。",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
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
        Switch(checked = checked, onCheckedChange = onChange)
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
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        options.forEach { option ->
            ChoicePill(
                label = format(option),
                selected = option == selected,
                onClick = { onSelect(option) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}
