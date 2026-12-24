package io.github.samolego.canta.data.learning

/** 构造一章：每个条目写成 glyph|romanization|pronunciation（第三段可省略）。 */
private fun ch(title: String, note: String, vararg entries: String): ScriptChapter =
    ScriptChapter(
        title = title,
        note = note,
        glyphs = entries.map { entry ->
            val p = entry.split('|', limit = 3)
            ScriptGlyph(
                glyph = p[0],
                romanization = p.getOrElse(1) { "" },
                pronunciation = p.getOrElse(2) { p.getOrElse(1) { "" } },
            )
        },
    )

internal val englishChapters: List<ScriptChapter> = listOf(
    ch(
        "字母表 A–M", "英语 26 个字母的前半；读音一列是字母名 IPA。",
        "A a|eɪ|/eɪ/", "B b|biː|/biː/", "C c|siː|/siː/", "D d|diː|/diː/",
        "E e|iː|/iː/", "F f|ef|/ef/", "G g|dʒiː|/dʒiː/", "H h|eɪtʃ|/eɪtʃ/",
        "I i|aɪ|/aɪ/", "J j|dʒeɪ|/dʒeɪ/", "K k|keɪ|/keɪ/", "L l|el|/el/", "M m|em|/em/",
    ),
    ch(
        "字母表 N–Z", "英语 26 个字母的后半；注意 W 与 Z 的读音差异。",
        "N n|en|/en/", "O o|oʊ|/oʊ/", "P p|piː|/piː/", "Q q|kjuː|/kjuː/",
        "R r|ɑːr|/ɑːr/", "S s|es|/es/", "T t|tiː|/tiː/", "U u|juː|/juː/",
        "V v|viː|/viː/", "W w|ˈdʌbəljuː|/ˈdʌbəljuː/", "X x|eks|/eks/",
        "Y y|waɪ|/waɪ/", "Z z|ziː|/ziː/",
    ),
    ch(
        "常见字母组合", "自然拼读里最常见的字母组合，帮助音节拼读。",
        "sh|ʃ|/ʃ/", "ch|tʃ|/tʃ/", "th|θ / ð|/θ/", "ph|f|/f/", "wh|w|/w/",
        "ee|iː|/iː/", "ea|iː|/iː/", "oo|uː / ʊ|/uː/", "ai|eɪ|/eɪ/", "oa|oʊ|/oʊ/",
        "ar|ɑːr|/ɑːr/", "or|ɔːr|/ɔːr/", "er|ər|/ər/", "ing|ɪŋ|/ɪŋ/", "tion|ʃən|/ʃən/",
    ),
)

internal val japaneseChapters: List<ScriptChapter> = listOf(
    ch(
        "平假名（一）", "あ行到な行：日语基础表音文字。",
        "あ|a", "い|i", "う|u", "え|e", "お|o",
        "か|ka", "き|ki", "く|ku", "け|ke", "こ|ko",
        "さ|sa", "し|shi", "す|su", "せ|se", "そ|so",
        "た|ta", "ち|chi", "つ|tsu", "て|te", "と|to",
        "な|na", "に|ni", "ぬ|nu", "ね|ne", "の|no",
    ),
    ch(
        "平假名（二）", "は行到ん：注意 を 只作助词，ん 是拨音。",
        "は|ha", "ひ|hi", "ふ|fu", "へ|he", "ほ|ho",
        "ま|ma", "み|mi", "む|mu", "め|me", "も|mo",
        "や|ya", "ゆ|yu", "よ|yo",
        "ら|ra", "り|ri", "る|ru", "れ|re", "ろ|ro",
        "わ|wa", "を|wo", "ん|n",
    ),
    ch(
        "片假名（一）", "ア行到ナ行：外来语与拟声词常用。",
        "ア|a", "イ|i", "ウ|u", "エ|e", "オ|o",
        "カ|ka", "キ|ki", "ク|ku", "ケ|ke", "コ|ko",
        "サ|sa", "シ|shi", "ス|su", "セ|se", "ソ|so",
        "タ|ta", "チ|chi", "ツ|tsu", "テ|te", "ト|to",
        "ナ|na", "ニ|ni", "ヌ|nu", "ネ|ne", "ノ|no",
    ),
    ch(
        "片假名（二）", "ハ行到ン：与平假名一一对应。",
        "ハ|ha", "ヒ|hi", "フ|fu", "ヘ|he", "ホ|ho",
        "マ|ma", "ミ|mi", "ム|mu", "メ|me", "モ|mo",
        "ヤ|ya", "ユ|yu", "ヨ|yo",
        "ラ|ra", "リ|ri", "ル|ru", "レ|re", "ロ|ro",
        "ワ|wa", "ヲ|wo", "ン|n",
    ),
    ch(
        "浊音与半浊音", "が/ざ/だ/ば 行与 ぱ 行，共 25 个。",
        "が|ga", "ぎ|gi", "ぐ|gu", "げ|ge", "ご|go",
        "ざ|za", "じ|ji", "ず|zu", "ぜ|ze", "ぞ|zo",
        "だ|da", "ぢ|ji", "づ|zu", "で|de", "ど|do",
        "ば|ba", "び|bi", "ぶ|bu", "べ|be", "ぼ|bo",
        "ぱ|pa", "ぴ|pi", "ぷ|pu", "ぺ|pe", "ぽ|po",
    ),
)

internal val koreanChapters: List<ScriptChapter> = listOf(
    ch(
        "基本辅音", "韩文字母的 14 个基本辅音。",
        "ㄱ|g/k", "ㄴ|n", "ㄷ|d/t", "ㄹ|r/l", "ㅁ|m", "ㅂ|b/p", "ㅅ|s",
        "ㅇ|ng / 不发音", "ㅈ|j", "ㅊ|ch", "ㅋ|k", "ㅌ|t", "ㅍ|p", "ㅎ|h",
    ),
    ch(
        "双辅音", "5 个紧音辅音，发音短促有力。",
        "ㄲ|kk", "ㄸ|tt", "ㅃ|pp", "ㅆ|ss", "ㅉ|jj",
    ),
    ch(
        "基本元音", "10 个基本元音。",
        "ㅏ|a", "ㅑ|ya", "ㅓ|eo", "ㅕ|yeo", "ㅗ|o",
        "ㅛ|yo", "ㅜ|u", "ㅠ|yu", "ㅡ|eu", "ㅣ|i",
    ),
    ch(
        "复合元音", "11 个复合元音。",
        "ㅐ|ae", "ㅒ|yae", "ㅔ|e", "ㅖ|ye", "ㅘ|wa", "ㅙ|wae",
        "ㅚ|oe", "ㅝ|wo", "ㅞ|we", "ㅟ|wi", "ㅢ|ui",
    ),
)

internal val germanChapters: List<ScriptChapter> = listOf(
    ch(
        "字母表 A–M", "德语字母表前半；字母名按德语读音标注。",
        "A a|aː", "B b|beː", "C c|tseː", "D d|deː", "E e|eː", "F f|ɛf",
        "G g|ɡeː", "H h|haː", "I i|iː", "J j|jɔt", "K k|kaː", "L l|ɛl", "M m|ɛm",
    ),
    ch(
        "字母表 N–Z", "德语字母表后半；注意 V、W、Z 的读音。",
        "N n|ɛn", "O o|oː", "P p|peː", "Q q|kuː", "R r|ɛʁ", "S s|ɛs",
        "T t|teː", "U u|uː", "V v|faʊ", "W w|veː", "X x|ɪks", "Y y|ʏpsilɔn", "Z z|tsɛt",
    ),
    ch(
        "变音字母", "德语特有字母与变音字母。",
        "Ä ä|ɛː", "Ö ö|øː", "Ü ü|yː", "ß|ɛstsɛt",
    ),
    ch(
        "常见字母组合", "拼读德语时常见的组合发音。",
        "sch|ʃ|/ʃ/", "ch|ç / x|/ç/", "ei|aɪ|/aɪ/", "ie|iː|/iː/", "au|aʊ|/aʊ/",
        "eu|ɔʏ|/ɔʏ/", "äu|ɔʏ|/ɔʏ/", "qu|kv|/kv/", "sp|ʃp|/ʃp/", "st|ʃt|/ʃt/",
        "pf|pf|/pf/", "tz|ts|/ts/",
    ),
)

internal val russianChapters: List<ScriptChapter> = listOf(
    ch(
        "元音字母", "俄语 10 个元音字母；软音符号会影响后续元音。",
        "А а|a", "Е е|je", "Ё ё|jo", "И и|i", "О о|o",
        "У у|u", "Ы ы|ɨ", "Э э|ɛ", "Ю ю|ju", "Я я|ja",
    ),
    ch(
        "辅音字母（一）", "俄语辅音前半；注意清浊辅音成对出现。",
        "Б б|b", "В в|v", "Г г|ɡ", "Д д|d", "Ж ж|ʐ", "З з|z",
        "Й й|j", "К к|k", "Л л|l", "М м|m", "Н н|n",
        "П п|p", "Р р|r", "С с|s", "Т т|t", "Ф ф|f",
    ),
    ch(
        "辅音字母（二）", "俄语辅音后半。",
        "Х х|x", "Ц ц|ts", "Ч ч|tɕ", "Ш ш|ʂ", "Щ щ|ɕː",
    ),
    ch(
        "软硬音符号", "软音符号与硬音符号本身不发音。",
        "Ъ ъ|硬音符号|不发音", "Ь ь|软音符号|不发音",
    ),
)

internal val chineseChapters: List<ScriptChapter> = listOf(
    ch(
        "声母", "汉语拼音 23 个声母。",
        "b|b", "p|p", "m|m", "f|f", "d|d", "t|t", "n|n", "l|l",
        "g|g", "k|k", "h|h", "j|j", "q|q", "x|x",
        "zh|zh", "ch|ch", "sh|sh", "r|r", "z|z", "c|c", "s|s", "y|y", "w|w",
    ),
    ch(
        "韵母", "汉语拼音 24 个韵母（单韵母、复韵母、鼻韵母）。",
        "a|a", "o|o", "e|e", "i|i", "u|u", "ü|ü",
        "ai|ai", "ei|ei", "ui|ui", "ao|ao", "ou|ou", "iu|iu",
        "ie|ie", "üe|üe", "er|er", "an|an", "en|en", "in|in",
        "un|un", "ün|ün", "ang|ang", "eng|eng", "ing|ing", "ong|ong",
    ),
    ch(
        "整体认读音节", "16 个整体认读音节，直接读出、不拆拼。",
        "zhi|zhi", "chi|chi", "shi|shi", "ri|ri", "zi|zi", "ci|ci", "si|si",
        "yi|yi", "wu|wu", "yu|yu", "ye|ye", "yue|yue",
        "yuan|yuan", "yin|yin", "yun|yun", "ying|ying",
    ),
    ch(
        "声调", "四声加轻声，用同一个音节 mā 作示范。",
        "mā|第一声（阴平）|˥", "má|第二声（阳平）|˧˥", "mǎ|第三声（上声）|˨˩˦",
        "mà|第四声（去声）|˥˩", "ma|轻声|·",
    ),
)
