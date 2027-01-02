package io.github.samolego.canta.data.learning

/** 300 个基础德语词：每行是词条 | 中文释义 | 发音提示。 */
internal val germanWords: List<WordEntry> by lazy { buildList {
    addAll(germanEntries(WordCategory.NUMBERS, """
        null|零|null
        eins|一|aints
        zwei|二|tsvai
        drei|三|drai
        vier|四|feer
        fünf|五|fuenf
        sechs|六|zeks
        sieben|七|ZEE-ben
        acht|八|akht
        neun|九|noyn
        zehn|十|tsayn
        elf|十一|elf
        zwölf|十二|tsvoelf
        dreizehn|十三|DRAI-tsayn
        vierzehn|十四|FEER-tsayn
        fünfzehn|十五|FUENF-tsayn
        sechzehn|十六|ZEKS-tsayn
        siebzehn|十七|ZEEP-tsayn
        achtzehn|十八|AKH-tsayn
        neunzehn|十九|NOYN-tsayn
        zwanzig|二十|TSVAN-tsikh
        einundzwanzig|二十一|AIN-oont-tsvan-tsikh
        dreißig|三十|DRAI-sikh
        vierzig|四十|FEER-tsikh
        fünfzig|五十|FUENF-tsikh
        sechzig|六十|ZEK-tsikh
        siebzig|七十|ZEEP-tsikh
        achtzig|八十|AKH-tsikh
        neunzig|九十|NOYN-tsikh
        hundert|百|HOON-dert
        tausend|千|TOW-zent
        Million|百万|mil-YOHN
        Milliarde|十亿|mil-YAR-duh
        erste|第一|EHR-stuh
        zweite|第二|TSVAI-tuh
        dritte|第三|DRIT-uh
        vierte|第四|FEER-tuh
        fünfte|第五|FUENF-tuh
        sechste|第六|ZEKS-tuh
        siebte|第七|ZEEP-tuh
        achte|第八|AKH-tuh
        neunte|第九|NOYN-tuh
        zehnte|第十|TSAYN-tuh
    """))
    addAll(germanEntries(WordCategory.COLORS, """
        Farbe|颜色|FAR-buh
        rot|红色|roht
        orange|橙色|oh-RAHN-zhuh
        gelb|黄色|gelp
        grün|绿色|gruen
        blau|蓝色|blau
        lila|紫色|LEE-lah
        rosa|粉色|ROH-zah
        schwarz|黑色|shvarts
        weiß|白色|vais
        grau|灰色|grau
        braun|棕色|braun
        golden|金色的|GOL-den
        silbern|银色的|ZIL-bern
        beige|米色|behzh
        cremefarben|奶油色|KREHM-far-ben
        dunkelblau|深蓝色|DOON-kel-blau
        hellblau|浅蓝色|HEL-blau
        dunkelgrün|深绿色|DOON-kel-gruen
        hellgrün|浅绿色|HEL-gruen
        dunkelgrau|深灰色|DOON-kel-grau
        hellgrau|浅灰色|HEL-grau
        tiefrot|鲜红色|TEEF-roht
        dunkelrot|深红色|DOON-kel-roht
        himmelblau|天蓝色|HIM-mel-blau
        meeresblau|海蓝色|MEH-res-blau
        grasgrün|草绿色|GRAHSS-gruen
        flaschengrün|墨绿色|FLASH-shen-gruen
        purpurrot|紫红色|POOR-poor-roht
        violett|紫罗兰色|vee-oh-LET
        kaffeebraun|咖啡色|KAH-feh-braun
        pfirsichfarben|桃色|PFIR-zikh-far-ben
        olivgrün|橄榄绿色|oh-LEEF-gruen
        zitronengelb|柠檬黄色|tsee-TROH-nen-gelp
        rosenrot|玫瑰红色|ROH-zen-roht
        elfenbein|象牙色|EL-fen-bain
        bunt|彩色的|boont
        einfarbig|单色的|AIN-far-bikh
        farblos|无色的|FARP-lohs
        hell|明亮的|hel
        dunkel|暗淡的|DOON-kel
        hellrosa|浅粉色|HEL-roh-zah
        dunkelbraun|深棕色|DOON-kel-braun
    """))
    addAll(germanEntries(WordCategory.FOOD, """
        Essen|食物|EH-sen
        Reis|米饭；大米|rais
        Brot|面包|broht
        Nudel|面条|NOO-del
        Spaghetti|意大利面|shpah-GEH-tee
        Mehl|面粉|mehl
        Suppe|汤|ZOOP-uh
        Salat|沙拉|zah-LAHT
        Fleisch|肉|flaish
        Rindfleisch|牛肉|RINT-flaish
        Schweinefleisch|猪肉|SHVAI-nuh-flaish
        Hähnchen|鸡肉；小鸡|HEHN-khen
        Lachs|鲑鱼；三文鱼|lahks
        Ei|蛋|ai
        Käse|奶酪|KEH-zuh
        Milch|牛奶|milkh
        Joghurt|酸奶|YOH-goort
        Butter|黄油|BOOT-ter
        Öl|油|oel
        Salz|盐|zalts
        Zucker|糖|TSOOK-er
        Pfeffer|胡椒|PFEF-fer
        Tomate|番茄|toh-MAH-tuh
        Kartoffel|土豆|kar-TOF-fel
        Zwiebel|洋葱|TSVEE-bel
        Knoblauch|大蒜|KNOB-laukh
        Karotte|胡萝卜|kah-ROT-tuh
        Kohl|卷心菜|kohl
        Salatkopf|生菜头|zah-LAHT-kopf
        Gurke|黄瓜|GOOR-kuh
        Bohne|豆|BOH-nuh
        Erbse|豌豆|EHRP-zuh
        Mais|玉米|mais
        Apfel|苹果|AP-fel
        Banane|香蕉|bah-NAH-nuh
        Mandarine|橘子|man-dah-REE-nuh
        Traube|葡萄|TRAU-buh
        Erdbeere|草莓|EHRT-beh-ruh
        Zitrone|柠檬|tsee-TROH-nuh
        Wassermelone|西瓜|VAS-ser-meh-loh-nuh
        Tee|茶|teh
        Kaffee|咖啡|KAH-feh
        Kartoffelsalat|土豆沙拉|kar-TOF-fel-zah-laht
    """))
    addAll(germanEntries(WordCategory.ANIMALS, """
        Tier|动物|teer
        Hund|狗|hoont
        Katze|猫|KAT-suh
        Vogel|鸟|FOH-gel
        Fisch|鱼|fish
        Pferd|马|pfehrt
        Kuh|牛|koo
        Schwein|猪|shvain
        Schaf|绵羊|shahf
        Ziege|山羊|TSEE-guh
        Huhn|鸡|hoon
        Ente|鸭|EN-tuh
        Gans|鹅|gahns
        Kaninchen|兔子|kah-NIN-khen
        Maus|老鼠|maus
        Ratte|大鼠|RAT-uh
        Eichhörnchen|松鼠|AIKH-hoern-khen
        Fuchs|狐狸|fooks
        Wolf|狼|volf
        Bär|熊|behr
        Löwe|狮子|LOE-vuh
        Tiger|老虎|TEE-ger
        Elefant|大象|eh-leh-FANT
        Affe|猴子|AF-fuh
        Giraffe|长颈鹿|zhee-RAH-fuh
        Zebra|斑马|TSEE-brah
        Hirsch|鹿|hirsh
        Kamel|骆驼|kah-MEHL
        Panda|熊猫|PAN-dah
        Pinguin|企鹅|PIN-gveen
        Wal|鲸|vahl
        Hai|鲨鱼|hai
        Frosch|青蛙|frosh
        Schildkröte|乌龟|SHILT-kroe-tuh
        Schlange|蛇|SHLANG-uh
        Biene|蜜蜂|BEE-nuh
        Schmetterling|蝴蝶|SHMET-ter-link
        Ameise|蚂蚁|ah-MAI-zuh
        Spinne|蜘蛛|SHPIN-uh
        Adler|鹰|AHD-ler
        Eule|猫头鹰|OI-luh
        Papagei|鹦鹉|pah-pah-GAI
    """))
    addAll(germanEntries(WordCategory.FAMILY, """
        Familie|家庭；家人|fah-MEEL-yuh
        Mutter|母亲|MOOT-ter
        Vater|父亲|FAH-ter
        Eltern|父母|EL-tern
        Kind|孩子|kint
        Sohn|儿子|zohn
        Tochter|女儿|TOKH-ter
        Bruder|兄弟|BROO-der
        Schwester|姐妹|SHVES-ter
        Geschwister|兄弟姐妹|geh-SHVIS-ter
        Ehemann|丈夫|EH-uh-mahn
        Ehefrau|妻子|EH-uh-frau
        Partner|伴侣|PART-ner
        Großvater|祖父；外祖父|GROHSS-fah-ter
        Großmutter|祖母；外祖母|GROHSS-moot-ter
        Großeltern|祖父母；外祖父母|GROHSS-el-tern
        Enkel|孙子；外孙子|EN-kel
        Enkelin|孙女；外孙女|EN-kel-in
        Onkel|叔叔；舅舅|ON-kel
        Tante|姑妈；姨妈|TAN-tuh
        Neffe|侄子；外甥|NEF-uh
        Nichte|侄女；外甥女|NIKH-tuh
        Cousin|堂/表兄弟|koo-ZEHS
        Cousine|堂/表姐妹|koo-SEE-nuh
        Verwandte|亲戚|fer-VAN-teh
        Baby|婴儿|BEH-bee
        Säugling|婴儿|ZOI-gling
        Kleinkind|学步儿童|KLAIN-kint
        Teenager|青少年|TEE-neh-jer
        Erwachsene|成年人|er-VAKS-se-nuh
        Zwilling|双胞胎之一|TSVIL-link
        Stiefmutter|继母|SHTEEF-moot-ter
        Stiefvater|继父|SHTEEF-fah-ter
        Stiefbruder|继兄弟|SHTEEF-broo-der
        Stiefschwester|继姐妹|SHTEEF-shves-ter
        Schwiegermutter|婆婆；岳母|SHVEE-ger-moot-ter
        Schwiegervater|公公；岳父|SHVEE-ger-fah-ter
        Schwägerin|嫂子；弟媳|SHVEH-geh-rin
        Schwager|姐夫；妹夫|SHVAH-ger
        Einzelkind|独生子女|AIN-tsel-kint
        Hochzeit|婚礼|HOKH-tsait
        Ehe|婚姻|EH-uh
    """))
    addAll(germanEntries(WordCategory.TRANSPORT, """
        Verkehrsmittel|交通工具|fer-KEHRS-mit-tel
        Auto|汽车|OU-toh
        Bus|公共汽车|booss
        Zug|火车|tsook
        U-Bahn|地铁|OO-bahn
        Straßenbahn|有轨电车|SHTRAH-sen-bahn
        Taxi|出租车|TAK-see
        Fahrrad|自行车|FAHR-raht
        Motorrad|摩托车|moh-TOHR-raht
        Lastwagen|卡车|LAST-vah-gen
        Lieferwagen|厢式货车|LEE-fer-vah-gen
        LKW|卡车|el-kah-vay
        Schiff|船；轮船|shif
        Boot|小船|boht
        Fähre|渡船|FEH-ruh
        Flugzeug|飞机|FLOOK-tsoyk
        Hubschrauber|直升机|HOOP-shrau-ber
        Flughafen|机场|FLOOK-hah-fen
        Bahnhof|火车站|BAHN-hohf
        Haltestelle|公交站；停靠站|HAL-teh-shtel-luh
        Bahnsteig|站台|BAHN-shtaik
        Fahrkarte|车票|FAHR-kar-tuh
        Fahrer|司机|FAH-rer
        Pilot|飞行员|pee-LOHT
        Fahrgast|乘客|FAHR-gahst
        Straße|道路；街道|SHTRAH-suh
        Autobahn|高速公路|OU-toh-bahn
        Brücke|桥|BRUEK-uh
        Tunnel|隧道|TOON-nel
        Verkehr|车流；交通|fer-KEHR
        Ampel|交通信号灯|AM-pel
        Parkplatz|停车场|PARK-plats
        Garage|车库|gah-RAH-zhuh
        Kraftstoff|燃料|KRAFT-shtof
        Benzin|汽油|ben-TSEEN
        Diesel|柴油|DEE-zel
        Motor|发动机|MOH-tohr
        Rad|车轮|raht
        Sicherheitsgurt|安全带|ZIKH-er-haits-goort
        Landkarte|地图|LANT-kar-tuh
        Reise|旅行|RAI-zuh
        Fahrt|行程；乘车|fahrt
    """))
    addAll(germanEntries(WordCategory.DAILY_LIFE, """
        Zuhause|家|tsoo-HAU-zuh
        Haus|房子|hauss
        Zimmer|房间|TSIM-mer
        Tür|门|tuer
        Fenster|窗户|FEN-ster
        Bett|床|bet
        Stuhl|椅子|shtool
        Tisch|桌子|tish
        Schreibtisch|书桌|SHRAIP-tish
        Lampe|灯|LAM-puh
        Schlüssel|钥匙|SHLUES-sel
        Telefon|电话|teh-leh-FOHN
        Handy|手机|HEN-dee
        Computer|电脑|kom-PYOO-ter
        Buch|书|bookh
        Stift|笔|shtift
        Tasche|包|TASH-uh
        Kleidung|衣服|KLAI-doong
        Hemd|衬衫|hemt
        Hose|裤子|HOH-zuh
        Schuhe|鞋|SHOO-uh
        Hut|帽子|hoot
        Uhr|钟；表|oor
        Armbanduhr|手表|ARM-bant-oor
        Morgen|早晨|MOR-gen
        Vormittag|上午|FOR-mit-tahk
        Mittag|中午|MIT-tahk
        Nachmittag|下午|NAKH-mit-tahk
        Mittagessen|午餐|MIT-tahk-es-sen
        Abend|傍晚；晚上|AH-bent
        Nacht|夜晚|nakht
        Tag|一天；白天|tahk
        Woche|星期；周|VOKH-uh
        Monat|月|MOH-naht
        Jahr|年|yahr
        heute|今天|HOI-tuh
        übermorgen|后天|UE-ber-mor-gen
        gestern|昨天|GES-tern
        Arbeit|工作|AR-bait
        Schule|学校|SHOO-luh
        Geschäft|商店|geh-SHEFT
        Geld|钱|gelt
        Wasser|水|VAS-ser
        Toilette|厕所|toh-eh-LET-uh
        Küche|厨房|KUE-khuh
    """))
}
}

private val germanExampleRows: Map<String, Pair<String, String>> = """
null=Die Temperatur sank heute Nacht auf null Grad.|昨晚气温降到了零度。
eins=Ich habe nur eins von den Büchern gekauft.|那些书我只买了一本。
zwei=Zwei Kinder spielen im Garten.|两个孩子正在花园里玩。
drei=Wir haben drei Tage auf die Antwort gewartet.|我们等答复等了三天。
vier=Ein Tisch hat vier Beine.|桌子有四条腿。
fünf=Fünf Schüler kamen früh zur Schule.|五名学生很早就到了学校。
sechs=Mein Wecker klingelt um sechs Uhr.|我的闹钟六点响。
sieben=Eine Woche hat sieben Tage.|一周有七天。
acht=Der Laden öffnet um acht Uhr.|商店八点开门。
neun=Die Schule beginnt um neun Uhr.|学校九点开始上课。
zehn=Bitte zählen Sie bis zehn.|请数到十。
elf=Die Mannschaft hat elf Spieler.|这支球队有十一名队员。
zwölf=Das Jahr hat zwölf Monate.|一年有十二个月。
dreizehn=Mein Cousin ist dreizehn Jahre alt.|我的表弟十三岁。
vierzehn=Im Raum stehen vierzehn Stühle.|房间里放着十四把椅子。
fünfzehn=Der Kurs beginnt um Viertel nach zwei.|课程在两点一刻开始。
sechzehn=Sie hat sechzehn Erdbeeren gekauft.|她买了十六颗草莓。
siebzehn=Er zog mit siebzehn Jahren in eine andere Stadt.|他十七岁时搬到了另一个城市。
achtzehn=Zur Feier kamen achtzehn Gäste.|有十八位客人来参加庆祝。
neunzehn=Der Zug fährt um neunzehn Uhr ab.|火车十九点出发。
zwanzig=Das Kind kann bis zwanzig zählen.|这个孩子能数到二十。
einundzwanzig=Mein Bruder wird nächsten Monat einundzwanzig.|我哥哥下个月满二十一岁。
dreißig=Der Film beginnt in dreißig Minuten.|电影三十分钟后开始。
vierzig=Mein Vater ist vierzig Jahre alt.|我父亲四十岁。
fünfzig=Die Jacke kostet fünfzig Euro.|这件夹克五十欧元。
sechzig=Eine Stunde hat sechzig Minuten.|一小时有六十分钟。
siebzig=Meine Großmutter wird dieses Jahr siebzig.|我奶奶今年七十岁。
achtzig=Achtzig Zuhörer saßen im Saal.|八十名听众坐在大厅里。
neunzig=Der Läufer brauchte neunzig Sekunden.|那位跑者用了九十秒。
hundert=Das Buch hat hundert Seiten.|这本书有一百页。
tausend=In der Bibliothek stehen tausend Bücher.|图书馆里有上千本书。
Million=Eine Million ist eine sehr große Zahl.|一百万是一个非常大的数。
Milliarde=Das Unternehmen investiert eine Milliarde Euro.|公司投资十亿欧元。
erste=Der erste Zug fährt um sieben Uhr ab.|第一班火车七点出发。
zweite=Er belegte den zweiten Platz im Rennen.|他在比赛中获得第二名。
dritte=Die dritte Aufgabe ist etwas schwerer.|第三道题稍难一些。
vierte=Sie wohnt im vierten Stock.|她住在四楼。
fünfte=Das fünfte Kapitel ist besonders spannend.|第五章特别精彩。
sechste=Sein Büro liegt im sechsten Stock.|他的办公室在六楼。
siebte=Am siebten Tag der Woche ist Sonntag.|一周的第七天是星期日。
achte=Er war der achte Gast am Tisch.|他是桌旁第八位客人。
neunte=Der neunte Buchstabe im Alphabet ist I.|字母表第九个字母是 I。
zehnte=Ich rufe dich zum zehnten Mal an.|这是我第十次给你打电话。
Farbe=Welche Farbe gefällt dir?|你喜欢什么颜色？
rot=Die rote Jacke steht ihr sehr gut.|这件红色夹克很适合她。
orange=Im Herbst werden die Blätter orange.|秋天树叶变成橙色。
gelb=Die Sonnenblumen leuchten gelb.|向日葵闪着黄色的光。
grün=Nach dem Regen sind die Felder grün.|雨后田野一片翠绿。
blau=Der Himmel ist heute blau.|今天天空是蓝色的。
lila=Sie hat die Wand lila gestrichen.|她把墙刷成了紫色。
rosa=Die Kleine wählte einen rosa Ballon.|小女孩选了一个粉色气球。
schwarz=Er trägt einen schwarzen Mantel.|他穿着一件黑色大衣。
weiß=Schnee bedeckt das Dach weiß.|白雪覆盖了屋顶。
grau=Am Himmel hängen graue Wolken.|天边挂着灰云。
braun=Der Hund hat braunes Fell.|这只狗有棕色的毛。
golden=Der Ring glänzt golden.|戒指闪着金色的光。
silbern=Die Kette ist silbern.|这条项链是银制的。
beige=Die Wände sind beige gestrichen.|墙壁漆成了米色。
cremefarben=Die Vorhänge sind cremefarben.|窗帘是奶油色的。
dunkelblau=Er trägt ein dunkelblaues Hemd.|他穿着一件深蓝色衬衫。
hellblau=Das Kleid ist hellblau.|这条裙子是浅蓝色的。
dunkelgrün=Der Wald sieht im Winter dunkelgrün aus.|冬天森林显得深绿。
hellgrün=Die Blätter sind im Frühling hellgrün.|春天叶子是浅绿色的。
dunkelgrau=Das Fahrrad ist dunkelgrau.|这辆自行车是深灰色的。
hellgrau=Die Wand wurde hellgrau gestrichen.|墙漆成了浅灰色。
tiefrot=Eine tiefrote Rose steht in der Vase.|花瓶里插着一朵鲜红的玫瑰。
dunkelrot=Der Wein hat eine dunkelrote Farbe.|这葡萄酒呈暗红色。
himmelblau=Ihr Schal ist himmelblau.|她的围巾是天蓝色的。
meeresblau=Das Wasser am Strand ist meeresblau.|海滩边的海水呈海蓝色。
grasgrün=Die Wiese leuchtet grasgrün.|草地呈现鲜亮的草绿色。
flaschengrün=Die Flasche hat ein flaschengrünes Glas.|这只瓶子是墨绿色的玻璃。
purpurrot=Die Blüte ist purpurrot.|这朵花呈紫红色。
violett=Im Garten blühen violette Blumen.|花园里开着紫罗兰色的花。
kaffeebraun=Die Ledertasche ist kaffeebraun.|这个皮包是咖啡色的。
pfirsichfarben=Die Wand hat einen pfirsichfarbenen Ton.|墙呈桃色。
olivgrün=Die Jacke ist olivgrün.|这件夹克是橄榄绿色的。
zitronengelb=Das Auto ist zitronengelb.|这辆车是柠檬黄色的。
rosenrot=Das Kleid ist rosenrot.|这条裙子是玫瑰红色的。
elfenbein=Die Tasten des Klaviers sind elfenbein.|钢琴琴键是象牙白色的。
bunt=Die Blumen sind bunt.|花儿五颜六色。
einfarbig=Das Tuch ist einfarbig.|这块布是单色的。
farblos=Die Flüssigkeit ist farblos.|这种液体是无色的。
hell=Das Zimmer ist sehr hell.|房间非常明亮。
dunkel=Es wird draußen langsam dunkel.|外面天色渐渐暗了。
hellrosa=Das Tuch ist hellrosa.|这块布是浅粉色的。
dunkelbraun=Der Tisch ist dunkelbraun.|这张桌子是深棕色的。
Essen=Im Kühlschrank gibt es viel Essen.|冰箱里有很多食物。
Reis=Zum Abendessen essen wir Reis.|我们晚餐吃米饭。
Brot=Meine Mutter hat frisches Brot gebacken.|我妈妈烤了新鲜面包。
Nudel=Ich habe eine Nudel in die Suppe gelegt.|我在汤里放了一根面条。
Spaghetti=Er kocht heute Spaghetti.|他今天做意大利面。
Mehl=Für den Kuchen brauchen wir Mehl.|做蛋糕需要面粉。
Suppe=Die Suppe ist noch zu heiß.|汤还太烫。
Salat=Wir bereiten einen frischen Salat zu.|我们准备一份新鲜沙拉。
Fleisch=Das Fleisch muss noch etwas kochen.|肉还需要再煮一会儿。
Rindfleisch=Das Rindfleisch ist zart und lecker.|这牛肉又嫩又好吃。
Schweinefleisch=Im Supermarkt gibt es frisches Schweinefleisch.|超市有新鲜猪肉。
Hähnchen=Zum Mittagessen gibt es Hähnchen.|午餐吃鸡肉。
Lachs=Der Lachs schmeckt mit Zitrone besonders gut.|三文鱼配柠檬特别好吃。
Ei=Ich koche ein Ei zum Frühstück.|我早餐煮一个鸡蛋。
Käse=Er reibt Käse über die Nudeln.|他在面条上撒奶酪。
Milch=Das Kind trinkt jeden Abend Milch.|这孩子每晚喝牛奶。
Joghurt=Ich esse Joghurt mit Beeren.|我吃酸奶配浆果。
Butter=Streiche Butter auf das Brot.|在面包上涂黄油。
Öl=Erhitze das Öl vor dem Braten.|煎之前先把油加热。
Salz=Gib etwas Salz in die Suppe.|往汤里加一点盐。
Zucker=Sie trinkt ihren Tee mit Zucker.|她喝茶加糖。
Pfeffer=Mahle etwas Pfeffer über den Salat.|在沙拉上磨些胡椒。
Tomate=Schneide die Tomate für das Brot.|把番茄切片做三明治。
Kartoffel=Er schält eine Kartoffel für das Abendessen.|他晚餐削一个土豆。
Zwiebel=Die Zwiebel bringt mich zum Weinen.|洋葱让我流泪。
Knoblauch=Der Knoblauch gibt dem Gericht viel Geschmack.|大蒜给菜增添浓郁的味道。
Karotte=Das Kaninchen frisst eine Karotte.|兔子吃胡萝卜。
Kohl=Sie schneidet Kohl für die Suppe.|她切卷心菜做汤。
Salatkopf=Im Kühlschrank liegt ein Salatkopf.|冰箱里放着一颗生菜。
Gurke=Die Gurke ist kühl und knackig.|这根黄瓜清凉脆嫩。
Bohne=Die Bohne ist rund und glatt.|这颗豆子又圆又滑。
Erbse=Die Erbse rollte vom Teller.|那颗豌豆从盘子上滚了下来。
Mais=Im Sommer ist der Mais süß.|夏天的玉米很甜。
Apfel=Nach dem Mittagessen isst sie einen Apfel.|午饭后她吃一个苹果。
Banane=Die Banane ist reif und süß.|这根香蕉熟了，很甜。
Mandarine=Er schält eine Mandarine für das Kind.|他给孩子剥一个橘子。
Traube=Er pflückt eine Traube vom Strauch.|他从藤上摘下一颗葡萄。
Erdbeere=Die Erdbeere schmeckt süß und saftig.|这颗草莓又甜又多汁。
Zitrone=Gib etwas Zitronensaft zum Fisch.|往鱼里加点柠檬汁。
Wassermelone=Wir teilen uns eine Scheibe Wassermelone.|我们分吃一块西瓜。
Tee=Er trinkt nachmittags Tee.|他下午喝茶。
Kaffee=Sie trinkt morgens Kaffee.|她早上喝咖啡。
Kartoffelsalat=Der Kartoffelsalat schmeckt nach Omas Rezept.|这土豆沙拉尝起来像奶奶的手艺。
Tier=Im Zoo leben viele Tiere.|动物园里生活着许多动物。
Hund=Der Hund wartet an der Tür auf mich.|狗在门口等我。
Katze=Die Katze schläft auf dem Sofa.|猫在沙发上睡觉。
Vogel=Ein Vogel singt im Baum.|一只鸟在树上唱歌。
Fisch=Im Teich schwimmen viele Fische.|池塘里游着许多鱼。
Pferd=Das Pferd galoppiert über die Wiese.|马跑过草地。
Kuh=Die Kuh gibt uns Milch.|奶牛给我们提供牛奶。
Schwein=Das Schwein wälzt sich im Schlamm.|猪在泥里打滚。
Schaf=Der Hirte hütet seine Schafe.|牧羊人照看羊群。
Ziege=Die Ziege klettert auf den Hügel.|山羊爬上小山。
Huhn=Das Huhn hat heute Morgen ein Ei gelegt.|母鸡今天早上下了一个蛋。
Ente=Die Ente schwimmt über den Teich.|鸭子游过池塘。
Gans=Eine Gans schnattert am See.|一只鹅在湖边嘎嘎叫。
Kaninchen=Das Kaninchen knabbert an einem Blatt.|兔子啃着一片叶子。
Maus=Eine Maus rannte unter den Schrank.|一只老鼠跑到柜子下面。
Ratte=Die Ratte versteckte sich hinter den Kisten.|老鼠躲在箱子后面。
Eichhörnchen=Ein Eichhörnchen vergrub eine Nuss unter dem Baum.|松鼠在树下埋了一颗坚果。
Fuchs=Der Fuchs schlich durch den Schnee.|狐狸悄悄穿过雪地。
Wolf=Der Wolf heult den Mond an.|狼对着月亮嚎叫。
Bär=Ein Bär fing Fische im Fluss.|一只熊在河里抓鱼。
Löwe=Der Löwe ruht im Schatten.|狮子在阴凉处休息。
Tiger=Der Tiger hat orangefarbenes Fell mit schwarzen Streifen.|老虎有橙色皮毛和黑色条纹。
Elefant=Der Elefant spritzt Wasser mit seinem Rüssel.|大象用鼻子喷水。
Affe=Der Affe klettert auf den hohen Baum.|猴子爬上高树。
Giraffe=Eine Giraffe hat einen sehr langen Hals.|长颈鹿有很长的脖子。
Zebra=Das Zebra läuft neben der Straße.|斑马在路边奔跑。
Hirsch=Ein Hirsch stand still auf der Lichtung.|一只鹿静静地站在林间空地。
Kamel=Ein Kamel kann durch die Wüste reisen.|骆驼能穿越沙漠。
Panda=Der Panda kaut Bambus.|熊猫嚼着竹子。
Pinguin=Ein Pinguin rutschte ins kalte Wasser.|一只企鹅滑进冷水里。
Wal=Der Wal ist das größte Tier im Meer.|鲸是海洋中最大的动物。
Hai=Der Hai schwimmt nahe am Riff.|鲨鱼在礁石附近游动。
Frosch=Der Frosch sprang in den Teich.|青蛙跳进池塘。
Schildkröte=Die Schildkröte kroch langsam über den Sand.|乌龟慢慢爬过沙滩。
Schlange=Die Schlange glitt ins Gras.|蛇滑进草丛。
Biene=Eine Biene fliegt von Blume zu Blume.|一只蜜蜂在花间飞。
Schmetterling=Ein Schmetterling landete auf ihrer Hand.|一只蝴蝶落在她手上。
Ameise=Eine Ameise trug einen Krümel zu ihrem Nest.|一只蚂蚁把面包屑搬回巢。
Spinne=Eine Spinne webte ein Netz in der Ecke.|一只蜘蛛在角落结网。
Adler=Der Adler kreist hoch über den Bergen.|鹰在群山高空盘旋。
Eule=Die Eule fliegt in der Nacht aus.|猫头鹰在夜里飞出来。
Papagei=Der Papagei kann Hallo sagen.|这只鹦鹉会说你好。
Familie=Meine Familie isst abends zusammen.|我们一家人一起吃晚饭。
Mutter=Meine Mutter ist Lehrerin.|我妈妈是教师。
Vater=Mein Vater arbeitet im Krankenhaus.|我父亲在医院工作。
Eltern=Die Eltern kümmern sich um ihre Kinder.|父母照顾他们的孩子。
Kind=Das Kind spielt mit Bauklötzen.|孩子正在玩积木。
Sohn=Ihr Sohn lernt schwimmen.|他们的儿子在学游泳。
Tochter=Meine Tochter zeichnet gern.|我女儿喜欢画画。
Bruder=Mein Bruder ist größer als ich.|我哥哥比我高。
Schwester=Meine Schwester wohnt in Shanghai.|我姐姐住在上海。
Geschwister=Er hat eine Schwester als Geschwister.|他有一个妹妹。
Ehemann=Ihr Ehemann kocht freitags das Abendessen.|她丈夫周五做晚饭。
Ehefrau=Seine Ehefrau ist Ärztin.|他的妻子是医生。
Partner=Sie stellte uns ihren Partner vor.|她把她的伴侣介绍给我们。
Großvater=Mein Großvater erzählt lustige Geschichten.|我爷爷讲有趣的故事。
Großmutter=Meine Großmutter strickt warme Pullover.|我奶奶织暖和的毛衣。
Großeltern=Meine Großeltern wohnen auf dem Land.|我的祖父母住在乡下。
Enkel=Der Enkel besucht seine Großmutter jede Woche.|孙子每周看望祖母。
Enkelin=Ihre Enkelin kommt gerade in die Schule.|她的孙女刚上小学。
Onkel=Mein Onkel fuhr uns zum Bahnhof.|我叔叔开车送我们去火车站。
Tante=Meine Tante backt leckere Kuchen.|我阿姨烤美味的蛋糕。
Neffe=Ihr Neffe spielt gern Fußball.|她的侄子喜欢踢足球。
Nichte=Meine Nichte hat mir ein Bild gemalt.|我侄女给我画了一幅画。
Cousin=Mein Cousin und ich gingen in dieselbe Schule.|我和表哥上过同一所学校。
Cousine=Meine Cousine besucht mich am Wochenende.|我表姐周末来看我。
Verwandte=Wir haben alle Verwandten eingeladen.|我们邀请所有亲戚。
Baby=Das Baby lächelt seine Mutter an.|婴儿对妈妈微笑。
Säugling=Der Säugling braucht viel Schlaf.|婴儿需要很多睡眠。
Kleinkind=Das Kleinkind machte ein paar unsichere Schritte.|学步幼儿摇晃着走了几步。
Teenager=Der Teenager liest gern Bücher.|这个青少年喜欢读书。
Erwachsene=Jeder Erwachsene braucht eine Fahrkarte.|每位成年人都需要买票。
Zwilling=Mein Zwillingsbruder wohnt nebenan.|我的双胞胎哥哥住在隔壁。
Stiefmutter=Seine Stiefmutter half ihm bei den Hausaufgaben.|他的继母帮他做作业。
Stiefvater=Dein Stiefvater hat mein Fahrrad repariert.|你的继父修好了我的自行车。
Stiefbruder=Mein Stiefbruder spielt Gitarre.|我的继兄弹吉他。
Stiefschwester=Ich teile mir mit meiner Stiefschwester ein Zimmer.|我和继妹同住一间房。
Schwiegermutter=Meine Schwiegermutter schenkte mir einen Schal.|我婆婆送了我一条围巾。
Schwiegervater=Mein Schwiegervater arbeitet bei einer Bank.|我岳父在银行工作。
Schwägerin=Meine Schwägerin hat heute Morgen angerufen.|我嫂子今早打来电话。
Schwager=Mein Schwager hat das Auto repariert.|我姐夫修好了汽车。
Einzelkind=Als Einzelkind spielte er oft allein.|作为独生子女，他常常独自玩耍。
Hochzeit=Die Hochzeit fand in einem kleinen Garten statt.|婚礼在一个小花园举行。
Ehe=Das Paar feiert dreißig Jahre Ehe.|这对夫妻庆祝结婚三十年。
Verkehrsmittel=Das Fahrrad ist ein gutes Verkehrsmittel in der Stadt.|自行车是城市里很好的交通工具。
Auto=Das Auto steht vor dem Haus.|汽车停在屋前。
Bus=Sie fährt mit dem Bus zur Arbeit.|她乘公共汽车上班。
Zug=Der Zug kam pünktlich an.|火车准时到达。
U-Bahn=Ich fahre mit der U-Bahn in die Stadt.|我乘地铁进城。
Straßenbahn=Die alte Straßenbahn fährt am Fluss entlang.|老有轨电车沿河行驶。
Taxi=Wir nehmen ein Taxi zum Flughafen.|我们乘出租车去机场。
Fahrrad=Er fährt mit dem Fahrrad zur Schule.|他骑自行车上学。
Motorrad=Das Motorrad steht neben dem Tor.|摩托车停在门边。
Lastwagen=Ein Lastwagen brachte Sand zur Baustelle.|一辆卡车把沙子运到工地。
Lieferwagen=Der Lieferwagen bringt frisches Gemüse.|厢式货车运送新鲜蔬菜。
LKW=Der LKW blockierte die schmale Straße.|这辆卡车堵住了窄路。
Schiff=Das Schiff verließ den Hafen bei Sonnenaufgang.|轮船在日出时离开港口。
Boot=Ein kleines Boot schwimmt auf dem See.|一只小船在湖上漂着。
Fähre=Wir sind mit der Fähre über den Fluss gefahren.|我们乘渡船过了河。
Flugzeug=Das Flugzeug flog über den Wolken.|飞机飞过云层。
Hubschrauber=Ein Hubschrauber landete auf dem Dach.|一架直升机降落在屋顶。
Flughafen=Wir kamen früh am Flughafen an.|我们很早就到了机场。
Bahnhof=Am Morgen ist der Bahnhof voller Menschen.|早晨火车站挤满了人。
Haltestelle=Warte an der Haltestelle auf mich.|在公交站等我。
Bahnsteig=Der Zug wartet auf Gleis zwei.|火车在二站台等候。
Fahrkarte=Ich habe eine Fahrkarte nach Berlin gekauft.|我买了一张去柏林的车票。
Fahrer=Der Fahrer hielt an der roten Ampel.|司机在红灯前停下。
Pilot=Der Pilot prüfte vor dem Start die Anzeigen.|飞行员起飞前检查了仪表。
Fahrgast=Jeder Fahrgast muss sich anschnallen.|每位乘客都必须系好安全带。
Straße=Die Straße schlängelt sich durch die Berge.|道路蜿蜒穿过群山。
Autobahn=Wir fuhren die Autobahn entlang an die Küste.|我们沿高速公路开车去海边。
Brücke=Die Brücke führt über den breiten Fluss.|这座桥横跨宽阔的河流。
Tunnel=Der Zug fuhr in einen langen Tunnel.|火车驶入一条长隧道。
Verkehr=Zur Hauptverkehrszeit ist der Verkehr langsam.|高峰时段交通很慢。
Ampel=Halte bitte an der Ampel.|请在红绿灯前停下。
Parkplatz=Am Sonntag ist der Parkplatz kostenlos.|周日停车场免费。
Garage=Er bewahrt seine Werkzeuge in der Garage auf.|他把工具放在车库里。
Kraftstoff=Dem Auto geht der Kraftstoff aus.|汽车快没燃料了。
Benzin=Der Benzinpreis ist wieder gestiegen.|汽油价格又上涨了。
Diesel=Dieser Lastwagen fährt mit Diesel.|这辆卡车用柴油。
Motor=Der Motor startete mit einem lauten Geräusch.|发动机发出很大的响声启动了。
Rad=Ein Rad vom Wagen ist kaputt.|推车的一个轮子坏了。
Sicherheitsgurt=Bitte anschnallen Sie sich mit dem Sicherheitsgurt.|请系好安全带。
Landkarte=Sie suchte auf der Landkarte nach dem Museum.|她在地图上寻找博物馆。
Reise=Die Reise mit dem Zug dauerte drei Stunden.|乘火车的旅程花了三个小时。
Fahrt=Die Fahrt zum Meer war sehr entspannt.|去海边的行程非常放松。
Zuhause=Nach der Arbeit ging ich nach Hause.|下班后我回家了。
Haus=Ihr Haus hat ein blaues Dach.|他们的房子有蓝色屋顶。
Zimmer=Das Zimmer ist hell und sauber.|房间明亮又干净。
Tür=Bitte schließen Sie die Tür hinter sich.|请随手关门。
Fenster=Sie öffnete das Fenster für frische Luft.|她打开窗户让新鲜空气进来。
Bett=Ich habe mein Bett heute Morgen gemacht.|我今天早上整理了床铺。
Stuhl=Am Schreibtisch steht ein Holzstuhl.|书桌旁有一把木椅。
Tisch=Wir stellten die Teller auf den Tisch.|我们把盘子放在桌上。
Schreibtisch=Seine Bücher liegen auf dem Schreibtisch.|他的书放在书桌上。
Lampe=Schalte die Lampe ein, damit wir lesen können.|打开灯，这样我们能看书。
Schlüssel=Ich habe den Schlüssel für mein Schließfach verloren.|我把储物柜钥匙丢了。
Telefon=Er erhielt einen Anruf von der Schule.|他接到学校打来的电话。
Handy=Mein Handy lädt auf dem Tisch.|我的手机正在桌上充电。
Computer=Ich mache meine Hausaufgaben am Computer.|我用电脑做作业。
Buch=Dieses Buch hat einen schönen Einband.|这本书封面很漂亮。
Stift=Darf ich mir deinen Stift leihen?|我能借你的笔吗？
Tasche=Ihre Tasche ist zu schwer zum Tragen.|她的包太重提不动。
Kleidung=Sie packte ihre Kleidung in den Koffer.|她把衣服装进了行李箱。
Hemd=Er bügelte sein Hemd vor der Besichtigung.|参观前他熨了衬衫。
Hose=Diese Hose trägt sich sehr bequem.|这条裤子穿着很舒服。
Schuhe=Meine neuen Schuhe sind vom Regen nass geworden.|我的新鞋被雨淋湿了。
Hut=Er setzte einen Hut auf, um sich vor der Sonne zu schützen.|他戴帽子防晒。
Uhr=Die Uhr an der Wand zeigt zehn Uhr.|墙上的钟显示十点。
Armbanduhr=Meine Armbanduhr geht zwei Minuten vor.|我的手表快了两分钟。
Morgen=Am Morgen gehe ich oft spazieren.|我常常在早晨散步。
Vormittag=Am Vormittag haben wir eine Besprechung.|上午我们有一个会议。
Mittag=Zu Mittag essen wir in der Kantine.|中午我们在食堂吃饭。
Nachmittag=Am Nachmittag gehe ich in die Bibliothek.|下午我去图书馆。
Mittagessen=Das Mittagessen ist um halb eins fertig.|午饭十二点半做好。
Abend=Die Familie sitzt am Abend zusammen.|一家人傍晚坐在一起。
Nacht=Die Stadt ist in der Nacht still.|城市在夜晚很安静。
Tag=Es war ein heller und warmer Tag.|那是明亮温暖的一天。
Woche=Nächste Woche besuche ich dich.|我下周去看你。
Monat=Dieser Monat hat dreißig Tage.|这个月有三十天。
Jahr=Sie wohnt seit einem Jahr hier.|她在这里住了一年了。
heute=Heute ist schönes Wetter zum Picknick.|今天天气适合野餐。
übermorgen=Übermorgen fahren wir in den Urlaub.|后天我们去度假。
gestern=Wir haben gestern einen Film gesehen.|我们昨天看了一部电影。
Arbeit=Meine Arbeit in der Bibliothek gefällt mir.|我喜欢在图书馆的工作。
Schule=Die Kinder gehen gemeinsam zur Schule.|孩子们一起去学校。
Geschäft=Ich kaufe das Brot im Geschäft an der Ecke.|我在拐角的商店买面包。
Geld=Sie spart Geld für ein Fahrrad.|她攒钱买自行车。
Wasser=Trink bitte ausreichend Wasser.|请多喝水。
Toilette=Die Toilette befindet sich am Ende des Gangs.|厕所在走廊尽头。
Küche=In der Küche riecht es nach frischem Brot.|厨房飘着新鲜面包的香味。
""".trimIndent().lineSequence().filter { it.isNotBlank() }.associate { line ->
    val (term, rest) = line.split('=', limit = 2)
    val (sentence, translation) = rest.split('|', limit = 2)
    term to (sentence to translation)
}

private fun germanEntries(category: WordCategory, rows: String): List<WordEntry> =
    rows.trimIndent().lineSequence().filter { it.isNotBlank() }.map { row ->
        val (term, meaning, pronunciation) = row.trim().split('|')
        val (sentence, translation) = germanExampleRows[term]
            ?: error("Missing example for German term: $term")
        WordEntry(
            term = term,
            meaning = meaning,
            category = category,
            pronunciation = pronunciation,
            romanization = pronunciation,
            example = sentence,
            exampleTranslation = translation,
        )
    }.toList()
