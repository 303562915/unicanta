package io.github.samolego.canta.data.learning

/**
 * 六语目录。
 *
 * 英语/中文/德语/俄语词库由对应顶层 val 提供；日语/韩语由 CatalogJaKo 的 builder 提供。
 * 若 builder 已带完整字表则优先使用，否则使用本模块 LanguageAlphabets 的完整表。
 */
object LanguageCatalog {
    val languages: List<LanguageDef> = listOf(
        normalize(
            base = raw(englishWords), id = "en", name = "英语", nativeName = "English",
            subtitle = "字母 · 300 个高频词 · 离线复习", scriptLabel = "字母表与拼读组合",
            fallbackChapters = englishChapters,
        ),
        normalize(
            base = buildJapaneseCatalog(), id = "ja", name = "日语", nativeName = "日本語",
            subtitle = "假名 · 300 个高频词 · 离线复习", scriptLabel = "平假名 / 片假名 / 音节表",
            fallbackChapters = japaneseChapters,
        ),
        normalize(
            base = buildKoreanCatalog(), id = "ko", name = "韩语", nativeName = "한국어",
            subtitle = "韩文字母 · 300 个高频词 · 离线复习", scriptLabel = "韩语辅音 / 元音 / 组合拼读",
            fallbackChapters = koreanChapters,
        ),
        normalize(
            base = raw(germanWords), id = "de", name = "德语", nativeName = "Deutsch",
            subtitle = "字母 · 300 个高频词 · 离线复习", scriptLabel = "德语字母与变音",
            fallbackChapters = germanChapters,
        ),
        normalize(
            base = raw(russianWords), id = "ru", name = "俄语", nativeName = "Русский",
            subtitle = "西里尔字母 · 300 个高频词 · 离线复习", scriptLabel = "俄语 33 个字母",
            fallbackChapters = russianChapters,
        ),
        normalize(
            base = raw(chineseWords), id = "zh", name = "中文", nativeName = "中文",
            subtitle = "拼音 · 300 个高频词 · 离线复习", scriptLabel = "声母 / 韵母 / 整体认读 / 声调",
            fallbackChapters = chineseChapters,
        ),
    )

    val defaultLanguage: LanguageDef get() = languages.first()

    fun byId(id: String): LanguageDef = languages.firstOrNull { it.id == id } ?: defaultLanguage

    fun languageIdOf(language: LanguageDef): String = language.id

    /** 所有可学习条目：字母/音节与词汇共用同一套稳定 id 和进度。 */
    fun allItems(language: LanguageDef): List<LearnableItem> = buildList {
        language.chapters.forEach { chapter ->
            chapter.glyphs.forEach { glyph ->
                add(
                    LearnableItem(
                        id = "letter:${language.id}:${chapter.title}:${glyph.glyph}",
                        kind = ItemKind.Letter,
                        languageId = language.id,
                        prompt = glyph.glyph,
                        pronunciation = glyph.pronunciation.ifBlank { glyph.romanization },
                        romanization = glyph.romanization,
                        meaning = chapter.title,
                        example = chapter.note,
                    )
                )
            }
        }
        language.words.forEach { word ->
            add(
                LearnableItem(
                    id = "word:${language.id}:${word.category.name}:${word.term}",
                    kind = ItemKind.Word,
                    languageId = language.id,
                    prompt = word.term,
                    pronunciation = word.pronunciation.ifBlank { word.romanization },
                    romanization = word.romanization,
                    meaning = word.meaning,
                    category = word.category,
                    example = word.example,
                    exampleTranslation = word.exampleTranslation,
                )
            )
        }
    }

    fun letters(language: LanguageDef): List<LearnableItem> =
        allItems(language).filter { it.kind == ItemKind.Letter }

    fun words(language: LanguageDef): List<LearnableItem> =
        allItems(language).filter { it.kind == ItemKind.Word }

    private fun raw(words: List<WordEntry>): LanguageDef = LanguageDef(
        id = "",
        name = "",
        nativeName = "",
        subtitle = "",
        scriptLabel = "",
        chapters = emptyList(),
        words = words,
    )

    private fun normalize(
        base: LanguageDef,
        id: String,
        name: String,
        nativeName: String,
        subtitle: String,
        scriptLabel: String,
        fallbackChapters: List<ScriptChapter>,
    ): LanguageDef = base.copy(
        id = id,
        name = name,
        nativeName = nativeName,
        subtitle = subtitle,
        scriptLabel = scriptLabel,
        chapters = base.chapters.ifEmpty { fallbackChapters },
        words = base.words,
    )
}
