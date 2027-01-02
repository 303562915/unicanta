package io.github.samolego.canta.data.learning

import kotlinx.serialization.Serializable

/** 词汇分类。所有词库文件统一使用这七个值，界面按 [label] 展示。 */
@Serializable
enum class WordCategory(val label: String) {
    NUMBERS("数字"),
    COLORS("颜色"),
    FOOD("食物"),
    ANIMALS("动物"),
    FAMILY("家庭"),
    TRANSPORT("交通"),
    DAILY_LIFE("日常生活"),
}

/** 一套语言学习内容：字母/假名/音节章节 + 词汇表。 */
@Serializable
data class LanguageDef(
    val id: String,
    val name: String,
    val nativeName: String,
    val subtitle: String,
    val scriptLabel: String,
    val chapters: List<ScriptChapter>,
    val words: List<WordEntry>,
)

/** 一章字母/假名/音节。 */
@Serializable
data class ScriptChapter(
    val title: String,
    val note: String,
    val glyphs: List<ScriptGlyph>,
)

/**
 * 一个字母/假名/音节。
 * [romanization] 是罗马音/拼音等注音，[pronunciation] 可放 IPA 或更精确读音。
 */
@Serializable
data class ScriptGlyph(
    val glyph: String,
    val romanization: String,
    val pronunciation: String = "",
    val hint: String = "",
)

/**
 * 一个常用词。
 *
 * 保持旧构造顺序 `(term, romanization, meaning, example)` 兼容；新增字段都有默认值。
 * 推荐使用命名参数填写 `pronunciation` / `category` / `exampleTranslation`。
 */
@Serializable
data class WordEntry(
    val term: String,
    val romanization: String = "",
    val meaning: String,
    val example: String = "",
    val pronunciation: String = "",
    val exampleTranslation: String = "",
    val category: WordCategory = WordCategory.DAILY_LIFE,
)

enum class ItemKind { Letter, Word }

/** 单词卡三档自评。 */
@Serializable
enum class WordRating {
    UNKNOWN,
    FUZZY,
    KNOWN,
}

/** 字母和词汇共用的一套练习条目；id 对同一语言、同一类别稳定。 */
data class LearnableItem(
    val id: String,
    val kind: ItemKind,
    val languageId: String,
    val prompt: String,
    val pronunciation: String,
    val romanization: String,
    val meaning: String,
    val category: WordCategory? = null,
    val example: String = "",
    val exampleTranslation: String = "",
)
