package io.github.samolego.canta.data.learning

/**
 * 日语与韩语的离线基础词库。
 *
 * 词汇来自按主题整理的基础高频词；每个词都给出原词、读音、中文释义及双语例句。
 * 这里只提供数据，不改动 LanguageCatalog / LanguageLearningStore 的现有界面与进度键。
 */
internal fun buildJapaneseCatalog(): LanguageDef = LanguageDef(
    id = "ja",
    name = "日语",
    nativeName = "日本語",
    subtitle = "假名 · 300 个高频词 · 离线复习",
    scriptLabel = "平假名 / 片假名 / 音节表",
    chapters = japaneseScriptChapters(),
    words = japaneseWords(),
)

internal fun buildKoreanCatalog(): LanguageDef = LanguageDef(
    id = "ko",
    name = "韩语",
    nativeName = "한국어",
    subtitle = "韩文字母 · 300 个高频词 · 离线复习",
    scriptLabel = "韩语元音 / 辅音 / 组合拼读",
    chapters = koreanScriptChapters(),
    words = koreanWords(),
)

private fun wordCategory(code: String): WordCategory = when (code) {
    "N" -> WordCategory.NUMBERS
    "C" -> WordCategory.COLORS
    "F" -> WordCategory.FOOD
    "A" -> WordCategory.ANIMALS
    "M" -> WordCategory.FAMILY
    "T" -> WordCategory.TRANSPORT
    "D" -> WordCategory.DAILY_LIFE
    else -> error("Unknown word category: $code")
}

private fun tableEntries(raw: String, map: (List<String>) -> WordEntry): List<WordEntry> =
    raw.trimIndent().lines().filter { it.isNotBlank() }.map { line ->
        val cols = line.split('|')
        require(cols.size == 7) { "Malformed vocabulary row (expected 7 fields): $line" }
        map(cols)
    }

private fun japaneseTable(raw: String): List<WordEntry> = tableEntries(raw) { cols ->
    WordEntry(
        term = cols[0],
        pronunciation = cols[1],
        romanization = cols[2],
        meaning = cols[3],
        category = wordCategory(cols[4]),
        example = cols[5],
        exampleTranslation = cols[6],
    )
}

private fun koreanTable(raw: String): List<WordEntry> = tableEntries(raw) { cols ->
    WordEntry(
        term = cols[0],
        romanization = cols[1],
        pronunciation = cols[2],
        meaning = cols[3],
        category = wordCategory(cols[4]),
        example = cols[5],
        exampleTranslation = cols[6],
    )
}

private fun kanaRow(chars: String, romanizations: String): List<ScriptGlyph> {
    val readings = romanizations.split('|')
    // Basic/dakuon rows have one code unit per mora; yōon are two code units (き + small ゃ).
    val glyphSize = when {
        chars.length == readings.size -> 1
        chars.length == readings.size * 2 -> 2
        else -> error("Kana rows must align: $chars / $romanizations")
    }
    return readings.mapIndexed { index, reading ->
        val start = index * glyphSize
        ScriptGlyph(glyph = chars.substring(start, start + glyphSize), romanization = reading)
    }
}

private fun toKatakana(chars: String): String = chars.map { (it.code + 0x60).toChar() }.joinToString("")

private fun kanaRows(rows: List<Pair<String, String>>): List<ScriptGlyph> =
    rows.flatMap { (chars, romaji) -> kanaRow(chars, romaji) }

private val hiraganaBasicRows: List<Pair<String, String>> = listOf(
    "あいうえお" to "a|i|u|e|o",
    "かきくけこ" to "ka|ki|ku|ke|ko",
    "さしすせそ" to "sa|shi|su|se|so",
    "たちつてと" to "ta|chi|tsu|te|to",
    "なにぬねの" to "na|ni|nu|ne|no",
    "はひふへほ" to "ha|hi|fu|he|ho",
    "まみむめも" to "ma|mi|mu|me|mo",
    "やゆよ" to "ya|yu|yo",
    "らりるれろ" to "ra|ri|ru|re|ro",
    "わを" to "wa|wo",
    "ん" to "n",
)

private val hiraganaDakuonRows: List<Pair<String, String>> = listOf(
    "がぎぐげご" to "ga|gi|gu|ge|go",
    "ざじずぜぞ" to "za|ji|zu|ze|zo",
    "だぢづでど" to "da|ji|zu|de|do",
    "ばびぶべぼ" to "ba|bi|bu|be|bo",
)

private val hiraganaHandakuonRows: List<Pair<String, String>> = listOf(
    "ぱぴぷぺぽ" to "pa|pi|pu|pe|po",
)

private val hiraganaYoonRows: List<Pair<String, String>> = listOf(
    "きゃきゅきょ" to "kya|kyu|kyo",
    "しゃしゅしょ" to "sha|shu|sho",
    "ちゃちゅちょ" to "cha|chu|cho",
    "にゃにゅにょ" to "nya|nyu|nyo",
    "ひゃひゅひょ" to "hya|hyu|hyo",
    "みゃみゅみょ" to "mya|myu|myo",
    "りゃりゅりょ" to "rya|ryu|ryo",
    "ぎゃぎゅぎょ" to "gya|gyu|gyo",
    "じゃじゅじょ" to "ja|ju|jo",
    "びゃびゅびょ" to "bya|byu|byo",
    "ぴゃぴゅぴょ" to "pya|pyu|pyo",
)

private fun japaneseScriptChapters(): List<ScriptChapter> {
    val basic = kanaRows(hiraganaBasicRows)
    val daku = kanaRows(hiraganaDakuonRows)
    val handaku = kanaRows(hiraganaHandakuonRows)
    val yoon = kanaRows(hiraganaYoonRows)
    return listOf(
        ScriptChapter(
            title = "五十音：平假名（46）",
            note = "按五十音行顺序排列的清音；拨音「ん」单列。",
            glyphs = basic,
        ),
        ScriptChapter(
            title = "五十音：片假名（46）",
            note = "与平假名一一对应，主要用于外来语和拟声词。",
            glyphs = basic.map { ScriptGlyph(toKatakana(it.glyph), it.romanization) },
        ),
        ScriptChapter(
            title = "浊音：平假名（20）",
            note = "が・ざ・だ・ば行；浊点「゛」改变辅音的发音方式。",
            glyphs = daku,
        ),
        ScriptChapter(
            title = "浊音：片假名（20）",
            note = "片假名浊音完整表，与平假名浊音左右对应。",
            glyphs = daku.map { ScriptGlyph(toKatakana(it.glyph), it.romanization) },
        ),
        ScriptChapter(
            title = "半浊音：平假名（5）",
            note = "ぱ行，用半浊点「゜」标记。",
            glyphs = handaku,
        ),
        ScriptChapter(
            title = "半浊音：片假名（5）",
            note = "パ行片假名，注意与バ行浊音的区别。",
            glyphs = handaku.map { ScriptGlyph(toKatakana(it.glyph), it.romanization) },
        ),
        ScriptChapter(
            title = "拗音：平假名（33）",
            note = "い段假名加小字ゃ・ゅ・ょ，合成一个音节。",
            glyphs = yoon,
        ),
        ScriptChapter(
            title = "拗音：片假名（33）",
            note = "片假名拗音完整表，读法与平假名拗音相同。",
            glyphs = yoon.map { ScriptGlyph(toKatakana(it.glyph), it.romanization) },
        ),
    )
}

private fun japaneseWords(): List<WordEntry> = japaneseTable(
    """
一|いち|ichi|一|N|一から十まで数えます。|从一数到十。
二|に|ni|二|N|二時に出かけます。|两点出门。
三|さん|san|三|N|三つのりんごがあります。|有三个苹果。
四|よん|yon|四；也读し|N|四人で行きます。|四个人一起去。
五|ご|go|五|N|五分後に来てください。|请五分钟后来。
六|ろく|roku|六|N|六階にあります。|在六楼。
七|なな|nana|七；也读しち|N|七時になりました。|到七点了。
八|はち|hachi|八|N|八時に始まります。|八点开始。
九|きゅう|kyū|九|N|九番の電車に乗ります。|坐九号电车。
十|じゅう|jū|十|N|十分待ってください。|请等十分钟。
零|れい|rei|零；〇|N|温度は零度です。|温度是零度。
百|ひゃく|hyaku|百|N|百円の切符を買います。|买一百日元的票。
千|せん|sen|千|N|千メートル歩きます。|走一千米。
万|まん|man|万|N|一万円札を出します。|拿出一万日元纸币。
億|おく|oku|亿|N|売り上げは一億円です。|销售额是一亿日元。
一つ|ひとつ|hitotsu|一个|N|りんごを一つください。|请给我一个苹果。
二つ|ふたつ|futatsu|两个|N|席が二つあります。|有两个座位。
三つ|みっつ|mittsu|三个|N|箱が三つ並んでいます。|摆着三个箱子。
四つ|よっつ|yottsu|四个|N|季節は四つあります。|季节有四个。
五つ|いつつ|itsutsu|五个|N|卵を五つ買いました。|买了五个鸡蛋。
六つ|むっつ|muttsu|六个|N|椅子が六つ必要です。|需要六把椅子。
七つ|ななつ|nanatsu|七个|N|星を七つ数えました。|数了七颗星星。
八つ|やっつ|yattsu|八个|N|菓子を八つ分けます。|把点心分成八份。
九つ|ここのつ|kokonotsu|九个|N|皿が九つ残っています。|还剩九个盘子。
二十|にじゅう|nijū|二十|N|二十歳の学生です。|是二十岁的学生。
三十|さんじゅう|sanjū|三十|N|バスは三十分ごとに来ます。|公交车每三十分钟来一班。
五十|ごじゅう|gojū|五十|N|五十ページまで読みました。|读到了第五十页。
半分|はんぶん|hanbun|一半|N|ケーキを半分食べました。|吃了半个蛋糕。
番号|ばんごう|bangō|号码|N|電話番号を書いてください。|请写下电话号码。
数|かず|kazu|数；数目|N|数を数えるのが好きです。|我喜欢数数。
数える|かぞえる|kazoeru|数；计数|N|お金を数えてください。|请数一下钱。
足す|たす|tasu|加|N|三と四を足すと七です。|三加四等于七。
引く|ひく|hiku|减；拉|N|十から三を引きます。|从十里减去三。
最初|さいしょ|saisho|最初；开头|N|最初に名前を書きます。|先写名字。
最後|さいご|saigo|最后|N|最後まで頑張ります。|坚持到最后。
赤|あか|aka|红色|C|赤が好きです。|我喜欢红色。
青|あお|ao|蓝色|C|青のペンを使います。|用蓝色笔。
白|しろ|shiro|白色|C|白のシャツを洗います。|洗白衬衫。
黒|くろ|kuro|黑色|C|黒の靴を買いました。|买了黑鞋。
黄色|きいろ|kiiro|黄色|C|黄色の花が咲いています。|黄色的花开了。
緑|みどり|midori|绿色|C|緑の葉がきれいです。|绿叶很漂亮。
色|いろ|iro|颜色|C|どの色が好きですか。|你喜欢哪种颜色？
茶色|ちゃいろ|chairo|棕色|C|茶色の犬がいます。|有一只棕色的狗。
灰色|はいいろ|haiiro|灰色|C|灰色の空を見上げます。|仰望灰色的天空。
紫|むらさき|murasaki|紫色|C|紫の花を飾ります。|摆紫色的花。
桃色|ももいろ|momoiro|桃色；粉红色|C|桃色のドレスを着ます。|穿粉红色连衣裙。
橙色|だいだいいろ|daidaiiro|橙色|C|夕日が橙色に変わります。|夕阳变成橙色。
金色|きんいろ|kin'iro|金色|C|金色の鍵を見つけました。|找到了金色的钥匙。
銀色|ぎんいろ|gin'iro|银色|C|銀色の車が止まっています。|停着一辆银色车。
水色|みずいろ|mizuiro|浅蓝色|C|水色の空が広がります。|浅蓝色的天空展开。
紺色|こんいろ|kon'iro|藏青色|C|紺色の制服を着ています。|穿着藏青色制服。
赤い|あかい|akai|红的|C|赤いりんごを選びます。|挑红苹果。
青い|あおい|aoi|蓝的|C|青い海が見えます。|能看到蓝色的大海。
白い|しろい|shiroi|白的|C|白い紙に書きます。|写在白纸上。
黒い|くろい|kuroi|黑的|C|黒い猫がいます。|有一只黑猫。
黄色い|きいろい|kiiroi|黄的|C|黄色い帽子をかぶります。|戴黄色帽子。
カラフル|からふる|karafuru|色彩丰富的|C|カラフルな絵を描きます。|画色彩丰富的画。
透明|とうめい|tōmei|透明|C|透明なコップを使います。|使用透明杯子。
虹色|にじいろ|nijiiro|彩虹色|C|虹色の傘を持っています。|有一把彩虹色的伞。
薄い|うすい|usui|浅的；薄的|C|薄い色に染めました。|染成了浅色。
食べ物|たべもの|tabemono|食物|F|好きな食べ物は魚です。|喜欢的食物是鱼。
ご飯|ごはん|gohan|米饭；饭|F|ご飯を炊きます。|煮饭。
米|こめ|kome|米|F|米を買いに行きます。|去买米。
パン|ぱん|pan|面包|F|朝はパンを食べます。|早上吃面包。
麺|めん|men|面条|F|麺をゆでます。|煮面条。
うどん|うどん|udon|乌冬面|F|温かいうどんを注文します。|点热乌冬面。
そば|そば|soba|荞麦面|F|そばは人気があります。|荞麦面很受欢迎。
ラーメン|らーめん|rāmen|拉面|F|ラーメンを食べたいです。|想吃拉面。
寿司|すし|sushi|寿司|F|寿司を食べに行きます。|去吃寿司。
刺身|さしみ|sashimi|生鱼片|F|刺身は新鮮です。|生鱼片很新鲜。
卵|たまご|tamago|鸡蛋|F|卵を二つ使います。|用两个鸡蛋。
肉|にく|niku|肉|F|肉が焼けました。|肉烤好了。
牛肉|ぎゅうにく|gyūniku|牛肉|F|牛肉を薄く切ります。|把牛肉切薄。
豚肉|ぶたにく|butaniku|猪肉|F|豚肉と野菜を炒めます。|炒猪肉和蔬菜。
鶏肉|とりにく|toriniku|鸡肉|F|鶏肉をゆでます。|煮鸡肉。
魚|さかな|sakana|鱼|F|魚を焼きます。|烤鱼。
野菜|やさい|yasai|蔬菜|F|野菜をたくさん食べます。|多吃蔬菜。
果物|くだもの|kudamono|水果|F|果物は体にいいです。|水果对身体好。
りんご|りんご|ringo|苹果|F|りんごを一つ食べます。|吃一个苹果。
みかん|みかん|mikan|橘子|F|みかんは冬においしいです。|橘子冬天好吃。
バナナ|ばなな|banana|香蕉|F|バナナを切ります。|切香蕉。
いちご|いちご|ichigo|草莓|F|いちごをお皿に置きます。|把草莓放在盘子里。
ぶどう|ぶどう|budō|葡萄|F|ぶどうが熟しました。|葡萄熟了。
水|みず|mizu|水|F|水を一杯ください。|请给我一杯水。
お茶|おちゃ|ocha|茶|F|お茶を飲みましょう。|喝茶吧。
コーヒー|こーひー|kōhī|咖啡|F|コーヒーに砂糖を入れます。|往咖啡里加糖。
牛乳|ぎゅうにゅう|gyūnyū|牛奶|F|牛乳を買ってきます。|去买牛奶。
ジュース|じゅーす|jūsu|果汁|F|ジュースを冷やします。|把果汁冰镇。
スープ|すーぷ|sūpu|汤|F|スープが温かいです。|汤是热的。
サラダ|さらだ|sarada|沙拉|F|サラダを作ります。|做沙拉。
塩|しお|shio|盐|F|塩を少し入れます。|加一点盐。
砂糖|さとう|satō|糖|F|砂糖は甘いです。|糖是甜的。
醤油|しょうゆ|shōyu|酱油|F|醤油をかけます。|浇上酱油。
味噌|みそ|miso|味噌|F|味噌でスープを作ります。|用味噌做汤。
油|あぶら|abura|油|F|フライパンに油をひきます。|往平底锅倒油。
ケーキ|けーき|kēki|蛋糕|F|誕生日にケーキを食べます。|生日吃蛋糕。
お菓子|おかし|okashi|点心；糖果|F|お菓子を少しだけ食べます。|只吃少量点心。
弁当|べんとう|bentō|便当|F|弁当を持って行きます。|带着便当去。
朝ご飯|あさごはん|asagohan|早饭|F|朝ご飯は七時です。|早饭是七点。
昼ご飯|ひるごはん|hirugohan|午饭|F|昼ご飯を一緒に食べます。|一起吃午饭。
晩ご飯|ばんごはん|bangohan|晚饭|F|晩ご飯を作ります。|做晚饭。
料理|りょうり|ryōri|菜肴；烹饪|F|母の料理はおいしいです。|妈妈做的菜好吃。
味|あじ|aji|味道|F|このスープは味がいいです。|这汤味道好。
甘い|あまい|amai|甜的|F|この果物は甘いです。|这个水果甜。
辛い|からい|karai|辣的|F|辛い料理が好きです。|喜欢辣菜。
動物|どうぶつ|dōbutsu|动物|A|動物が住む森です。|动物居住的森林。
猫|ねこ|neko|猫|A|猫が窓のそばにいます。|猫在窗边。
犬|いぬ|inu|狗|A|犬が走っています。|狗在跑。
鳥|とり|tori|鸟|A|鳥が空を飛びます。|鸟在天上飞。
金魚|きんぎょ|kingyo|金鱼|A|金魚が水の中で泳ぎます。|金鱼在水里游。
馬|うま|uma|马|A|馬が速く走ります。|马跑得快。
牛|うし|ushi|牛|A|牛が草を食べています。|牛在吃草。
豚|ぶた|buta|猪|A|豚を飼っています。|养着猪。
羊|ひつじ|hitsuji|羊|A|羊の毛は白いです。|羊毛是白色的。
山羊|やぎ|yagi|山羊|A|山羊が岩に登ります。|山羊爬岩石。
鶏|にわとり|niwatori|鸡|A|鶏が卵を産みます。|鸡下蛋。
アヒル|あひる|ahiru|鸭子|A|アヒルが池にいます。|鸭子在池塘里。
鳩|はと|hato|鸽子|A|鳩が公園に集まります。|鸽子聚集在公园。
雀|すずめ|suzume|麻雀|A|雀が窓の外にいます。|麻雀在窗外。
カラス|からす|karasu|乌鸦|A|カラスが鳴いています。|乌鸦在叫。
蛙|かえる|kaeru|青蛙|A|蛙が池から出ました。|青蛙从池塘出来了。
蛇|へび|hebi|蛇|A|蛇は草の中にいます。|蛇在草里。
虫|むし|mushi|虫子|A|虫が葉っぱを食べます。|虫子吃叶子。
蝶|ちょう|chō|蝴蝶|A|蝶が花に止まります。|蝴蝶停在花上。
蜂|はち|hachi|蜜蜂|A|蜂が花の蜜を集めます。|蜜蜂采集花蜜。
蟻|あり|ari|蚂蚁|A|蟻が列を作って歩きます。|蚂蚁排成队走。
蜘蛛|くも|kumo|蜘蛛|A|蜘蛛が巣を張ります。|蜘蛛结网。
鼠|ねずみ|nezumi|老鼠|A|鼠が隅に隠れました。|老鼠躲在角落。
兎|うさぎ|usagi|兔子|A|兎が草を食べています。|兔子在吃草。
熊|くま|kuma|熊|A|熊は長い冬を眠ります。|熊睡过漫长的冬天。
虎|とら|tora|老虎|A|虎は森の王者です。|老虎是森林之王。
ライオン|らいおん|raion|狮子|A|ライオンが大きな声で鳴きます。|狮子大声吼叫。
象|ぞう|zō|大象|A|象の鼻は長いです。|大象的鼻子长。
猿|さる|saru|猴子|A|猿が木に登ります。|猴子爬树。
鹿|しか|shika|鹿|A|鹿が静かに立っています。|鹿安静地站着。
狐|きつね|kitsune|狐狸|A|狐のしっぽはふわふわです。|狐狸的尾巴毛茸茸。
狼|おおかみ|ōkami|狼|A|狼の遠吠えが聞こえます。|听得到狼的远嚎。
亀|かめ|kame|龟|A|亀は池で休みます。|龟在池塘休息。
鯨|くじら|kujira|鲸鱼|A|鯨は海で泳ぎます。|鲸在海里游。
海豚|いるか|iruka|海豚|A|海豚が水面から飛びます。|海豚跃出水面。
蛸|たこ|tako|章鱼|A|蛸は八本の足があります。|章鱼有八条腿。
烏賊|いか|ika|鱿鱼|A|烏賊を焼いて食べます。|烤鱿鱼吃。
蟹|かに|kani|螃蟹|A|蟹が砂の上を歩きます。|螃蟹在沙滩上走。
海老|えび|ebi|虾|A|海老は赤くなりました。|虾变红了。
貝|かい|kai|贝|A|貝を浜辺で拾いました。|在沙滩捡到了贝壳。
家族|かぞく|kazoku|家人；家庭|M|家族と旅行します。|和家人旅行。
父|ちち|chichi|父亲|M|父は医者です。|父亲是医生。
母|はは|haha|母亲|M|母は料理が上手です。|母亲擅长烹饪。
お父さん|おとうさん|otōsan|父亲（敬称）|M|お父さんは家にいます。|爸爸在家。
お母さん|おかあさん|okāsan|母亲（敬称）|M|お母さんに電話します。|给妈妈打电话。
両親|りょうしん|ryōshin|父母|M|両親は元気です。|父母很健康。
子供|こども|kodomo|孩子|M|子供が公園で遊びます。|孩子在公园玩。
息子|むすこ|musuko|儿子|M|息子は学生です。|儿子是学生。
娘|むすめ|musume|女儿|M|娘は歌が好きです。|女儿喜欢唱歌。
兄弟|きょうだい|kyōdai|兄弟姐妹|M|兄弟は三人います。|有三人兄弟姐妹。
姉妹|しまい|shimai|姐妹|M|姉妹は仲がいいです。|姐妹关系好。
兄|あに|ani|哥哥|M|兄は会社で働きます。|哥哥在公司工作。
姉|あね|ane|姐姐|M|姉は本を読んでいます。|姐姐在读书。
弟|おとうと|otōto|弟弟|M|弟はまだ子供です。|弟弟还年幼。
妹|いもうと|imōto|妹妹|M|妹と買い物に行きます。|和妹妹去买东西。
お兄さん|おにいさん|oniisan|哥哥（敬称）|M|お兄さんは優しいです。|哥哥很温柔。
お姉さん|おねえさん|onēsan|姐姐（敬称）|M|お姉さんに聞いてください。|请问姐姐。
祖父|そふ|sofu|祖父|M|祖父は田舎に住んでいます。|祖父住在乡下。
祖母|そぼ|sobo|祖母|M|祖母は毎朝散歩します。|祖母每天早上散步。
おじいさん|おじいさん|ojiisan|爷爷；老爷爷|M|おじいさんが新聞を読みます。|爷爷在读报。
おばあさん|おばあさん|obāsan|奶奶；老奶奶|M|おばあさんはお茶が好きです。|奶奶喜欢茶。
夫|おっと|otto|丈夫|M|夫と一緒に暮らします。|和丈夫一起生活。
妻|つま|tsuma|妻子|M|妻は花が好きです。|妻子喜欢花。
主人|しゅじん|shujin|丈夫；主人|M|主人は出張中です。|丈夫出差了。
奥さん|おくさん|okusan|太太；夫人|M|奥さんは先生です。|太太是老师。
結婚|けっこん|kekkon|结婚|M|来年結婚します。|明年结婚。
夫婦|ふうふ|fūfu|夫妻|M|夫婦で店を開きました。|夫妻一起开了店。
家庭|かてい|katei|家庭|M|温かい家庭を作ります。|建立温暖的家庭。
親戚|しんせき|shinzeki|亲戚|M|正月に親戚が集まります。|新年亲戚们聚会。
おじ|おじ|oji|叔叔；舅舅|M|おじは東京にいます。|叔叔在东京。
おば|おば|oba|阿姨；姑姑|M|おばが手紙をくれました。|阿姨给我写了信。
孫|まご|mago|孙辈|M|孫が遊びに来ました。|孙子来玩了。
いとこ|いとこ|itoko|堂表兄弟姐妹|M|いとことは同い年です。|和表兄弟同岁。
赤ちゃん|あかちゃん|akachan|婴儿|M|赤ちゃんが眠っています。|婴儿在睡觉。
誕生日|たんじょうび|tanjōbi|生日|M|誕生日を祝います。|庆祝生日。
交通|こうつう|kōtsū|交通|T|交通が便利です。|交通便利。
電車|でんしゃ|densha|电车|T|電車で会社へ行きます。|坐电车去公司。
汽車|きしゃ|kisha|火车（蒸汽机车）|T|汽車が煙を出しています。|火车冒着烟。
新幹線|しんかんせん|shinkansen|新干线|T|新幹線で大阪へ行きます。|坐新干线去大阪。
地下鉄|ちかてつ|chikatetsu|地铁|T|地下鉄に乗ります。|坐地铁。
バス|ばす|basu|公交车|T|バスが来ました。|公交车来了。
タクシー|たくしー|takushī|出租车|T|タクシーを呼びます。|叫出租车。
車|くるま|kuruma|车|T|車を運転します。|开车。
自転車|じてんしゃ|jitensha|自行车|T|自転車で学校へ行きます。|骑自行车去学校。
バイク|ばいく|baiku|摩托车|T|バイクに乗っています。|骑着摩托车。
飛行機|ひこうき|hikōki|飞机|T|飛行機で飛びます。|乘飞机飞。
船|ふね|fune|船|T|船で島へ行きます。|坐船去岛上。
ボート|ぼーと|bōto|小船|T|ボートをこぎます。|划小船。
トラック|とらっく|torakku|卡车|T|トラックが荷物を運びます。|卡车运货。
バス停|ばすてい|basutei|公交站|T|バス停で待ちます。|在公交站等候。
駅|えき|eki|车站|T|駅はこの近くです。|车站在附近。
空港|くうこう|kūkō|机场|T|空港へ向かいます。|前往机场。
港|みなと|minato|港口|T|港に船が入ります。|船进港。
切符|きっぷ|kippu|车票|T|切符を買います。|买票。
運転|うんてん|unten|驾驶|T|父は運転が上手です。|父亲驾驶技术好。
乗る|のる|noru|乘坐；骑|T|このバスに乗ります。|坐这辆公交车。
降りる|おりる|oriru|下车；下来|T|次の駅で降ります。|在下一站下车。
乗り換え|のりかえ|norikae|换乘|T|駅で乗り換えます。|在车站换乘。
道路|どうろ|dōro|道路|T|道路が混んでいます。|道路很拥挤。
橋|はし|hashi|桥|T|橋を渡ります。|过桥。
交差点|こうさてん|kōsaten|十字路口|T|交差点で曲がります。|在路口拐弯。
信号|しんごう|shingō|信号灯|T|信号が青になりました。|信号灯变绿了。
駐車場|ちゅうしゃじょう|chūshajō|停车场|T|駐車場は満車です。|停车场满了。
歩道|ほどう|hodō|人行道|T|歩道を歩いてください。|请走人行道。
定期券|ていきけん|teikiken|通票；月票|T|定期券で電車に乗ります。|用月票坐电车。
座席|ざせき|zaseki|座位|T|座席に座ってください。|请坐在座位上。
ドライバー|どらいばー|doraibā|司机；螺丝刀|T|ドライバーが親切です。|司机很亲切。
旅行|りょこう|ryokō|旅行|T|夏に旅行します。|夏天去旅行。
出発|しゅっぱつ|shuppatsu|出发|T|朝八時に出発します。|早上八点出发。
到着|とうちゃく|tōchaku|到达|T|電車は時間通りに到着しました。|电车准时到达了。
毎日|まいにち|mainichi|每天|D|毎日日本語を勉強します。|每天学日语。
今日|きょう|kyō|今天|D|今日はいい天気です。|今天天气好。
明日|あした|ashita|明天|D|明日は休みです。|明天休息。
昨日|きのう|kinō|昨天|D|昨日は雨でした。|昨天下了雨。
朝|あさ|asa|早晨|D|朝早く起きます。|早上早起。
昼|ひる|hiru|中午；白天|D|昼に昼ご飯を食べます。|中午吃午饭。
夜|よる|yoru|夜晚|D|夜は静かです。|晚上很安静。
今|いま|ima|现在|D|今家にいます。|现在在家。
時間|じかん|jikan|时间|D|時間がありません。|没有时间。
時|じ|ji|点；时候|D|三時に会いましょう。|三点见吧。
今週|こんしゅう|konshū|本周|D|今週は忙しいです。|这周很忙。
来週|らいしゅう|raishū|下周|D|来週また会います。|下周再见。
先週|せんしゅう|senshū|上周|D|先週旅行しました。|上周旅行了。
今月|こんげつ|kongetsu|本月|D|今月は雨が多いです。|这个月雨多。
今年|ことし|kotoshi|今年|D|今年は暑いです。|今年很热。
去年|きょねん|kyonen|去年|D|去年日本へ行きました。|去年去了日本。
来年|らいねん|rainen|明年|D|来年卒業します。|明年毕业。
月曜日|げつようび|getsuyōbi|星期一|D|月曜日から働きます。|从星期一开始工作。
火曜日|かようび|kayōbi|星期二|D|火曜日に会議があります。|星期二有会议。
水曜日|すいようび|suiyōbi|星期三|D|水曜日は休みです。|星期三休息。
木曜日|もくようび|mokuyōbi|星期四|D|木曜日に病院へ行きます。|星期四去医院。
金曜日|きんようび|kinyōbi|星期五|D|金曜日の夜は楽しいです。|星期五晚上很开心。
土曜日|どようび|doyōbi|星期六|D|土曜日に買い物します。|星期六购物。
日曜日|にちようび|nichiyōbi|星期日|D|日曜日は家にいます。|星期日在家。
週末|しゅうまつ|shūmatsu|周末|D|週末に映画を見ます。|周末看电影。
天気|てんき|tenki|天气|D|天気がいいですね。|天气真好啊。
晴れ|はれ|hare|晴天|D|明日は晴れです。|明天晴天。
雨|あめ|ame|雨|D|雨が降っています。|正在下雨。
雪|ゆき|yuki|雪|D|雪が降りました。|下雪了。
風|かぜ|kaze|风|D|風が強いです。|风很大。
家|いえ|ie|家；房子|D|家に帰ります。|回家。
部屋|へや|heya|房间|D|部屋を掃除します。|打扫房间。
台所|だいどころ|daidokoro|厨房|D|台所で料理します。|在厨房做饭。
風呂|ふろ|furo|浴室；洗澡|D|風呂に入ります。|洗澡。
窓|まど|mado|窗户|D|窓を開けてください。|请开窗。
ドア|どあ|doa|门|D|ドアを閉めます。|关门。
机|つくえ|tsukue|桌子|D|机の上に本があります。|桌上有书。
椅子|いす|isu|椅子|D|椅子に座ります。|坐在椅子上。
ベッド|べっど|beddo|床|D|ベッドで休みます。|在床上休息。
電話|でんわ|denwa|电话|D|電話をかけます。|打电话。
携帯|けいたい|keitai|手机|D|携帯を充電します。|给手机充电。
友達|ともだち|tomodachi|朋友|D|友達と話します。|和朋友聊天。
学校|がっこう|gakkō|学校|D|学校で勉強します。|在学校学习。
先生|せんせい|sensei|老师|D|先生に質問します。|向老师提问。
学生|がくせい|gakusei|学生|D|私は学生です。|我是学生。
会社|かいしゃ|kaisha|公司|D|会社へ行きます。|去公司。
仕事|しごと|shigoto|工作|D|仕事が終わりました。|工作结束了。
休み|やすみ|yasumi|休息；假日|D|明日は休みです。|明天休息。
買い物|かいもの|kaimono|购物|D|夕方に買い物します。|傍晚购物。
店|みせ|mise|商店|D|あの店は安いです。|那家店便宜。
お金|おかね|okane|钱|D|お金を大切にします。|珍惜钱。
名前|なまえ|namae|名字|D|ここに名前を書きます。|在这里写名字。
言葉|ことば|kotoba|语言；词语|D|言葉を覚えます。|记词语。
日本語|にほんご|nihongo|日语|D|日本語を練習します。|练习日语。
勉強|べんきょう|benkyō|学习|D|毎晩勉強します。|每晚学习。
読む|よむ|yomu|读|D|本を読みます。|读书。
書く|かく|kaku|写|D|手紙を書きます。|写信。
話す|はなす|hanasu|说；交谈|D|日本語で話します。|用日语说。
聞く|きく|kiku|听；问|D|音楽を聞きます。|听音乐。
見る|みる|miru|看|D|テレビを見ます。|看电视。
行く|いく|iku|去|D|買い物に行きます。|去买东西。
来る|くる|kuru|来|D|友達が来ます。|朋友来。
帰る|かえる|kaeru|回去；回家|D|六時に帰ります。|六点回家。
待つ|まつ|matsu|等待|D|駅で待ちます。|在车站等。
遊ぶ|あそぶ|asobu|玩|D|公園で遊びます。|在公园玩。
起きる|おきる|okiru|起床；发生|D|朝七時に起きます。|早上七点起床。
寝る|ねる|neru|睡觉|D|早く寝ます。|早睡。
洗う|あらう|arau|洗|D|手を洗います。|洗手。
着る|きる|kiru|穿|D|シャツを着ます。|穿衬衫。
使う|つかう|tsukau|使用|D|このペンを使います。|用这支笔。
分かる|わかる|wakaru|明白|D|意味が分かります。|明白意思。
好き|すき|suki|喜欢|D|私は音楽が好きです。|我喜欢音乐。
大丈夫|だいじょうぶ|daijōbu|没关系；不要紧|D|もう大丈夫です。|已经没事了。
食べる|たべる|taberu|吃|D|りんごを食べます。|吃苹果。
飲む|のむ|nomu|喝；服用|D|水を飲みます。|喝水。
お腹|おなか|onaka|肚子|D|お腹が空きました。|肚子饿了。
手|て|te|手|D|手を挙げてください。|请举手。
足|あし|ashi|脚；腿|D|足が痛いです。|脚疼。
目|め|me|眼睛|D|目を開けます。|睁开眼睛。
耳|みみ|mimi|耳朵|D|耳がいいです。|听力好。
口|くち|kuchi|嘴|D|口を拭きます。|擦嘴。
頭|あたま|atama|头；头脑|D|頭が痛いです。|头疼。
顔|かお|kao|脸|D|顔を洗います。|洗脸。
体|からだ|karada|身体|D|体を動かします。|活动身体。
服|ふく|fuku|衣服|D|服を洗います。|洗衣服。
    """.trimIndent()
)

private fun koreanWords(): List<WordEntry> = koreanTable(
    """
일|il|[il]|一|N|일부터 십까지 셉니다.|从一数到十。
이|i|[i]|二|N|두 시에 출발합니다.|两点出发。
삼|sam|[sʰa̠m]|三|N|사과 세 개가 있습니다.|有三个苹果。
사|sa|[sʰa̠]|四|N|네 명이 함께 갑니다.|四个人一起去。
오|o|[o]|五|N|오 분 후에 오세요.|请五分钟后来。
육|yuk|[juk̚]|六|N|육 층에 있습니다.|在六楼。
칠|chil|[tɕʰil]|七|N|지금 일곱 시입니다.|现在七点。
팔|pal|[pʰal]|八|N|여덟 시에 시작합니다.|八点开始。
구|gu|[ku]|九|N|아홉 번 기차를 탑니다.|坐九号火车。
십|sip|[ɕip̚]|十|N|십 분만 기다리세요.|请等十分钟。
영|yeong|[jʌŋ]|零|N|온도가 영 도입니다.|温度是零度。
백|baek|[pɛk̚]|百|N|백 원짜리 표를 삽니다.|买一百韩元的票。
천|cheon|[tɕʰʌn]|千|N|천 미터를 걷습니다.|走一千米。
만|man|[man]|万|N|만 원짜리 지폐를 냅니다.|拿出一万韩元纸币。
억|eok|[ʌk̚]|亿|N|매출이 일억 원입니다.|销售额是一亿韩元。
하나|hana|[ha̠na̠]|一个|N|사과 하나만 주세요.|请只给一个苹果。
둘|dul|[tul]|两个|N|자리가 둘 있습니다.|有两个座位。
셋|set|[sʰet̚]|三个|N|상자 세 개가 놓여 있습니다.|摆着三个箱子。
넷|net|[net̚]|四个|N|계절은 넷입니다.|季节有四个。
다섯|daseot|[ta̠sʌt̚]|五个|N|달걀 다섯 개를 샀습니다.|买了五个鸡蛋。
여섯|yeoseot|[jʌsʌt̚]|六个|N|의자가 여섯 개 필요합니다.|需要六把椅子。
일곱|ilgop|[ilɡop̚]|七个|N|별을 일곱 개 셌습니다.|数了七颗星星。
여덟|yeodeol|[jʌdʌl]|八个|N|과자를 여덟 개 나눕니다.|把点心分成八份。
아홉|ahop|[aɦop̚]|九个|N|접시가 아홉 개 남았습니다.|还剩九个盘子。
열|yeol|[jʌl]|十（固有词）|N|열 살 학생입니다.|是十岁的学生。
스물|seumul|[sɯmul]|二十（固有词）|N|버스는 이십 분마다 옵니다.|公交车每二十分钟来一班。
이십|isip|[isip̚]|二十（汉字词）|N|이십 페이지까지 읽었습니다.|读到了第二十页。
삼십|samsip|[sʰa̠mɕip̚]|三十|N|삼십 분 동안 기다렸습니다.|等了三十分钟。
오십|osip|[osip̚]|五十|N|오십 명이 참석했습니다.|五十人参加了。
반|ban|[pan]|半；一半|N|케이크를 반 먹었습니다.|吃了半个蛋糕。
번호|beonho|[pʌnɦo]|号码|N|전화번호를 적어 주세요.|请写下电话号码。
숫자|sutja|[sut̚tɕa̠]|数字|N|숫자를 세는 것을 좋아합니다.|喜欢数数字。
세다|seda|[sʰeːda̠]|数；计数|N|돈을 세어 주세요.|请数一下钱。
더하다|deohada|[tʌɦa̠da̠]|加|N|삼 더하기 사는 칠입니다.|三加四等于七。
빼다|ppaeda|[p͈ɛda̠]|减；扣除|N|십에서 삼을 뺍니다.|从十里面减去三。
빨강|ppalgang|[p͈alɡa̠ŋ]|红色|C|빨강을 좋아합니다.|我喜欢红色。
파랑|parang|[pʰa̠ɾa̠ŋ]|蓝色|C|파랑 펜을 씁니다.|用蓝色笔。
하양|hayang|[ha̠ja̠ŋ]|白色|C|하양 셔츠를 빨았습니다.|洗了白衬衫。
검정|geomjeong|[kʌmdʑʌŋ]|黑色|C|검정 신발을 샀습니다.|买了黑鞋。
노랑|norang|[noɾa̠ŋ]|黄色|C|노랑 꽃이 피었습니다.|黄色的花开了。
초록|chorok|[tɕʰoɾok̚]|绿色|C|초록 잎이 아름답습니다.|绿叶很漂亮。
색|saek|[sɛk̚]|颜色|C|어떤 색을 좋아하세요?|你喜欢哪种颜色？
갈색|galsaek|[ka̠lsɛk̚]|棕色|C|갈색 강아지가 있습니다.|有一只棕色小狗。
회색|hoesaek|[høsɛk̚]|灰色|C|회색 하늘을 올려다봅니다.|仰望灰色的天空。
보라|bora|[poɾa̠]|紫色|C|보라 꽃을 장식합니다.|摆紫色的花。
분홍|bunhong|[punɦoŋ]|粉红色|C|분홍 원피스를 입습니다.|穿粉红色连衣裙。
주황|juhwang|[tɕuɦwa̠ŋ]|橙色|C|석양이 주황으로 변합니다.|夕阳变成橙色。
금색|geumsaek|[kɯmsɛk̚]|金色|C|금색 열쇠를 찾았습니다.|找到了金色的钥匙。
은색|eunsaek|[ɯnsɛk̚]|银色|C|은색 차가 서 있습니다.|停着一辆银色车。
하늘색|haneulsaek|[ha̠nɯlsɛk̚]|天蓝色|C|하늘색 하늘이 펼쳐집니다.|天蓝色的天空展开。
남색|namsaek|[na̠msɛk̚]|藏青色|C|남색 교복을 입습니다.|穿着藏青色校服。
빨간색|ppalgansaek|[p͈alɡa̠nsɛk̚]|红色（的）|C|빨간색 사과를 고릅니다.|挑红色的苹果。
파란색|paransaek|[pʰa̠ɾa̠nsɛk̚]|蓝色（的）|C|파란색 바다가 보입니다.|能看到蓝色的大海。
하얀색|hayansaek|[ha̠ja̠nsɛk̚]|白色（的）|C|하얀색 종이에 씁니다.|写在白色的纸上。
검은색|geomeunsaek|[kʌmɯnsɛk̚]|黑色（的）|C|검은색 고양이가 있습니다.|有一只黑猫。
노란색|noransaek|[noɾa̠nsɛk̚]|黄色（的）|C|노란색 모자를 씁니다.|戴黄色帽子。
알록달록|allokdallok|[a̠llo̞k̚t͈a̠llo̞k̚]|色彩斑斓的|C|알록달록 그림을 그립니다.|画色彩斑斓的画。
투명|tumyeong|[tʰumjʌŋ]|透明|C|투명한 컵을 씁니다.|使用透明杯子。
무지개색|mujigaesaek|[mudʑiɡɛsɛk̚]|彩虹色|C|무지개색 우산을 가지고 있습니다.|有一把彩虹色的伞。
연하다|yeonhada|[jʌnɦa̠da̠]|浅的；淡的|C|연한 색으로 염색했습니다.|染成了浅色。
음식|eumsik|[ɯmɕik̚]|食物|F|좋아하는 음식은 생선입니다.|喜欢的食物是鱼。
밥|bap|[pa̠p̚]|米饭；饭|F|밥을 짓습니다.|煮饭。
쌀|ssal|[s͈al]|米|F|쌀을 사러 갑니다.|去买米。
빵|ppang|[p͈a̠ŋ]|面包|F|아침에 빵을 먹습니다.|早上吃面包。
면|myeon|[mjʌn]|面条|F|면을 삶습니다.|煮面条。
국수|guksu|[kuks͈u]|面条|F|따뜻한 국수를 주문합니다.|点热面条。
우동|udong|[udoŋ]|乌冬面|F|우동을 먹고 싶습니다.|想吃乌冬面。
라면|ramyeon|[ɾa̠mjʌn]|拉面|F|라면을 끓입니다.|煮拉面。
김치|gimchi|[kimtɕʰi]|泡菜|F|김치는 인기가 많습니다.|泡菜很受欢迎。
초밥|chobap|[tɕʰoba̠p̚]|寿司|F|초밥을 먹으러 갑니다.|去吃寿司。
회|hoe|[hø]|生鱼片|F|회가 아주 신선합니다.|生鱼片非常新鲜。
달걀|dalgyal|[ta̠lɡja̠l]|鸡蛋|F|달걀을 두 개 씁니다.|用两个鸡蛋。
고기|gogi|[koɡi]|肉|F|고기가 다 구워졌습니다.|肉烤好了。
소고기|sogogi|[sʰo̞ɡo̞ɡi]|牛肉|F|소고기를 얇게 썹니다.|把牛肉切薄。
돼지고기|dwaejigogi|[twɛdʑiɡo̞ɡi]|猪肉|F|돼지고기와 채소를 볶습니다.|炒猪肉和蔬菜。
닭고기|dakgogi|[ta̠k̚k͈o̞ɡi]|鸡肉|F|닭고기를 삶습니다.|煮鸡肉。
생선|saengseon|[sɛŋsʌn]|鱼|F|생선을 굽습니다.|烤鱼。
채소|chaeso|[tɕʰɛsʰo̞]|蔬菜|F|채소를 많이 먹습니다.|多吃蔬菜。
과일|gwail|[kwa̠il]|水果|F|과일은 몸에 좋습니다.|水果对身体好。
사과|sagwa|[sʰa̠ɡwa̠]|苹果|F|사과를 하나 먹습니다.|吃一个苹果。
귤|gyul|[kjul]|橘子|F|귤은 겨울에 맛있습니다.|橘子冬天好吃。
바나나|banana|[pa̠na̠na̠]|香蕉|F|바나나를 자릅니다.|切香蕉。
딸기|ttalgi|[t͈a̠lɡi]|草莓|F|딸기를 접시에 놓습니다.|把草莓放在盘子里。
포도|podo|[pʰo̞do̞]|葡萄|F|포도가 잘 익었습니다.|葡萄熟了。
물|mul|[mul]|水|F|물 한 잔 주세요.|请给我一杯水。
차|cha|[tɕʰa̠]|茶|F|차를 마십시다.|喝茶吧。
커피|keopi|[kʰʌpʰi]|咖啡|F|커피에 설탕을 넣습니다.|往咖啡里加糖。
우유|uyu|[uju]|牛奶|F|우유를 사 오겠습니다.|去买牛奶。
주스|juseu|[tɕusɯ]|果汁|F|주스를 차갑게 합니다.|把果汁冰镇。
국|guk|[kuk̚]|汤|F|국이 뜨겁습니다.|汤是热的。
샐러드|saelleodeu|[sɛɭɭʌdɯ]|沙拉|F|샐러드를 만듭니다.|做沙拉。
소금|sogeum|[sʰo̞ɡɯm]|盐|F|소금을 조금 넣습니다.|加一点盐。
설탕|seoltang|[sʌltʰa̠ŋ]|糖|F|설탕은 달콤합니다.|糖是甜的。
간장|ganjang|[ka̠ndʑa̠ŋ]|酱油|F|간장을 뿌립니다.|浇上酱油。
된장|doenjang|[twɛndʑa̠ŋ]|大酱；味噌|F|된장으로 국을 끓입니다.|用大酱煮汤。
기름|gireum|[kiɾɯm]|油|F|프라이팬에 기름을 두릅니다.|往平底锅倒油。
케이크|keikeu|[kʰeikʰɯ]|蛋糕|F|생일에 케이크를 먹습니다.|生日吃蛋糕。
과자|gwaja|[kwa̠dʑa̠]|点心；饼干|F|과자를 조금만 먹습니다.|只吃少量点心。
도시락|dosirak|[toɕiɾa̠k̚]|便当|F|도시락을 싸 갑니다.|带着便当去。
아침|achim|[a̠tɕʰim]|早餐|F|아침은 일곱 시입니다.|早餐是七点。
점심|jeomsim|[tɕʌmɕim]|午餐|F|점심을 같이 먹습니다.|一起吃午饭。
저녁|jeonyeok|[tɕʌnjʌk̚]|晚餐|F|저녁을 만듭니다.|做晚饭。
요리|yori|[joɾi]|菜肴；烹饪|F|어머니의 요리는 맛있습니다.|妈妈做的菜好吃。
맛|mat|[ma̠t̚]|味道|F|이 국은 맛이 좋습니다.|这汤味道好。
맵다|maepda|[mɛp̚t͈a̠]|辣的|F|매운 음식을 좋아합니다.|喜欢辣的食物。
동물|dongmul|[toŋmul]|动物|A|동물이 사는 숲입니다.|动物居住的森林。
고양이|goyangi|[ko̞ja̠ŋi]|猫|A|고양이가 창문 옆에 있습니다.|猫在窗边。
개|gae|[kɛ]|狗|A|개가 달리고 있습니다.|狗在跑。
새|sae|[sɛ]|鸟|A|새가 하늘을 납니다.|鸟在天上飞。
금붕어|geumbungeo|[kɯmbuŋʌ]|金鱼|A|금붕어가 물속에서 헤엄칩니다.|金鱼在水里游。
말|mal|[ma̠l]|马|A|말이 빠르게 달립니다.|马跑得快。
소|so|[sʰo̞]|牛|A|소가 풀을 먹고 있습니다.|牛在吃草。
돼지|dwaeji|[twɛdʑi]|猪|A|돼지를 키웁니다.|养着猪。
양|yang|[ja̠ŋ]|羊|A|양의 털은 하얗습니다.|羊毛是白色的。
염소|yeomso|[jʌmsʰo̞]|山羊|A|염소가 바위를 오릅니다.|山羊爬岩石。
닭|dak|[ta̠k̚]|鸡|A|닭이 알을 낳습니다.|鸡下蛋。
오리|ori|[o̞ɾi]|鸭子|A|오리가 연못에 있습니다.|鸭子在池塘里。
비둘기|bidulgi|[piduɭɡi]|鸽子|A|비둘기가 공원에 모입니다.|鸽子聚集在公园。
참새|chamsae|[tɕʰa̠msʰɛ]|麻雀|A|참새가 창문 밖에 있습니다.|麻雀在窗外。
까마귀|kkamagwi|[k͈a̠ma̠ɡwi]|乌鸦|A|까마귀가 울고 있습니다.|乌鸦在叫。
개구리|gaeguri|[kɛɡuɾi]|青蛙|A|개구리가 연못에서 나왔습니다.|青蛙从池塘出来了。
뱀|baem|[pɛm]|蛇|A|뱀이 풀 속에 있습니다.|蛇在草里。
벌레|beolle|[pʌɭɭe]|虫子|A|벌레가 잎을 먹습니다.|虫子吃叶子。
나비|nabi|[na̠bi]|蝴蝶|A|나비가 꽃에 앉습니다.|蝴蝶停在花上。
꿀벌|kkulbeol|[k͈ulbʌl]|蜜蜂|A|꿀벌이 꽃의 꿀을 모읍니다.|蜜蜂采集花蜜。
개미|gaemi|[kɛmi]|蚂蚁|A|개미가 줄을 서서 걷습니다.|蚂蚁排成队走。
거미|geomi|[kʌmi]|蜘蛛|A|거미가 거미줄을 칩니다.|蜘蛛结网。
쥐|jwi|[tɕwi]|老鼠|A|쥐가 구석에 숨었습니다.|老鼠躲在角落。
토끼|tokki|[tʰo̞k͈i]|兔子|A|토끼가 풀을 먹고 있습니다.|兔子在吃草。
곰|gom|[ko̞m]|熊|A|곰은 긴 겨울을 잡니다.|熊睡过漫长的冬天。
호랑이|horangi|[ho̞ɾa̠ŋi]|老虎|A|호랑이는 숲의 왕입니다.|老虎是森林之王。
사자|saja|[sʰa̠dʑa̠]|狮子|A|사자가 큰 소리로 울부짖습니다.|狮子大声吼叫。
코끼리|kokkiri|[kʰo̞k͈iɾi]|大象|A|코끼리의 코는 깁니다.|大象的鼻子长。
원숭이|wonsungi|[wʌnsuŋi]|猴子|A|원숭이가 나무에 오릅니다.|猴子爬树。
사슴|saseum|[sʰa̠sɯm]|鹿|A|사슴이 조용히 서 있습니다.|鹿安静地站着。
여우|yeou|[jʌu]|狐狸|A|여우의 꼬리는 복슬복슬합니다.|狐狸的尾巴毛茸茸。
늑대|neukdae|[nɯk̚t͈ɛ]|狼|A|늑대의 울음소리가 들립니다.|听得到狼的嚎声。
거북|geobuk|[kʌbuk̚]|龟|A|거북이 연못에서 쉽니다.|龟在池塘休息。
고래|gorae|[ko̞ɾɛ]|鲸鱼|A|고래가 바다에서 헤엄칩니다.|鲸在海里游。
돌고래|dolgorae|[to̞lɡo̞ɾɛ]|海豚|A|돌고래가 수면 위로 뛰어오릅니다.|海豚跃出水面。
문어|muneo|[munʌ]|章鱼|A|문어는 다리가 여덟 개 있습니다.|章鱼有八条腿。
오징어|ojingeo|[o̞dʑiŋʌ]|鱿鱼|A|오징어를 구워 먹습니다.|烤鱿鱼吃。
게|ge|[ke]|螃蟹|A|게가 모래 위를 걷습니다.|螃蟹在沙滩上走。
새우|saeu|[sɛu]|虾|A|새우가 빨개졌습니다.|虾变红了。
조개|jogae|[tɕo̞ɡɛ]|贝|A|바닷가에서 조개를 주웠습니다.|在海边捡到了贝壳。
가족|gajok|[ka̠dʑok̚]|家人；家庭|M|가족과 여행합니다.|和家人旅行。
아버지|abeoji|[a̠bʌdʑi]|父亲|M|아버지는 의사입니다.|父亲是医生。
어머니|eomeoni|[ʌmʌni]|母亲|M|어머니는 요리를 잘합니다.|母亲擅长烹饪。
아빠|appa|[a̠p͈a̠]|爸爸（口语）|M|아빠는 집에 있습니다.|爸爸在家。
엄마|eomma|[ʌm͈a̠]|妈妈（口语）|M|엄마에게 전화합니다.|给妈妈打电话。
부모님|bumonim|[pumo̞nim]|父母（敬称）|M|부모님은 건강하십니다.|父母很健康。
아이|ai|[ai]|孩子|M|아이가 공원에서 놉니다.|孩子在公园玩。
아들|adeul|[a̠dɯl]|儿子|M|아들은 학생입니다.|儿子是学生。
딸|ttal|[t͈a̠l]|女儿|M|딸은 노래를 좋아합니다.|女儿喜欢唱歌。
남매|nammae|[na̠mmɛ]|兄妹；姐弟|M|남매가 셋 있습니다.|有三兄妹。
자매|jamae|[tɕa̠mɛ]|姐妹|M|자매는 사이가 좋습니다.|姐妹关系好。
형|hyeong|[hjʌŋ]|哥哥（男性称呼）|M|형은 회사에서 일합니다.|哥哥在公司工作。
누나|nuna|[nuna]|姐姐（男性称呼）|M|누나는 책을 읽고 있습니다.|姐姐在读书。
오빠|oppa|[o̞p͈a̠]|哥哥（女性称呼）|M|오빠는 아직 어립니다.|哥哥还很年轻。
언니|eonni|[ʌnni]|姐姐（女性称呼）|M|언니와 쇼핑을 갑니다.|和姐姐去买东西。
동생|dongsaeng|[toŋsɛŋ]|弟弟或妹妹|M|동생과 공원에서 놉니다.|和弟弟在公园玩。
할아버지|harabeoji|[ha̠ɾa̠bʌdʑi]|爷爷；祖父|M|할아버지가 신문을 읽습니다.|爷爷在读报。
할머니|halmeoni|[ha̠lmʌni]|奶奶；祖母|M|할머니는 차를 좋아합니다.|奶奶喜欢茶。
외할아버지|oeharabeoji|[øha̠ɾa̠bʌdʑi]|外公|M|외할아버지는 시골에 삽니다.|外公住在乡下。
외할머니|oehalmeoni|[øha̠lmʌni]|外婆|M|외할머니는 아침마다 산책합니다.|外婆每天早上散步。
남편|nampyeon|[na̠mpʰjʌn]|丈夫|M|남편과 함께 삽니다.|和丈夫一起生活。
아내|anae|[a̠nɛ]|妻子|M|아내는 꽃을 좋아합니다.|妻子喜欢花。
부인|buin|[puin]|太太；夫人|M|부인은 선생님입니다.|太太是老师。
결혼|gyeolhon|[kjʌɭɦon]|结婚|M|내년에 결혼합니다.|明年结婚。
부부|bubu|[pubu]|夫妻|M|부부가 가게를 열었습니다.|夫妻一起开了店。
가정|gajeong|[ka̠dʑʌŋ]|家庭|M|따뜻한 가정을 만듭니다.|建立温暖的家庭。
친척|chincheok|[tɕʰintɕʰʌk̚]|亲戚|M|설에 친척들이 모입니다.|春节亲戚们聚会。
삼촌|samchon|[sʰa̠mtɕʰon]|叔叔；舅舅|M|삼촌은 서울에 있습니다.|叔叔在首尔。
고모|gomo|[komo]|姑妈|M|고모가 편지를 보냈습니다.|姑妈寄来了信。
이모|imo|[imo]|姨妈|M|이모가 놀러 왔습니다.|姨妈来玩了。
조카|joka|[tɕo̞k̚a̠]|侄子；侄女；外甥|M|조카가 생일 선물을 좋아합니다.|侄子喜欢生日礼物。
손자|sonja|[sʰo̞ndʑa̠]|孙子|M|손자가 놀러 왔습니다.|孙子来玩了。
사촌|sachon|[sʰa̠tɕʰon]|堂表兄弟姐妹|M|사촌과 나이가 같습니다.|和表兄弟同岁。
아기|agi|[a̠ɡi]|婴儿|M|아기가 자고 있습니다.|婴儿在睡觉。
생일|saengil|[sɛŋil]|生日|M|생일을 축하합니다.|庆祝生日。
교통|gyotong|[kjotʰoŋ]|交通|T|교통이 편리합니다.|交通便利。
전철|jeoncheol|[tɕʌntɕʰʌl]|电气化铁路；城铁|T|전철을 타고 회사에 갑니다.|坐城铁去公司。
기차|gicha|[kitɕʰa]|火车|T|기차가 연기를 냅니다.|火车冒着烟。
고속철도|gosokcheoldo|[ko̞sʰo̞k̚tɕʰʌldo̞]|高速铁路|T|고속철도로 부산에 갑니다.|坐高铁去釜山。
지하철|jihacheol|[tɕiha̠tɕʰʌl]|地铁|T|지하철을 탑니다.|坐地铁。
버스|beoseu|[pʌsɯ]|公交车|T|버스가 왔습니다.|公交车来了。
택시|taeksi|[tʰɛks͈i]|出租车|T|택시를 부릅니다.|叫出租车。
자동차|jadongcha|[tɕa̠do̞ŋtɕʰa̠]|汽车|T|자동차를 운전합니다.|开车。
자전거|jajeongeo|[tɕa̠dʑʌŋɡʌ]|自行车|T|자전거로 학교에 갑니다.|骑自行车去学校。
오토바이|otobai|[o̞tʰo̞ba̠i]|摩托车|T|오토바이를 타고 있습니다.|骑着摩托车。
비행기|bihaenggi|[piha̠ŋɡi]|飞机|T|비행기를 타고 날아갑니다.|乘飞机飞。
배|bae|[pɛ]|船|T|배를 타고 섬에 갑니다.|坐船去岛上。
보트|boteu|[potʰɯ]|小船|T|보트를 젓습니다.|划小船。
트럭|teureok|[tʰɯɾʌk̚]|卡车|T|트럭이 짐을 나릅니다.|卡车运货。
정류장|jeongnyujang|[tɕʌŋnjudʑa̠ŋ]|车站（公交站）|T|정류장에서 기다립니다.|在车站等候。
역|yeok|[jʌk̚]|车站（火车站）|T|역은 이 근처에 있습니다.|火车站在附近。
공항|gonghang|[ko̞ŋɦa̠ŋ]|机场|T|공항으로 갑니다.|前往机场。
항구|hanggu|[ha̠ŋɡu]|港口|T|항구에 배가 들어옵니다.|船进港。
표|pyo|[pʰjo]|车票；票|T|표를 삽니다.|买票。
운전|unjeon|[undʑʌn]|驾驶|T|아버지는 운전을 잘합니다.|父亲驾驶技术好。
타다|tada|[tʰa̠da̠]|乘坐；骑|T|이 버스를 탑니다.|坐这辆公交车。
내리다|naerida|[nɛɾida̠]|下车；下来|T|다음 역에서 내립니다.|在下一站下车。
환승|hwanseung|[hwa̠nsɯŋ]|换乘|T|역에서 환승합니다.|在车站换乘。
도로|doro|[to̞ɾo̞]|道路|T|도로가 막힙니다.|道路拥堵。
다리|dari|[ta̠ɾi]|桥|T|다리를 건넙니다.|过桥。
교차로|gyocharo|[kjotɕʰa̠ɾo̞]|十字路口|T|교차로에서 돕니다.|在路口转弯。
신호등|sinhodeung|[sʰino̞dɯŋ]|红绿灯|T|신호등이 파랗게 바뀌었습니다.|信号灯变绿了。
주차장|juchajang|[tɕutɕʰa̠dʑa̠ŋ]|停车场|T|주차장이 가득 찼습니다.|停车场满了。
인도|indo|[indo]|人行道|T|인도로 걸어 주세요.|请走人行道。
정기권|jeonggwon|[tɕʌŋɡwʌn]|定期票；月票|T|정기권으로 지하철을 탑니다.|用月票坐地铁。
좌석|jwaseok|[tɕwa̠sʌk̚]|座位|T|좌석에 앉아 주세요.|请坐在座位上。
기사|gisa|[kisa̠]|司机|T|기사님이 친절합니다.|司机很亲切。
여행|yeohaeng|[jʌɦɛŋ]|旅行|T|여름에 여행합니다.|夏天去旅行。
출발|chulbal|[tɕʰulba̠l]|出发|T|아침 여덟 시에 출발합니다.|早上八点出发。
도착|dochak|[to̞tɕʰa̠k̚]|到达|T|기차가 제시간에 도착했습니다.|火车准时到达了。
매일|maeil|[mɛil]|每天|D|매일 한국어를 공부합니다.|每天学韩语。
오늘|oneul|[o̞nɯl]|今天|D|오늘은 날씨가 좋습니다.|今天天气好。
내일|naeil|[nɛil]|明天|D|내일은 쉬는 날입니다.|明天休息。
어제|eoje|[ʌdʑe]|昨天|D|어제는 비가 왔습니다.|昨天下雨了。
새벽|saebyeok|[sɛbjʌk̚]|黎明；清晨|D|새벽에 일찍 일어납니다.|清晨早起。
낮|nat|[na̠t̚]|白天；中午|D|낮에 점심을 먹습니다.|中午吃午饭。
밤|bam|[pa̠m]|夜晚|D|밤은 조용합니다.|晚上很安静。
지금|jigeum|[tɕiɡɯm]|现在|D|지금 집에 있습니다.|现在在家。
시간|sigan|[ɕiɡa̠n]|时间|D|시간이 없습니다.|没有时间。
시|si|[ɕi]|点；时|D|세 시에 만납시다.|三点见吧。
이번 주|ibeonju|[ibʌndʑu]|本周|D|이번 주는 바쁩니다.|这周很忙。
다음 주|daeumju|[ta̠ɯmdʑu]|下周|D|다음 주에 다시 만납시다.|下周再见。
지난주|jinanju|[tɕina̠ndʑu]|上周|D|지난주에 여행했습니다.|上周旅行了。
이번 달|ibeondal|[ibʌnda̠l]|本月|D|이번 달은 비가 많습니다.|这个月雨多。
올해|olhae|[o̞ɾɛ]|今年|D|올해는 덥습니다.|今年很热。
작년|jangnyeon|[tɕa̠ŋnjʌn]|去年|D|작년에 일본에 갔습니다.|去年去了日本。
내년|naenyeon|[nɛnjʌn]|明年|D|내년에 졸업합니다.|明年毕业。
월요일|wollyoil|[wʌɾjoil]|星期一|D|월요일부터 일합니다.|从星期一开始工作。
화요일|hwayoil|[hwa̠joil]|星期二|D|화요일에 회의가 있습니다.|星期二有会议。
수요일|suyoil|[sujoil]|星期三|D|수요일은 쉬는 날입니다.|星期三休息。
목요일|mokyoil|[mo̞ɡjoil]|星期四|D|목요일에 병원에 갑니다.|星期四去医院。
금요일|geumyoil|[kɯmjoil]|星期五|D|금요일 밤은 즐겁습니다.|星期五晚上很开心。
토요일|toyoil|[tʰo̞joil]|星期六|D|토요일에 쇼핑합니다.|星期六购物。
일요일|iryoil|[iɾjoil]|星期日|D|일요일은 집에 있습니다.|星期日在家。
주말|jumal|[tɕumal]|周末|D|주말에 영화를 봅니다.|周末看电影。
날씨|nalssi|[na̠ɭɕ͈i]|天气|D|날씨가 좋네요.|天气真好啊。
맑음|malgeum|[ma̠ɭɡɯm]|晴朗|D|내일은 맑음입니다.|明天是晴天。
비|bi|[pi]|雨|D|비가 오고 있습니다.|正在下雨。
함박눈|hambangnun|[ha̠mba̠ŋnun]|鹅毛大雪|D|함박눈이 내렸습니다.|下起了鹅毛大雪。
바람|baram|[pa̠ɾa̠m]|风|D|바람이 강합니다.|风很大。
집|jip|[tɕip̚]|家；房子|D|집에 돌아갑니다.|回家。
방|bang|[pa̠ŋ]|房间|D|방을 청소합니다.|打扫房间。
부엌|bueok|[puʌk̚]|厨房|D|부엌에서 요리합니다.|在厨房做饭。
욕실|yoksil|[jokɕil]|浴室|D|욕실에서 샤워합니다.|在浴室冲澡。
창문|changmun|[tɕʰa̠ŋmun]|窗户|D|창문을 열어 주세요.|请开窗。
문|mun|[mun]|门|D|문을 닫습니다.|关门。
책상|chaeksang|[tɕʰɛks͈a̠ŋ]|书桌|D|책상 위에 책이 있습니다.|桌上有书。
의자|uija|[ɰidʑa̠]|椅子|D|의자에 앉습니다.|坐在椅子上。
침대|chimdae|[tɕʰimdɛ]|床|D|침대에서 쉽니다.|在床上休息。
전화|jeonhwa|[tɕʌnɦwa̠]|电话|D|전화를 겁니다.|打电话。
휴대폰|hyudaepon|[çjudɛpʰon]|手机|D|휴대폰을 충전합니다.|给手机充电。
친구|chingu|[tɕʰinɡu]|朋友|D|친구와 이야기합니다.|和朋友聊天。
학교|hakgyo|[ha̠k̚k͈jo]|学校|D|학교에서 공부합니다.|在学校学习。
선생님|seonsaengnim|[sʰʌnsɛŋnim]|老师|D|선생님께 질문합니다.|向老师提问。
학생|haksaeng|[ha̠ksɛŋ]|学生|D|저는 학생입니다.|我是学生。
회사|hoesa|[ɸwe̞sa̠]|公司|D|회사에 갑니다.|去公司。
일하다|ilhada|[ilɦa̠da̠]|工作；做事|D|일이 끝났습니다.|工作结束了。
휴일|hyuil|[çuiɭ]|休息日；假日|D|내일은 휴일입니다.|明天是休息日。
쇼핑|syoping|[ɕopʰiŋ]|购物|D|저녁에 쇼핑합니다.|傍晚购物。
가게|gage|[ka̠ɡe]|商店|D|저 가게는 쌉니다.|那家店便宜。
돈|don|[ton]|钱|D|돈을 소중히 합니다.|珍惜钱。
이름|ireum|[iɾɯm]|名字|D|여기에 이름을 씁니다.|在这里写名字。
언어|eoneo|[ʌnʌ]|语言|D|언어를 배웁니다.|学习语言。
한국어|hangugeo|[ha̠nɡuɡʌ]|韩语|D|한국어를 연습합니다.|练习韩语。
공부|gongbu|[ko̞ŋbu]|学习|D|매일 밤 공부합니다.|每晚学习。
읽다|ikda|[ik̚t͈a̠]|读|D|책을 읽습니다.|读书。
쓰다|sseuda|[s͈ɯda̠]|写；使用；戴|D|편지를 씁니다.|写信。
말하다|malhada|[ma̠ɾɦa̠da̠]|说；交谈|D|한국어로 말합니다.|用韩语说。
듣다|deutda|[tɯt̚t͈a̠]|听|D|음악을 듣습니다.|听音乐。
보다|boda|[po̞da̠]|看|D|텔레비전을 봅니다.|看电视。
가다|gada|[ka̠da̠]|去|D|쇼핑하러 갑니다.|去买东西。
오다|oda|[o̞da̠]|来|D|친구가 옵니다.|朋友来。
돌아가다|doragada|[to̞ɾa̠ɡa̠da̠]|回去；返回|D|여섯 시에 돌아갑니다.|六点回去。
기다리다|gidarida|[kida̠ɾida̠]|等待|D|역에서 기다립니다.|在车站等。
놀다|nolda|[no̞ːlda̠]|玩|D|공원에서 놉니다.|在公园玩。
일어나다|ireonada|[iɾʌna̠da̠]|起床；发生|D|아침 일곱 시에 일어납니다.|早上七点起床。
자다|jada|[tɕa̠da̠]|睡觉|D|일찍 잡니다.|早睡。
씻다|ssitda|[ɕ͈it̚t͈a̠]|洗|D|손을 씻습니다.|洗手。
입다|ipda|[ip̚t͈a̠]|穿|D|셔츠를 입습니다.|穿衬衫。
알다|alda|[a̠lda̠]|知道；明白|D|뜻을 압니다.|明白意思。
좋아하다|joahada|[tɕo̞a̠ɦa̠da̠]|喜欢|D|저는 음악을 좋아합니다.|我喜欢音乐。
괜찮다|gwaenchanta|[kwɛntɕʰa̠ntʰa̠]|没关系；不错|D|이제 괜찮습니다.|现在已经没事了。
먹다|meokda|[mʌk̚t͈a̠]|吃|D|사과를 먹습니다.|吃苹果。
마시다|masida|[ma̠ɕida̠]|喝|D|물을 마십니다.|喝水。
배고프다|baegopeuda|[pɛɡo̞pʰɯda̠]|饿|D|배고파서 밥을 먹습니다.|肚子饿所以吃饭。
손|son|[sʰon]|手|D|손을 들어 주세요.|请举手。
발|bal|[pa̠l]|脚；腿|D|발이 아픕니다.|脚疼。
눈|nun|[nun]|眼睛|D|눈을 엽니다.|睁开眼睛。
귀|gwi|[kwi]|耳朵|D|귀가 좋습니다.|听力好。
입|ip|[ip̚]|嘴|D|입을 닦습니다.|擦嘴。
머리|meori|[mʌɾi]|头；头发|D|머리가 아픕니다.|头疼。
얼굴|eolgul|[ʌlɡul]|脸|D|얼굴을 씻습니다.|洗脸。
몸|mom|[mo̞m]|身体|D|몸을 움직입니다.|活动身体。
옷|ot|[ot̚]|衣服|D|옷을 빱니다.|洗衣服。
신발|sinbal|[ɕinba̠l]|鞋|D|신발을 신습니다.|穿鞋。
    """.trimIndent()
)

private val koreanVowels: List<ScriptGlyph> = listOf(
    ScriptGlyph("ㅏ", "a", "[a]"), ScriptGlyph("ㅐ", "ae", "[ɛ]"), ScriptGlyph("ㅑ", "ya", "[ja]"),
    ScriptGlyph("ㅒ", "yae", "[jɛ]"), ScriptGlyph("ㅓ", "eo", "[ʌ]"), ScriptGlyph("ㅔ", "e", "[e]"),
    ScriptGlyph("ㅕ", "yeo", "[jʌ]"), ScriptGlyph("ㅖ", "ye", "[je]"), ScriptGlyph("ㅗ", "o", "[o]"),
    ScriptGlyph("ㅘ", "wa", "[wa]"), ScriptGlyph("ㅙ", "wae", "[wɛ]"), ScriptGlyph("ㅚ", "oe", "[we]"),
    ScriptGlyph("ㅛ", "yo", "[jo]"), ScriptGlyph("ㅜ", "u", "[u]"), ScriptGlyph("ㅝ", "wo", "[wʌ]"),
    ScriptGlyph("ㅞ", "we", "[we]"), ScriptGlyph("ㅟ", "wi", "[wi]"), ScriptGlyph("ㅠ", "yu", "[ju]"),
    ScriptGlyph("ㅡ", "eu", "[ɯ]"), ScriptGlyph("ㅢ", "ui", "[ɰi]"), ScriptGlyph("ㅣ", "i", "[i]"),
)

/** 按韩文 Unicode 初声顺序排列（19 个辅音）。 */
private val koreanInitials: List<ScriptGlyph> = listOf(
    ScriptGlyph("ㄱ", "g", "[k]"), ScriptGlyph("ㄲ", "kk", "[k͈]"), ScriptGlyph("ㄴ", "n", "[n]"),
    ScriptGlyph("ㄷ", "d", "[t]"), ScriptGlyph("ㄸ", "tt", "[t͈]"), ScriptGlyph("ㄹ", "r", "[ɾ]"),
    ScriptGlyph("ㅁ", "m", "[m]"), ScriptGlyph("ㅂ", "b", "[p]"), ScriptGlyph("ㅃ", "pp", "[p͈]"),
    ScriptGlyph("ㅅ", "s", "[s]"), ScriptGlyph("ㅆ", "ss", "[s͈]"), ScriptGlyph("ㅇ", "", "[/ŋ]"),
    ScriptGlyph("ㅈ", "j", "[tɕ]"), ScriptGlyph("ㅉ", "jj", "[tɕ͈]"), ScriptGlyph("ㅊ", "ch", "[tɕʰ]"),
    ScriptGlyph("ㅋ", "k", "[kʰ]"), ScriptGlyph("ㅌ", "t", "[tʰ]"), ScriptGlyph("ㅍ", "p", "[pʰ]"),
    ScriptGlyph("ㅎ", "h", "[h]"),
)

private fun koreanScriptChapters(): List<ScriptChapter> {
    val basicVowels = listOf("ㅏ", "ㅑ", "ㅓ", "ㅕ", "ㅗ", "ㅛ", "ㅜ", "ㅠ", "ㅡ", "ㅣ").toSet()
    val basicConsonants = listOf("ㄱ", "ㄴ", "ㄷ", "ㄹ", "ㅁ", "ㅂ", "ㅅ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ").toSet()
    val syllables = buildList {
        koreanInitials.forEachIndexed { initialIndex, initial ->
            koreanVowels.forEachIndexed { vowelIndex, vowel ->
                val code = 0xAC00 + initialIndex * 21 * 28 + vowelIndex * 28
                val romanized = initial.romanization + vowel.romanization
                val phonetic = if (initial.glyph == "ㅇ") {
                    vowel.pronunciation
                } else {
                    "[${initial.pronunciation.trim('[', ']')}${vowel.pronunciation.trim('[', ']')}]"
                }
                add(
                    ScriptGlyph(
                        glyph = code.toChar().toString(),
                        romanization = romanized.ifEmpty { vowel.romanization },
                        pronunciation = phonetic,
                    )
                )
            }
        }
    }
    return listOf(
        ScriptChapter(
            title = "基本元音（10）",
            note = "ㅏ ㅑ ㅓ ㅕ ㅗ ㅛ ㅜ ㅠ ㅡ ㅣ；横线或竖线方向表示音节朝向。",
            glyphs = koreanVowels.filter { it.glyph in basicVowels },
        ),
        ScriptChapter(
            title = "复合元音（11）",
            note = "ㅐ ㅒ ㅔ ㅖ ㅘ ㅙ ㅚ ㅝ ㅞ ㅟ ㅢ；由基本元音合成。",
            glyphs = koreanVowels.filter { it.glyph !in basicVowels },
        ),
        ScriptChapter(
            title = "基本辅音（14）",
            note = "ㄱ ㄴ ㄷ ㄹ ㅁ ㅂ ㅅ ㅇ ㅈ ㅊ ㅋ ㅌ ㅍ ㅎ；初声与终声的发音会变化。",
            glyphs = koreanInitials.filter { it.glyph in basicConsonants },
        ),
        ScriptChapter(
            title = "紧音（双辅音，5）",
            note = "ㄲ ㄸ ㅃ ㅆ ㅉ；发音更紧、更短。",
            glyphs = koreanInitials.filter { it.glyph !in basicConsonants },
        ),
        ScriptChapter(
            title = "辅音与元音组合拼读（19×21=399）",
            note = "按韩文 Unicode 初声顺序排列，展示全部无终声音节组合（不含收音）。",
            glyphs = syllables,
        ),
    )
}
