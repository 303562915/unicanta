package io.github.samolego.canta.data.learning

/** 300 个基础英语词：每行是词条 | 中文释义 | IPA。 */
internal val englishWords: List<WordEntry> by lazy { buildList {
    addAll(englishEntries(WordCategory.NUMBERS, """
        zero|零|/ˈzɪroʊ/
        one|一|/wʌn/
        two|二|/tuː/
        three|三|/θriː/
        four|四|/fɔːr/
        five|五|/faɪv/
        six|六|/sɪks/
        seven|七|/ˈsevən/
        eight|八|/eɪt/
        nine|九|/naɪn/
        ten|十|/ten/
        eleven|十一|/ɪˈlevən/
        twelve|十二|/twɛlv/
        thirteen|十三|/ˌθɜːrˈtiːn/
        fourteen|十四|/ˌfɔːrˈtiːn/
        fifteen|十五|/ˌfɪfˈtiːn/
        sixteen|十六|/ˌsɪksˈtiːn/
        seventeen|十七|/ˌsevənˈtiːn/
        eighteen|十八|/ˌeɪˈtiːn/
        nineteen|十九|/ˌnaɪnˈtiːn/
        twenty|二十|/ˈtwenti/
        thirty|三十|/ˈθɜːrti/
        forty|四十|/ˈfɔːrti/
        fifty|五十|/ˈfɪfti/
        sixty|六十|/ˈsɪksti/
        seventy|七十|/ˈsevənti/
        eighty|八十|/ˈeɪti/
        ninety|九十|/ˈnaɪnti/
        hundred|百|/ˈhʌndrəd/
        thousand|千|/ˈθaʊzənd/
        million|百万|/ˈmɪljən/
        billion|十亿|/ˈbɪljən/
        first|第一|/fɜːrst/
        second|第二|/ˈsekənd/
        third|第三|/θɜːrd/
        fourth|第四|/fɔːrθ/
        fifth|第五|/fɪfθ/
        sixth|第六|/sɪksθ/
        seventh|第七|/ˈsevənθ/
        eighth|第八|/eɪtθ/
        ninth|第九|/naɪnθ/
        tenth|第十|/tenθ/
        dozen|一打（十二个）|/ˈdʌzən/
    """))
    addAll(englishEntries(WordCategory.COLORS, """
        red|红色|/red/
        orange|橙色|/ˈɔːrɪndʒ/
        yellow|黄色|/ˈjeloʊ/
        green|绿色|/ɡriːn/
        blue|蓝色|/bluː/
        purple|紫色|/ˈpɜːrpəl/
        pink|粉色|/pɪŋk/
        black|黑色|/blæk/
        white|白色|/waɪt/
        gray|灰色|/ɡreɪ/
        brown|棕色|/braʊn/
        gold|金色|/ɡoʊld/
        silver|银色|/ˈsɪlvər/
        beige|米色|/beɪʒ/
        cream|奶油色|/kriːm/
        navy|海军蓝|/ˈneɪvi/
        turquoise|绿松石色|/ˈtɜːrkwɔɪz/
        teal|蓝绿色|/tiːl/
        cyan|青色|/ˈsaɪən/
        magenta|品红色|/məˈdʒentə/
        violet|紫罗兰色|/ˈvaɪələt/
        indigo|靛蓝色|/ˈɪndɪɡoʊ/
        lavender|薰衣草紫|/ˈlævəndər/
        lilac|丁香紫|/ˈlaɪlək/
        maroon|栗色|/məˈruːn/
        burgundy|勃艮第红|/ˈbɜːrɡəndi/
        scarlet|猩红色|/ˈskɑːrlət/
        crimson|深红色|/ˈkrɪmzən/
        coral|珊瑚色|/ˈkɔːrəl/
        peach|桃色|/piːtʃ/
        apricot|杏色|/ˈæprɪkɑːt/
        amber|琥珀色|/ˈæmbər/
        mustard|芥末黄|/ˈmʌstərd/
        olive|橄榄绿|/ˈɑːlɪv/
        lime|青柠绿|/laɪm/
        mint|薄荷绿|/mɪnt/
        emerald|祖母绿|/ˈemərəld/
        jade|玉色|/dʒeɪd/
        aqua|水蓝色|/ˈɑːkwə/
        sky blue|天蓝色|/ˈskaɪ bluː/
        royal blue|宝蓝色|/ˌrɔɪəl ˈbluː/
        baby blue|浅婴儿蓝|/ˌbeɪbi ˈbluː/
        dark green|深绿色|/ˌdɑːrk ˈɡriːn/
    """))
    addAll(englishEntries(WordCategory.FOOD, """
        rice|米饭；大米|/raɪs/
        bread|面包|/bred/
        noodle|面条|/ˈnuːdəl/
        pasta|意大利面|/ˈpɑːstə/
        flour|面粉|/ˈflaʊər/
        cereal|谷物；麦片|/ˈsɪriəl/
        oatmeal|燕麦粥；燕麦片|/ˈoʊtmil/
        sandwich|三明治|/ˈsændwɪtʃ/
        soup|汤|/suːp/
        salad|沙拉|/ˈsæləd/
        meat|肉|/miːt/
        beef|牛肉|/biːf/
        pork|猪肉|/pɔːrk/
        turkey|火鸡；火鸡肉|/ˈtɜːrki/
        fish|鱼；鱼肉|/fɪʃ/
        egg|蛋|/eɡ/
        cheese|奶酪|/tʃiːz/
        milk|牛奶|/mɪlk/
        yogurt|酸奶|/ˈjoʊɡərt/
        butter|黄油|/ˈbʌtər/
        oil|油|/ɔɪl/
        salt|盐|/sɔːlt/
        sugar|糖|/ˈʃʊɡər/
        pepper|胡椒|/ˈpepər/
        tomato|番茄|/təˈmeɪtoʊ/
        potato|土豆|/pəˈteɪtoʊ/
        onion|洋葱|/ˈʌnjən/
        garlic|大蒜|/ˈɡɑːrlɪk/
        carrot|胡萝卜|/ˈkærət/
        cabbage|卷心菜|/ˈkæbɪdʒ/
        zucchini|西葫芦|/zuːˈkiːni/
        lettuce|生菜|/ˈletɪs/
        cucumber|黄瓜|/ˈkjuːkʌmbər/
        bean|豆；菜豆|/biːn/
        pea|豌豆|/piː/
        corn|玉米|/kɔːrn/
        apple|苹果|/ˈæpəl/
        banana|香蕉|/bəˈnænə/
        grape|葡萄|/ɡreɪp/
        strawberry|草莓|/ˈstrɔːberi/
        lemon|柠檬|/ˈlemən/
        watermelon|西瓜|/ˈwɔːtərmelən/
        tea|茶|/tiː/
    """))
    addAll(englishEntries(WordCategory.ANIMALS, """
        dog|狗|/dɔːɡ/
        cat|猫|/kæt/
        bird|鸟|/bɜːrd/
        horse|马|/hɔːrs/
        donkey|驴|/ˈdɑːŋki/
        cow|牛|/kaʊ/
        pig|猪|/pɪɡ/
        sheep|绵羊|/ʃiːp/
        goat|山羊|/ɡoʊt/
        chicken|鸡|/ˈtʃɪkɪn/
        duck|鸭|/dʌk/
        goose|鹅|/ɡuːs/
        rabbit|兔子|/ˈræbɪt/
        mouse|老鼠|/maʊs/
        rat|大鼠；耗子|/ræt/
        squirrel|松鼠|/ˈskwɜːrəl/
        fox|狐狸|/fɑːks/
        wolf|狼|/wʊlf/
        bear|熊|/ber/
        lion|狮子|/ˈlaɪən/
        tiger|老虎|/ˈtaɪɡər/
        elephant|大象|/ˈelɪfənt/
        monkey|猴子|/ˈmʌŋki/
        giraffe|长颈鹿|/dʒəˈræf/
        zebra|斑马|/ˈziːbrə/
        deer|鹿|/dɪr/
        camel|骆驼|/ˈkæməl/
        panda|熊猫|/ˈpændə/
        penguin|企鹅|/ˈpeŋɡwɪn/
        dolphin|海豚|/ˈdɑːlfɪn/
        whale|鲸|/weɪl/
        shark|鲨鱼|/ʃɑːrk/
        frog|青蛙|/frɑːɡ/
        turtle|龟|/ˈtɜːrtəl/
        snake|蛇|/sneɪk/
        lizard|蜥蜴|/ˈlɪzərd/
        bee|蜜蜂|/biː/
        butterfly|蝴蝶|/ˈbʌtərflaɪ/
        ant|蚂蚁|/ænt/
        spider|蜘蛛|/ˈspaɪdər/
        eagle|鹰|/ˈiːɡəl/
        owl|猫头鹰|/aʊl/
        parrot|鹦鹉|/ˈpærət/
    """))
    addAll(englishEntries(WordCategory.FAMILY, """
        family|家庭；家人|/ˈfæməli/
        mother|母亲|/ˈmʌðər/
        father|父亲|/ˈfɑːðər/
        parent|父亲或母亲；家长|/ˈperənt/
        child|孩子|/tʃaɪld/
        son|儿子|/sʌn/
        daughter|女儿|/ˈdɔːtər/
        brother|兄弟|/ˈbrʌðər/
        sister|姐妹|/ˈsɪstər/
        sibling|兄弟姐妹|/ˈsɪblɪŋ/
        husband|丈夫|/ˈhʌzbənd/
        wife|妻子|/waɪf/
        partner|伴侣|/ˈpɑːrtnər/
        grandfather|祖父；外祖父|/ˈɡrænfɑːðər/
        grandmother|祖母；外祖母|/ˈɡrænmʌðər/
        grandparent|祖父母；外祖父母|/ˈɡrænperənt/
        grandson|孙子；外孙|/ˈɡrænsʌn/
        granddaughter|孙女；外孙女|/ˈɡrændɔːtər/
        uncle|叔叔；舅舅等|/ˈʌŋkəl/
        aunt|姑妈；姨妈等|/ænt/
        nephew|侄子；外甥|/ˈnefjuː/
        niece|侄女；外甥女|/niːs/
        cousin|堂/表兄弟姐妹|/ˈkʌzən/
        relative|亲戚|/ˈrelətɪv/
        baby|婴儿|/ˈbeɪbi/
        infant|婴儿|/ˈɪnfənt/
        toddler|学步幼儿|/ˈtɑːdlər/
        teenager|青少年|/ˈtiːneɪdʒər/
        adult|成年人|/əˈdʌlt/
        twin|双胞胎之一|/twɪn/
        stepmother|继母|/ˈstepmʌðər/
        stepfather|继父|/ˈstepfɑːðər/
        stepson|继子|/ˈstepsʌn/
        stepdaughter|继女|/ˈstepdɔːtər/
        stepbrother|继兄弟|/ˈstepbrʌðər/
        stepsister|继姐妹|/ˈstepsɪstər/
        mother-in-law|婆婆；岳母|/ˈmʌðər ɪn lɔː/
        father-in-law|公公；岳父|/ˈfɑːðər ɪn lɔː/
        sister-in-law|嫂子；弟媳；姑/姨/小姨子|/ˈsɪstər ɪn lɔː/
        brother-in-law|姐夫；妹夫；叔/舅/小舅子|/ˈbrʌðər ɪn lɔː/
        only child|独生子女|/ˌoʊnli ˈtʃaɪld/
        wedding|婚礼|/ˈwedɪŋ/
        marriage|婚姻|/ˈmærɪdʒ/
    """))
    addAll(englishEntries(WordCategory.TRANSPORT, """
        car|汽车|/kɑːr/
        bus|公共汽车|/bʌs/
        train|火车|/treɪn/
        subway|地铁|/ˈsʌbweɪ/
        tram|有轨电车|/træm/
        taxi|出租车|/ˈtæksi/
        bicycle|自行车|/ˈbaɪsɪkəl/
        motorcycle|摩托车|/ˈmoʊtərsaɪkəl/
        scooter|踏板车；滑板车|/ˈskuːtər/
        truck|卡车|/trʌk/
        van|厢式货车|/væn/
        lorry|卡车（英）|/ˈlɔːri/
        ship|船；轮船|/ʃɪp/
        boat|小船|/boʊt/
        ferry|渡船|/ˈferi/
        airplane|飞机|/ˈerpleɪn/
        helicopter|直升机|/ˈhelɪkɑːptər/
        airport|机场|/ˈerpɔːrt/
        station|车站|/ˈsteɪʃən/
        bus stop|公交车站|/ˈbʌs stɑːp/
        platform|站台|/ˈplætfɔːrm/
        ticket|车票；票|/ˈtɪkɪt/
        driver|司机|/ˈdraɪvər/
        pilot|飞行员|/ˈpaɪlət/
        passenger|乘客|/ˈpæsɪndʒər/
        road|道路|/roʊd/
        street|街道|/striːt/
        highway|公路；高速公路|/ˈhaɪweɪ/
        bridge|桥|/brɪdʒ/
        tunnel|隧道|/ˈtʌnəl/
        traffic|交通；车流|/ˈtræfɪk/
        traffic light|交通信号灯|/ˈtræfɪk laɪt/
        parking|停车；停车处|/ˈpɑːrkɪŋ/
        garage|车库|/ɡəˈrɑːʒ/
        fuel|燃料|/ˈfjuːəl/
        gasoline|汽油|/ˈɡæsəliːn/
        diesel|柴油|/ˈdiːzəl/
        engine|发动机|/ˈendʒɪn/
        wheel|车轮|/wiːl/
        seat belt|安全带|/ˈsiːt belt/
        map|地图|/mæp/
        journey|旅程|/ˈdʒɜːrni/
        trip|旅行；出行|/trɪp/
    """))
    addAll(englishEntries(WordCategory.DAILY_LIFE, """
        home|家|/hoʊm/
        house|房子|/haʊs/
        room|房间|/ruːm/
        door|门|/dɔːr/
        window|窗户|/ˈwɪndoʊ/
        bed|床|/bed/
        chair|椅子|/tʃer/
        table|桌子|/ˈteɪbəl/
        desk|书桌|/desk/
        lamp|灯|/læmp/
        key|钥匙|/kiː/
        phone|电话；手机|/foʊn/
        computer|电脑|/kəmˈpjuːtər/
        book|书|/bʊk/
        pen|笔|/pen/
        bag|包|/bæɡ/
        clothes|衣服|/kloʊðz/
        shirt|衬衫|/ʃɜːrt/
        pants|裤子|/pænts/
        shoes|鞋|/ʃuːz/
        hat|帽子|/hæt/
        clock|钟|/klɑːk/
        watch|手表|/wɑːtʃ/
        morning|早晨|/ˈmɔːrnɪŋ/
        afternoon|下午|/ˌæftərˈnuːn/
        evening|傍晚；晚上|/ˈiːvnɪŋ/
        night|夜晚|/naɪt/
        day|一天；白天|/deɪ/
        week|星期；周|/wiːk/
        month|月|/mʌnθ/
        year|年|/jɪr/
        today|今天|/təˈdeɪ/
        tomorrow|明天|/təˈmɑːroʊ/
        yesterday|昨天|/ˈjestərdeɪ/
        work|工作|/wɜːrk/
        school|学校|/skuːl/
        shop|商店|/ʃɑːp/
        money|钱|/ˈmʌni/
        water|水|/ˈwɔːtər/
        shower|淋浴|/ˈʃaʊər/
        toilet|厕所|/ˈtɔɪlət/
        kitchen|厨房|/ˈkɪtʃən/
    """))
}
}

private val englishExampleRows: Map<String, Pair<String, String>> = """
zero=The temperature fell to zero last night.|昨晚气温降到了零度。
one=She has one younger brother.|她有一个弟弟。
two=Two birds sat on the fence.|两只鸟停在篱笆上。
three=We waited three days for the parcel.|我们等了这个包裹三天。
four=The table has four legs.|这张桌子有四条腿。
five=Five students arrived early.|五名学生提前到了。
six=My alarm rings at six every morning.|我的闹钟每天早上六点响。
seven=There are seven days in a week.|一周有七天。
eight=The shop opens at eight o'clock.|商店八点开门。
nine=A cat has nine lives.|猫有九条命。
ten=Please count to ten slowly.|请慢慢数到十。
eleven=The football team has eleven players.|这支足球队有十一名球员。
twelve=A year has twelve months.|一年有十二个月。
thirteen=My cousin is thirteen years old.|我的表弟十三岁。
fourteen=There are fourteen chairs in the room.|房间里有十四把椅子。
fifteen=The meeting starts at fifteen past two.|会议在两点十五分开始。
sixteen=She bought sixteen apples.|她买了十六个苹果。
seventeen=He was seventeen when he moved away.|他搬走时十七岁。
eighteen=Only eighteen people came to the party.|只有十八个人来参加聚会。
nineteen=The train leaves at nineteen minutes past noon.|火车在中午十二点十九分出发。
twenty=The child can count to twenty.|这个孩子能数到二十。
thirty=Thirty minutes make half an hour.|三十分钟是半小时。
forty=My father is forty years old.|我父亲四十岁。
fifty=She paid fifty dollars for the coat.|她花五十美元买了这件外套。
sixty=An hour has sixty minutes.|一小时有六十分钟。
seventy=My grandmother is seventy this year.|我奶奶今年七十岁。
eighty=Eighty people attended the concert.|八十人参加了音乐会。
ninety=The runner finished in ninety seconds.|那名跑者用了九十秒完成。
hundred=A hundred years is a century.|一百年是一个世纪。
thousand=The library holds five thousand books.|图书馆藏有五千本书。
million=A million is a very large number.|一百万是一个很大的数。
billion=The company spends a billion dollars each year.|公司每年花费十亿美元。
first=This is my first visit to Beijing.|这是我第一次来北京。
second=He finished second in the race.|他在比赛中得了第二名。
third=She lives on the third floor.|她住在三楼。
fourth=We moved house in the fourth month of the year.|我们在这一年的第四个月搬了家。
fifth=The fifth chapter is the most interesting.|第五章最有趣。
sixth=Her office is on the sixth floor.|她的办公室在六楼。
seventh=The seventh day of the week is Sunday.|一周的第七天是星期日。
eighth=He was the eighth person to arrive.|他是第八个到的人。
ninth=The ninth letter of the alphabet is I.|字母表第九个字母是I。
tenth=This is the tenth time I have called you.|这是我第十次给你打电话。
dozen=I bought a dozen eggs at the market.|我在市场买了一打鸡蛋。
red=The red dress looks lovely on her.|她穿这条红裙子很好看。
orange=The leaves turn orange in autumn.|秋天叶子变成橙色。
yellow=The sunflowers are bright yellow.|向日葵是鲜黄色的。
green=The hills look green after the rain.|雨后山丘一片翠绿。
blue=The sky is blue today.|今天天空是蓝色的。
purple=She painted the wall purple.|她把墙漆成了紫色。
pink=The little girl chose a pink balloon.|小女孩选了一个粉色气球。
black=He wore a black coat to work.|他穿着黑色外套去上班。
white=Snow covered the roof in white.|白雪覆盖了屋顶。
gray=Dark gray clouds gathered overhead.|深灰色的云聚集在头顶。
brown=The dog has soft brown fur.|这只狗有柔软的棕色毛发。
gold=The crown is made of gold.|王冠是金子做的。
silver=The spoon is made of silver.|这把勺子是银制的。
beige=She decorated the room in beige.|她用米色装饰房间。
cream=The cream curtains match the sofa.|奶油色的窗帘和沙发很配。
navy=He wore a navy sweater.|他穿了一件海军蓝毛衣。
turquoise=The sea near the island is turquoise.|岛屿附近的海水是绿松石色的。
teal=Her scarf is a soft teal color.|她的围巾是柔和的蓝绿色。
cyan=A cyan light glowed at the door.|门口亮着青色的灯。
magenta=The sign has magenta letters.|标牌上是品红色的字。
violet=The flower has violet petals.|这朵花有紫罗兰色的花瓣。
indigo=The night sky turned deep indigo.|夜空变成了深靛蓝色。
lavender=She planted lavender flowers in the garden.|她在花园里种了薰衣草色的花。
lilac=The walls are pale lilac.|墙壁是淡丁香紫色的。
maroon=He wore maroon shoes to the ceremony.|他穿栗色鞋参加仪式。
burgundy=The wine has a burgundy color.|这葡萄酒呈勃艮第红色。
scarlet=Scarlet leaves fell from the tree.|猩红的叶子从树上落下。
crimson=The sunset glowed a rich crimson.|落日发出浓郁的深红色光芒。
coral=The seashells are coral pink.|贝壳是珊瑚色的。
peach=She painted her bedroom walls peach.|她把卧室墙刷成了桃色。
apricot=The curtains are a warm apricot shade.|窗帘是温暖的杏色。
amber=The streetlight glowed amber.|路灯发出琥珀色的光。
mustard=He wore a mustard jacket.|他穿着一件芥末黄色夹克。
olive=The coat is an olive green color.|这件外套是橄榄绿色。
lime=The new leaves are bright lime green.|新叶是鲜亮的青柠绿色。
mint=She chose a mint-colored dress.|她选了一条薄荷绿色的裙子。
emerald=The ring has an emerald stone.|戒指上镶着祖母绿宝石。
jade=The bracelet is made of green jade.|手镯由绿色玉石制成。
aqua=The swimming pool has clear aqua water.|游泳池的水是清澈的水蓝色。
sky blue=The bedroom walls are sky blue.|卧室墙壁是天蓝色。
royal blue=He bought a royal blue tie.|他买了一条宝蓝色领带。
baby blue=The baby blanket is soft baby blue.|婴儿毯是柔和的浅蓝色。
dark green=The forest looks dark green in winter.|冬天的森林呈深绿色。
rice=We usually eat rice with dinner.|我们通常晚餐吃米饭。
bread=She baked fresh bread this morning.|她今天早上烤了新鲜面包。
noodle=I added a noodle to my soup.|我在汤里加了一根面条。
pasta=He cooked pasta for lunch.|他午餐做了意大利面。
flour=Add two cups of flour to the bowl.|往碗里加两杯面粉。
cereal=He eats cereal with milk for breakfast.|他早餐吃麦片配牛奶。
oatmeal=Warm oatmeal is comforting on a cold day.|寒冷的日子里热燕麦粥很暖胃。
sandwich=I made a cheese sandwich for lunch.|我午餐做了一个奶酪三明治。
soup=The soup is still too hot to drink.|这汤还太烫，不能喝。
salad=She prepared a fresh green salad.|她准备了一份新鲜蔬菜沙拉。
meat=The meat needs more time to cook.|肉需要再多煮一会儿。
beef=This beef is tender and delicious.|这块牛肉又嫩又好吃。
pork=The pork is softened with spices.|猪肉用香料炖得很软。
fish=We had fish for dinner last night.|我们昨晚晚餐吃了鱼。
turkey=We ate turkey at the family dinner.|我们在家庭晚餐吃了火鸡。
egg=She boiled an egg for breakfast.|她早餐煮了一个鸡蛋。
cheese=He grated cheese over the pasta.|他在意大利面上撒了奶酪。
milk=The child drinks milk every night.|这孩子每晚喝牛奶。
yogurt=I like yogurt with berries.|我喜欢酸奶配浆果。
butter=Spread some butter on the bread.|在面包上涂些黄油。
oil=Heat the oil before adding the vegetables.|先热油再加入蔬菜。
salt=Add a little salt to the soup.|往汤里加一点盐。
sugar=She takes sugar in her tea.|她喝茶时加糖。
pepper=Grind some pepper over the salad.|在沙拉上磨些胡椒。
tomato=Slice the tomato for the sandwich.|把番茄切片做三明治。
potato=He peeled a potato for dinner.|他晚餐削了一个土豆。
onion=The onion made her eyes water.|洋葱熏得她眼睛流泪。
garlic=The garlic gives the dish a strong flavor.|大蒜给这道菜增添了浓烈的味道。
carrot=The rabbit ate a carrot.|兔子吃了一根胡萝卜。
cabbage=She chopped cabbage for the soup.|她切了卷心菜做汤。
zucchini=We grilled zucchini with olive oil.|我们用橄榄油烤了西葫芦。
lettuce=Rinse the lettuce before making the salad.|做沙拉前把生菜冲洗干净。
cucumber=The cucumber is cool and crisp.|这根黄瓜清凉爽脆。
bean=Each bean is round and smooth.|每颗豆子都又圆又滑。
pea=The pea rolled off the plate.|那颗豌豆从盘子上滚了下来。
corn=The corn is sweet in summer.|夏天的玉米很甜。
apple=She ate a red apple after lunch.|她午饭后吃了一个红苹果。
banana=The banana is ripe and sweet.|这根香蕉熟了，很甜。
grape=He picked a grape from the bunch.|他从串上摘了一颗葡萄。
strawberry=The strawberry tasted sweet and juicy.|这颗草莓吃起来又甜又多汁。
lemon=Add lemon juice to the fish.|往鱼里加点柠檬汁。
watermelon=We shared a slice of watermelon.|我们分享了一块西瓜。
tea=He drinks tea in the afternoon.|他下午喝茶。
dog=The dog waits by the door for me.|狗在门口等我。
cat=The cat is sleeping on the sofa.|猫正在沙发上睡觉。
bird=A bird is singing in the tree.|一只鸟在树上唱歌。
horse=The horse ran across the field.|马跑过了田野。
donkey=The donkey carried a heavy load.|驴驮着沉重的货物。
cow=The cow gives us milk.|奶牛给我们提供牛奶。
pig=The pig is rolling in the mud.|猪在泥里打滚。
sheep=The shepherd watches his sheep.|牧羊人照看他的羊群。
goat=The goat climbed the rocky hill.|山羊爬上了岩石山丘。
chicken=The chicken laid an egg this morning.|母鸡今天早上下了一个蛋。
duck=The duck swam across the pond.|鸭子游过了池塘。
goose=A goose honked loudly at the lake.|一只鹅在湖边大声叫。
rabbit=The rabbit nibbled a leaf.|兔子啃着一片叶子。
mouse=A mouse ran under the cupboard.|一只老鼠跑到了柜子下面。
rat=The rat hid behind the boxes.|老鼠躲在箱子后面。
squirrel=A squirrel buried a nut under the tree.|松鼠在树下埋了一颗坚果。
fox=The fox moved quietly through the snow.|狐狸悄悄穿过雪地。
wolf=The wolf howled at the moon.|狼对着月亮嚎叫。
bear=A bear caught fish in the river.|一只熊在河里抓鱼。
lion=The lion rested in the shade.|狮子在阴凉处休息。
tiger=The tiger has orange fur with black stripes.|老虎有橙色皮毛和黑色条纹。
elephant=An elephant sprayed water with its trunk.|大象用象鼻喷水。
monkey=The monkey climbed the tall tree.|猴子爬上了高树。
giraffe=A giraffe has a very long neck.|长颈鹿有很长的脖子。
zebra=The zebra ran beside the road.|斑马在路边奔跑。
deer=A deer stood quietly in the clearing.|一只鹿静静地站在林间空地。
camel=A camel can travel across the desert.|骆驼能穿越沙漠。
panda=The panda chewed bamboo.|熊猫嚼着竹子。
penguin=A penguin slid into the icy water.|一只企鹅滑进了冰水。
dolphin=The dolphin jumped out of the sea.|海豚跃出海面。
whale=A whale is the largest animal in the ocean.|鲸是海洋中最大的动物。
shark=The shark swam near the reef.|鲨鱼在礁石附近游动。
frog=The frog jumped into the pond.|青蛙跳进了池塘。
turtle=The turtle moved slowly across the sand.|乌龟慢慢爬过沙滩。
snake=The snake slid into the grass.|蛇滑进了草丛。
lizard=The lizard warmed itself on a rock.|蜥蜴在岩石上晒太阳。
bee=A bee flew from flower to flower.|一只蜜蜂在花间飞来飞去。
butterfly=A butterfly landed on her hand.|一只蝴蝶落在她手上。
ant=An ant carried a crumb to its nest.|一只蚂蚁把面包屑搬回巢里。
spider=A spider spun a web in the corner.|一只蜘蛛在角落结网。
eagle=The eagle soared high above the mountains.|鹰在群山高空翱翔。
owl=The owl flew out at night.|猫头鹰在夜间飞了出来。
parrot=The parrot can say hello.|这只鹦鹉会说你好。
family=Her family eats dinner together.|她一家人一起吃晚饭。
mother=My mother is a teacher.|我妈妈是一名教师。
father=His father works at a hospital.|他父亲在医院工作。
parent=Every parent wants the best for a child.|每位家长都希望给孩子最好的。
child=The child is playing with blocks.|孩子正在玩积木。
son=Their son is learning to swim.|他们的儿子在学游泳。
daughter=My daughter likes to draw.|我女儿喜欢画画。
brother=My brother is taller than me.|我哥哥比我高。
sister=Her sister lives in Shanghai.|她姐姐住在上海。
sibling=He has one sibling, a younger sister.|他有一个妹妹。
husband=Her husband cooks dinner on Fridays.|她丈夫周五做晚饭。
wife=His wife is a doctor.|他的妻子是一名医生。
partner=She introduced her partner to us.|她把伴侣介绍给我们。
grandfather=My grandfather tells funny stories.|我爷爷讲有趣的故事。
grandmother=Grandmother knits warm sweaters.|奶奶织温暖的毛衣。
grandparent=My grandparents live in the countryside.|我的祖父母住在乡下。
grandson=Her grandson visits her every week.|她的孙子每周都来看她。
granddaughter=Their granddaughter just started school.|他们的孙女刚上学。
uncle=My uncle drove us to the station.|我叔叔开车送我们去车站。
aunt=My aunt makes delicious cakes.|我阿姨做的蛋糕很好吃。
nephew=Her nephew likes football.|她的侄子喜欢足球。
niece=My niece drew a picture for me.|我侄女给我画了一幅画。
cousin=My cousin and I went to the same school.|我和表哥上过同一所学校。
relative=We invited every relative to the party.|我们邀请了所有亲戚参加聚会。
baby=The baby smiled at her mother.|婴儿对妈妈笑了。
infant=The infant needs a lot of sleep.|婴儿需要很多睡眠。
toddler=The toddler took a few unsteady steps.|学步的孩子蹒跚地走了几步。
teenager=The teenager spends hours reading.|这个青少年花好几个小时读书。
adult=Every adult must pay for a ticket.|每个成年人都必须买票。
twin=Her twin brother lives next door.|她的双胞胎哥哥住在隔壁。
stepmother=His stepmother helped him with his homework.|他的继母帮他做作业。
stepfather=Her stepfather fixed her bicycle.|她的继父修好了她的自行车。
stepson=She treated her stepson with kindness.|她善待自己的继子。
stepdaughter=His stepdaughter is studying medicine.|他的继女正在学医。
stepbrother=Her stepbrother plays the guitar.|她的继兄会弹吉他。
stepsister=My stepsister and I share a room.|我和继妹共用一个房间。
mother-in-law=My mother-in-law gave me a scarf.|我婆婆送了我一条围巾。
father-in-law=His father-in-law works in a bank.|他的岳父在银行工作。
sister-in-law=My sister-in-law called this morning.|我嫂子今早打来电话。
brother-in-law=Her brother-in-law repaired the car.|她的姐夫修好了汽车。
only child=As an only child, he often played alone.|作为独生子女，他常常一个人玩。
wedding=Their wedding was held in a small garden.|他们的婚礼在一个小花园里举行。
marriage=They celebrated thirty years of marriage.|他们庆祝结婚三十周年。
car=The car is parked outside the house.|汽车停在房子外面。
bus=She takes the bus to work.|她乘公交车上班。
train=The train arrived on time.|火车准时到达。
subway=I use the subway to get downtown.|我乘地铁去市中心。
tram=The old tram runs along the river.|老有轨电车沿河行驶。
taxi=We took a taxi to the airport.|我们乘出租车去机场。
bicycle=He rides his bicycle to school.|他骑自行车上学。
motorcycle=The motorcycle is parked by the gate.|摩托车停在门边。
scooter=She rode a scooter through the park.|她骑着滑板车穿过公园。
truck=A truck delivered sand to the site.|一辆卡车把沙子运到工地。
van=The van carries fresh vegetables.|这辆厢式货车运送新鲜蔬菜。
lorry=A lorry blocked the narrow road.|一辆卡车堵住了窄路。
ship=The ship left the harbor at dawn.|这艘船在黎明时离开港口。
boat=A small boat floated on the lake.|一只小船漂浮在湖上。
ferry=We crossed the river by ferry.|我们乘渡船过河。
airplane=The airplane flew above the clouds.|飞机飞过云层。
helicopter=A helicopter landed on the roof.|一架直升机降落在屋顶。
airport=We arrived at the airport early.|我们很早就到了机场。
station=The station is crowded in the morning.|早上车站很拥挤。
bus stop=Wait for me at the bus stop.|在公交车站等我。
platform=The train is waiting at platform two.|火车在二站台等候。
ticket=I bought a return ticket.|我买了一张往返票。
driver=The driver stopped at the red light.|司机在红灯前停下。
pilot=The pilot checked the controls before takeoff.|飞行员起飞前检查了控制装置。
passenger=Each passenger must fasten a seat belt.|每位乘客都必须系好安全带。
road=The road winds through the hills.|道路蜿蜒穿过山丘。
street=This street is full of small shops.|这条街满是小店。
highway=We drove along the highway.|我们沿着高速公路行驶。
bridge=The bridge crosses the wide river.|这座桥横跨宽阔的河流。
tunnel=The train entered a long tunnel.|火车驶入一条长隧道。
traffic=The traffic is slow during rush hour.|高峰时段交通很慢。
traffic light=Stop at the traffic light.|在交通信号灯处停车。
parking=Parking is free on Sundays.|周日停车免费。
garage=He keeps his tools in the garage.|他把工具放在车库里。
fuel=The car is running out of fuel.|汽车快没燃料了。
gasoline=The price of gasoline rose again.|汽油价格又上涨了。
diesel=This truck runs on diesel.|这辆卡车用柴油。
engine=The engine started with a loud noise.|发动机发出很大的响声启动了。
wheel=One wheel of the cart is broken.|推车的一个轮子坏了。
seat belt=Please put on your seat belt.|请系好安全带。
map=She looked at the map to find the museum.|她看地图找博物馆。
journey=The journey took three hours by train.|乘火车这段旅程花了三个小时。
trip=Our trip to the coast was relaxing.|我们这次去海边的旅行很放松。
home=After work, I went home.|下班后我回家了。
house=Their house has a blue roof.|他们的房子有蓝色屋顶。
room=The room is bright and clean.|房间明亮又干净。
door=Please close the door behind you.|请随手关门。
window=She opened the window to let in fresh air.|她打开窗户让新鲜空气进来。
bed=I made my bed this morning.|我今天早上整理了床铺。
chair=There is a wooden chair by the desk.|书桌旁有一把木椅。
table=We put the plates on the table.|我们把盘子放在桌上。
desk=His books are on the desk.|他的书在书桌上。
lamp=Turn on the lamp so we can read.|打开台灯，这样我们能看书。
key=I lost the key to my locker.|我把储物柜的钥匙丢了。
phone=My phone is charging on the table.|我的手机正在桌上充电。
computer=I use my computer for homework.|我用电脑做作业。
book=This book has a beautiful cover.|这本书封面很漂亮。
pen=May I borrow your pen?|我能借你的笔吗？
bag=Her bag is too heavy to carry.|她的包太重，提不动。
clothes=She packed her clothes in a suitcase.|她把衣服装进了行李箱。
shirt=He ironed his shirt before the meeting.|他开会前熨了衬衫。
pants=These pants are comfortable to wear.|这条裤子穿着很舒服。
shoes=My new shoes are wet from the rain.|我的新鞋被雨淋湿了。
hat=He wore a hat to protect himself from the sun.|他戴帽子防晒。
clock=The clock on the wall shows nine.|墙上的钟显示九点。
watch=My watch is fast by two minutes.|我的表快了两分钟。
morning=I usually go for a walk in the morning.|我通常在早晨散步。
afternoon=We had a long meeting this afternoon.|我们今天下午开了一个长会。
evening=The family gathers in the evening.|这一家人傍晚聚在一起。
night=The city is quiet at night.|城市在夜晚很安静。
day=It was a bright and warm day.|那是明亮温暖的一天。
week=I will visit you next week.|我下周去看你。
month=This month has thirty days.|这个月有三十天。
year=She has lived here for a year.|她在这里住了一年了。
today=Today is a good day for a picnic.|今天是野餐的好日子。
tomorrow=I will finish the report tomorrow.|我明天会完成报告。
yesterday=We watched a film yesterday.|我们昨天看了一部电影。
work=I enjoy my work at the library.|我喜欢在图书馆的工作。
school=The children walk to school together.|孩子们一起走路去学校。
shop=There is a small shop around the corner.|拐角处有一家小店。
money=She saved money to buy a bicycle.|她攒钱买自行车。
water=Please drink plenty of water.|请多喝水。
shower=He takes a shower before breakfast.|他早餐前淋浴。
toilet=The toilet is at the end of the hall.|厕所在大厅尽头。
kitchen=The kitchen smells of fresh bread.|厨房飘着新鲜面包的香味。
""".trimIndent().lineSequence().filter { it.isNotBlank() }.associate { line ->
    val (term, rest) = line.split('=', limit = 2)
    val (sentence, translation) = rest.split('|', limit = 2)
    term to (sentence to translation)
}

private fun englishEntries(category: WordCategory, rows: String): List<WordEntry> =
    rows.trimIndent().lineSequence().filter { it.isNotBlank() }.map { row ->
        val (term, meaning, ipa) = row.trim().split('|')
        val (sentence, translation) = englishExampleRows[term]
            ?: error("Missing example for English term: $term")
        WordEntry(
            term = term,
            meaning = meaning,
            category = category,
            pronunciation = ipa,
            example = sentence,
            exampleTranslation = translation,
        )
    }.toList()
