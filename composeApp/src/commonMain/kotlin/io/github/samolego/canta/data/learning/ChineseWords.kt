package io.github.samolego.canta.data.learning

/** 300 个基础中文词：每行是词语 | 拼音 | 英文释义或简单中文解释。 */
internal val chineseWords: List<WordEntry> by lazy { buildList {
    addAll(chineseEntries(WordCategory.NUMBERS, """
        零|ling|零
        一|yi|一
        二|er|二
        三|san|三
        四|si|四
        五|wu|五
        六|liu|六
        七|qi|七
        八|ba|八
        九|jiu|九
        十|shi|十
        十一|shi yi|十一
        十二|shi er|十二
        十三|shi san|十三
        十四|shi si|十四
        十五|shi wu|十五
        十六|shi liu|十六
        十七|shi qi|十七
        十八|shi ba|十八
        十九|shi jiu|十九
        二十|er shi|二十
        三十|san shi|三十
        四十|si shi|四十
        五十|wu shi|五十
        六十|liu shi|六十
        七十|qi shi|七十
        八十|ba shi|八十
        九十|jiu shi|九十
        一百|yi bai|一百
        一千|yi qian|一千
        一万|yi wan|一万
        百万|bai wan|一百万
        零下|ling xia|零度以下
        一半|yi ban|一半
        两个|liang ge|两个
        几个|ji ge|几个
        许多|xu duo|许多
        一些|yi xie|一些
        少数|shao shu|少数
        多数|duo shu|多数
        第一|di yi|第一
        第二|di er|第二
        第三|di san|第三
        第四|di si|第四
    """))
    addAll(chineseEntries(WordCategory.COLORS, """
        颜色|yan se|颜色
        红色|hong se|红色
        橙色|cheng se|橙色
        黄色|huang se|黄色
        绿色|lü se|绿色
        蓝色|lan se|蓝色
        紫色|zi se|紫色
        粉色|fen se|粉色
        黑色|hei se|黑色
        白色|bai se|白色
        灰色|hui se|灰色
        棕色|zong se|棕色
        金色|jin se|金色
        银色|yin se|银色
        米色|mi se|米色
        奶油色|nai you se|奶油色
        深蓝|shen lan|深蓝色
        浅蓝|qian lan|浅蓝色
        深绿|shen lü|深绿色
        浅绿|qian lü|浅绿色
        深灰|shen hui|深灰色
        浅灰|qian hui|浅灰色
        鲜红|xian hong|鲜红色
        暗红|an hong|暗红色
        天蓝|tian lan|天蓝色
        海蓝|hai lan|海蓝色
        草绿|cao lü|草绿色
        墨绿|mo lü|墨绿色
        紫红|zi hong|紫红色
        淡紫|dan zi|淡紫色
        咖啡色|ka fei se|咖啡色
        桃色|tao se|桃色
        橄榄绿|gan lan lü|橄榄绿色
        柠檬黄|ning meng huang|柠檬黄
        玫瑰红|mei gui hong|玫瑰红
        象牙白|xiang ya bai|象牙白
        五颜六色|wu yan liu se|各种颜色
        彩色|cai se|彩色的
        单色|dan se|单一颜色
        无色|wu se|没有颜色
        亮|liang|明亮的
        暗|an|昏暗的
    """))
    addAll(chineseEntries(WordCategory.FOOD, """
        食物|shi wu|食物
        米饭|mi fan|米饭
        面包|mian bao|面包
        面条|mian tiao|面条
        饺子|jiao zi|饺子
        包子|bao zi|包子
        馒头|man tou|馒头
        粥|zhou|粥
        早餐|zao can|早餐
        汤|tang|汤
        菜|cai|菜肴；蔬菜
        肉|rou|肉
        牛肉|niu rou|牛肉
        猪肉|zhu rou|猪肉
        鸡肉|ji rou|鸡肉
        羊肉|yang rou|羊肉
        螃蟹|pang xie|螃蟹
        虾|xia|虾
        蛋|dan|蛋
        鸡蛋|ji dan|鸡蛋
        牛奶|niu nai|牛奶
        豆浆|dou jiang|豆浆
        豆腐|dou fu|豆腐
        奶酪|nai lao|奶酪
        黄油|huang you|黄油
        油|you|油
        盐|yan|盐
        糖|tang|糖
        醋|cu|醋
        酱|jiang|酱
        辣椒|la jiao|辣椒
        胡椒|hu jiao|胡椒
        姜|jiang|姜
        蒜|suan|蒜
        葱|cong|葱
        番茄|fan qie|番茄
        土豆|tu dou|土豆
        南瓜|nan gua|南瓜
        白菜|bai cai|白菜
        萝卜|luo bo|萝卜
        黄瓜|huang gua|黄瓜
        苹果|ping guo|苹果
        香蕉|xiang jiao|香蕉
        西瓜|xi gua|西瓜
        茶|cha|茶
    """))
    addAll(chineseEntries(WordCategory.ANIMALS, """
        动物|dong wu|动物
        狗|gou|狗
        猫|mao|猫
        鸟|niao|鸟
        鱼|yu|鱼
        马|ma|马
        牛|niu|牛
        猪|zhu|猪
        羊|yang|羊
        鸡|ji|鸡
        鸭|ya|鸭
        鹅|e|鹅
        兔子|tu zi|兔子
        老鼠|lao shu|老鼠
        松鼠|song shu|松鼠
        狐狸|hu li|狐狸
        狼|lang|狼
        熊|xiong|熊
        狮子|shi zi|狮子
        老虎|lao hu|老虎
        大象|da xiang|大象
        猴子|hou zi|猴子
        长颈鹿|chang jing lu|长颈鹿
        斑马|ban ma|斑马
        鹿|lu|鹿
        骆驼|luo tuo|骆驼
        熊猫|xiong mao|熊猫
        企鹅|qi e|企鹅
        海豚|hai tun|海豚
        鲸鱼|jing yu|鲸鱼
        鲨鱼|sha yu|鲨鱼
        青蛙|qing wa|青蛙
        乌龟|wu gui|乌龟
        蛇|she|蛇
        蜥蜴|xi yi|蜥蜴
        蜜蜂|mi feng|蜜蜂
        蝴蝶|hu die|蝴蝶
        蚂蚁|ma yi|蚂蚁
        蜘蛛|zhi zhu|蜘蛛
        老鹰|lao ying|鹰
        猫头鹰|mao tou ying|猫头鹰
        鹦鹉|ying wu|鹦鹉
    """))
    addAll(chineseEntries(WordCategory.FAMILY, """
        家庭|jia ting|家庭
        家人|jia ren|家人
        父母|fu mu|父母
        妈妈|ma ma|妈妈
        爸爸|ba ba|爸爸
        母亲|mu qin|母亲
        父亲|fu qin|父亲
        孩子|hai zi|孩子
        儿子|er zi|儿子
        女儿|nü er|女儿
        哥哥|ge ge|哥哥
        弟弟|di di|弟弟
        姐姐|jie jie|姐姐
        妹妹|mei mei|妹妹
        兄弟|xiong di|兄弟
        姐妹|jie mei|姐妹
        丈夫|zhang fu|丈夫
        妻子|qi zi|妻子
        伴侣|ban lü|伴侣
        爷爷|ye ye|祖父
        奶奶|nai nai|祖母
        外公|wai gong|外祖父
        外婆|wai po|外祖母
        孙子|sun zi|孙子
        孙女|sun nü|孙女
        叔叔|shu shu|叔叔
        阿姨|a yi|阿姨
        舅舅|jiu jiu|舅舅
        侄子|zhi zi|侄子
        侄女|zhi nü|侄女
        表哥|biao ge|表哥
        表姐|biao jie|表姐
        亲戚|qin qi|亲戚
        婴儿|ying er|婴儿
        儿童|er tong|儿童
        青少年|qing shao nian|青少年
        成人|cheng ren|成年人
        双胞胎|shuang bao tai|双胞胎
        婆婆|po po|婆婆
        岳父|yue fu|岳父
        婚礼|hun li|婚礼
        婚姻|hun yin|婚姻
    """))
    addAll(chineseEntries(WordCategory.TRANSPORT, """
        交通|jiao tong|交通
        汽车|qi che|汽车
        公共汽车|gong gong qi che|公共汽车
        火车|huo che|火车
        地铁|di tie|地铁
        电车|dian che|电车
        出租车|chu zu che|出租车
        自行车|zi xing che|自行车
        摩托车|mo tuo che|摩托车
        卡车|ka che|卡车
        货车|huo che|货车
        飞机|fei ji|飞机
        直升机|zhi sheng ji|直升机
        船|chuan|船
        轮船|lun chuan|轮船
        小船|xiao chuan|小船
        渡船|du chuan|渡船
        机场|ji chang|机场
        车站|che zhan|车站
        公交站|gong jiao zhan|公交站
        站台|zhan tai|站台
        车票|che piao|车票
        票|piao|票
        司机|si ji|司机
        飞行员|fei xing yuan|飞行员
        乘客|cheng ke|乘客
        道路|dao lu|道路
        街道|jie dao|街道
        公路|gong lu|公路
        高速|gao su|高速公路
        桥|qiao|桥
        隧道|sui dao|隧道
        红绿灯|hong lü deng|交通信号灯
        停车|ting che|停车
        停车场|ting che chang|停车场
        车库|che ku|车库
        燃料|ran liao|燃料
        汽油|qi you|汽油
        柴油|chai you|柴油
        发动机|fa dong ji|发动机
        车轮|che lun|车轮
        安全带|an quan dai|安全带
        地图|di tu|地图
    """))
    addAll(chineseEntries(WordCategory.DAILY_LIFE, """
        家|jia|家
        房子|fang zi|房子
        房间|fang jian|房间
        门|men|门
        窗户|chuang hu|窗户
        床|chuang|床
        椅子|yi zi|椅子
        桌子|zhuo zi|桌子
        书桌|shu zhuo|书桌
        灯|deng|灯
        钥匙|yao shi|钥匙
        手机|shou ji|手机
        电话|dian hua|电话
        电脑|dian nao|电脑
        书|shu|书
        笔|bi|笔
        包|bao|包
        衣服|yi fu|衣服
        衬衫|chen shan|衬衫
        裤子|ku zi|裤子
        鞋|xie|鞋
        帽子|mao zi|帽子
        钟|zhong|钟
        手表|shou biao|手表
        早晨|zao chen|早晨
        上午|shang wu|上午
        中午|zhong wu|中午
        下午|xia wu|下午
        晚上|wan shang|晚上
        今天|jin tian|今天
        明天|ming tian|明天
        昨天|zuo tian|昨天
        星期|xing qi|星期
        月|yue|月
        年|nian|年
        工作|gong zuo|工作
        学校|xue xiao|学校
        商店|shang dian|商店
        钱|qian|钱
        水|shui|水
        厕所|ce suo|厕所
        厨房|chu fang|厨房
    """))
}
}

private val chineseExampleRows: Map<String, Pair<String, String>> = """
零=今天的气温是零度。|The temperature is zero degrees today.
一=我买了一本新书。|I bought one new book.
二=这个班有二名学生请假。|Two students in this class are absent.
三=他在家等了三天。|He waited at home for three days.
四=这张桌子有四条腿。|This table has four legs.
五=我每天早上五点起床。|I get up at five every morning.
六=她的生日在六月六日。|Her birthday is on June sixth.
七=一个星期有七天。|There are seven days in a week.
八=商店八点开门。|The shop opens at eight o'clock.
九=会议九点开始。|The meeting starts at nine.
十=请从一数到十。|Please count from one to ten.
十一=我们十一点吃午饭。|We have lunch at eleven.
十二=一年有十二个月。|A year has twelve months.
十三=这个孩子今年十三岁。|This child is thirteen years old.
十四=房间里有十四把椅子。|There are fourteen chairs in the room.
十五=我们十五分钟后出发。|We will leave in fifteen minutes.
十六=他买了十六个苹果。|He bought sixteen apples.
十七=她十七岁开始学钢琴。|She began learning piano at seventeen.
十八=这部电影适合十八岁以上的人观看。|This movie is suitable for people over eighteen.
十九=火车十九分钟后到站。|The train arrives in nineteen minutes.
二十=学生在教室里数到二十。|The students count to twenty in the classroom.
三十=从这里到车站需要三十分钟。|It takes thirty minutes to get to the station from here.
四十=他的父亲已经四十岁。|His father is already forty years old.
五十=她花了五十元买这本书。|She spent fifty yuan on this book.
六十=一小时有六十分钟。|An hour has sixty minutes.
七十=爷爷今年七十岁了。|Grandfather is seventy years old this year.
八十=这支合唱团有八十名成员。|This choir has eighty members.
九十=跑完这段路用了九十秒。|Running this stretch took ninety seconds.
一百=这座桥长一百米。|This bridge is one hundred meters long.
一千=这本书大约有一千页。|The book has about one thousand pages.
一万=这里住着一万多人。|More than ten thousand people live here.
百万=这个城市有一百多万人口。|The city has over one million residents.
零下=今天最低气温是零下五度。|The lowest temperature today is minus five degrees.
一半=我只吃了半个苹果。|I ate only half of the apple.
两个=门口站着两个孩子。|Two children are standing at the door.
几个=你能帮我拿几个杯子吗？|Could you bring me a few cups?
许多=花园里开着许多花。|Many flowers are blooming in the garden.
一些=我想买一些水果。|I want to buy some fruit.
少数=只有少数人同意这个计划。|Only a few people agree with this plan.
多数=大多数人赞成这个建议。|Most people support this suggestion.
第一=他第一个到达终点。|He was the first to reach the finish line.
第二=她坐在第二排。|She sits in the second row.
第三=这个答案在第三页。|The answer is on page three.
第四=他住在四楼。|He lives on the fourth floor.
颜色=你喜欢什么颜色？|What color do you like?
红色=她穿着一件红色的连衣裙。|She is wearing a red dress.
橙色=秋天的树叶变成了橙色。|The autumn leaves turned orange.
黄色=书包上的黄色图案很醒目。|The yellow pattern on the backpack stands out.
绿色=雨后的田野一片绿色。|The fields are green after the rain.
蓝色=今天的天空特别蓝。|The sky is especially blue today.
紫色=她把房间的墙刷成了紫色。|She painted the bedroom walls purple.
粉色=小女孩拿着一个粉色的气球。|The little girl is holding a pink balloon.
黑色=他戴着黑色的帽子。|He is wearing a black hat.
白色=雪把屋顶染成了白色。|Snow turned the roof white.
灰色=灰色的云遮住了太阳。|Gray clouds covered the sun.
棕色=这只小狗有棕色的毛。|This puppy has brown fur.
金色=阳光照在金色的田野上。|The sunlight shines on the golden fields.
银色=她戴着一对银色的耳环。|She is wearing a pair of silver earrings.
米色=米色的窗帘和沙发很相配。|The beige curtains match the sofa.
奶油色=厨房的墙漆成了柔和的奶油色。|The kitchen walls are painted a soft cream color.
深蓝=他穿了一件深蓝色的外套。|He wore a dark blue coat.
浅蓝=墙上挂着浅蓝色的窗帘。|Light blue curtains hang on the wall.
深绿=这片森林在冬天仍然呈现出深绿。|This forest still looks dark green in winter.
浅绿=新长出的叶子是浅绿色的。|The new leaves are light green.
深灰=他今天穿着深灰色的裤子。|He is wearing dark gray trousers today.
浅灰=这张纸的颜色是浅灰的。|This sheet of paper is light gray.
鲜红=她手里拿着一朵鲜红的花。|She is holding a bright red flower.
暗红=桌上放着一个暗红色的木盒。|A dark red wooden box sits on the table.
天蓝=天蓝色的围巾很好看。|The sky-blue scarf looks lovely.
海蓝=海蓝色的布料做成了这条裙子。|This dress is made of sea-blue fabric.
草绿=小草绿绿的，铺满了山坡。|The grass green covers the hillside.
墨绿=他穿着一件墨绿色的毛衣。|He wears a dark green sweater.
紫红=秋天的葡萄呈现出紫红色。|The autumn grapes have a purplish-red color.
淡紫=远处的山在傍晚显得淡紫。|The distant hills look pale purple at dusk.
咖啡色=这个包是咖啡色的。|This bag is coffee-colored.
桃色=她的围巾带着桃色的边。|Her scarf has a peach-colored edge.
橄榄绿=军队的制服常常是橄榄绿的。|Military uniforms are often olive green.
柠檬黄=她穿了一条柠檬黄的裙子。|She wore a lemon-yellow dress.
玫瑰红=这朵玫瑰红的月季非常漂亮。|This rose-red Chinese rose is very beautiful.
象牙白=钢琴的琴键是象牙白的。|The piano keys are ivory white.
五颜六色=花园里的花五颜六色。|The flowers in the garden are colorful.
彩色=孩子们用彩色笔画画。|The children draw with colored pencils.
单色=这幅画是单色的。|This painting is monochrome.
无色=清水是无色的液体。|Clear water is a colorless liquid.
亮=房间里的灯很亮。|The light in the room is bright.
暗=天色渐渐暗了下来。|It is getting dark.
食物=冰箱里放着很多食物。|There is a lot of food in the fridge.
米饭=我今天中午吃了米饭。|I ate rice for lunch today.
面包=妈妈烤了新鲜的面包。|Mom baked fresh bread.
面条=他每天早上喜欢吃面条。|He likes to eat noodles every morning.
饺子=过年时，我们一家人一起包饺子。|Our family makes dumplings together during the Spring Festival.
包子=早餐我吃了两个包子。|I ate two steamed buns for breakfast.
馒头=热腾腾的馒头刚出锅。|The hot steamed buns have just come out of the pot.
粥=奶奶早上煮了一锅粥。|Grandma cooked a pot of porridge this morning.
早餐=早餐是一天中最重要的一餐。|Breakfast is the most important meal of the day.
汤=这碗汤有点烫。|This bowl of soup is a little hot.
菜=妈妈做了四道菜。|Mom cooked four dishes.
肉=锅里炖着肉。|Meat is stewing in the pot.
牛肉=这盘牛肉又嫩又好吃。|This beef dish is tender and delicious.
猪肉=他在市场买了两斤猪肉。|He bought two jin of pork at the market.
鸡肉=她晚餐做了鸡肉沙拉。|She made chicken salad for dinner.
羊肉=冬天吃羊肉很暖和。|Eating mutton in winter warms you up.
螃蟹=我们在海边吃到了新鲜的螃蟹。|We ate fresh crab by the sea.
虾=盘子里有几只煮熟的大虾。|There are a few cooked prawns on the plate.
蛋=母鸡今天下了两个蛋。|The hen laid two eggs today.
鸡蛋=我早餐吃了一个水煮鸡蛋。|I ate a boiled egg for breakfast.
牛奶=孩子每天喝一杯牛奶。|The child drinks a glass of milk every day.
豆浆=早上我常常喝豆浆。|I often drink soy milk in the morning.
豆腐=这道菜用豆腐和青菜做成。|This dish is made with tofu and vegetables.
奶酪=他把奶酪撒在意面上。|He sprinkled cheese over the pasta.
黄油=面包上抹了一些黄油。|Some butter is spread on the bread.
油=做菜前先热油。|Heat the oil before cooking.
盐=汤里再加一点盐。|Add a little more salt to the soup.
糖=她的咖啡里不放糖。|She takes no sugar in her coffee.
醋=吃饺子时可以蘸点醋。|You can dip dumplings in a little vinegar.
酱=这种酱用来拌面很好吃。|This sauce is delicious with noodles.
辣椒=他喜欢吃很辣的辣椒。|He likes eating very spicy chili peppers.
胡椒=在汤里撒一点胡椒。|Sprinkle a little pepper on the soup.
姜=煮鱼的时候放几片姜。|Add a few slices of ginger when cooking fish.
蒜=做这道菜需要放蒜。|This dish needs garlic.
葱=她在面上撒了一些葱花。|She sprinkled chopped scallions on the noodles.
番茄=我买了两斤新鲜的番茄。|I bought a kilo of fresh tomatoes.
土豆=土豆可以做成很多种菜。|Potatoes can be made into many dishes.
南瓜=秋天市场上有许多南瓜。|There are many pumpkins at the market in autumn.
白菜=奶奶用白菜炖了一锅汤。|Grandma made a pot of soup with cabbage.
萝卜=兔子喜欢吃萝卜。|Rabbits like eating carrots.
黄瓜=夏天吃凉拌黄瓜很清爽。|Cold cucumber salad is refreshing in summer.
苹果=我每天带一个苹果上班。|I take an apple to work every day.
香蕉=香蕉已经熟透了。|The bananas are fully ripe.
西瓜=夏天我们常吃西瓜。|We often eat watermelon in summer.
茶=爷爷喜欢在下午喝茶。|Grandpa likes drinking tea in the afternoon.
动物=动物园里有各种各样的动物。|There are all kinds of animals in the zoo.
狗=这只狗每天早上陪主人散步。|This dog walks with its owner every morning.
猫=小猫在沙发上睡着了。|The kitten fell asleep on the sofa.
鸟=树上的鸟正在唱歌。|The bird in the tree is singing.
鱼=池塘里养着很多鱼。|Many fish are raised in the pond.
马=这匹马跑得很快。|This horse runs very fast.
牛=农民在田里牵着牛。|The farmer leads an ox in the field.
猪=小猪正在圈里睡觉。|The little pig is sleeping in the pen.
羊=山坡上有一群羊。|There is a flock of sheep on the hillside.
鸡=院子里养着几只鸡。|Several chickens are kept in the yard.
鸭=鸭子在水里游来游去。|The ducks are swimming in the water.
鹅=湖边有一只白色的大鹅。|There is a big white goose by the lake.
兔子=小兔子正在吃青菜。|The little rabbit is eating vegetables.
老鼠=一只老鼠从柜子下面跑过。|A mouse ran under the cupboard.
松鼠=松鼠在树上藏了一颗松果。|A squirrel hid a pine cone in the tree.
狐狸=狐狸悄悄地穿过了雪地。|The fox quietly crossed the snow.
狼=远处的山里传来狼叫声。|A wolf howled in the mountains in the distance.
熊=熊在河里抓鱼。|The bear is catching fish in the river.
狮子=狮子懒洋洋地躺在草地上。|The lion lies lazily on the grass.
老虎=老虎身上有黑色的条纹。|The tiger has black stripes on its body.
大象=大象用长鼻子喝水。|The elephant drinks water with its long trunk.
猴子=猴子在树上跳来跳去。|The monkey jumps around in the trees.
长颈鹿=长颈鹿的脖子非常长。|The giraffe's neck is very long.
斑马=斑马在草原上奔跑。|The zebra runs on the grassland.
鹿=一只鹿站在树林边。|A deer stands at the edge of the woods.
骆驼=骆驼能在沙漠里走很远。|A camel can walk far in the desert.
熊猫=熊猫正坐在树下吃竹子。|The panda is sitting under the tree eating bamboo.
企鹅=企鹅生活在寒冷的地方。|Penguins live in cold places.
海豚=海豚从水面跳了出来。|The dolphin jumped out of the water.
鲸鱼=鲸鱼是海洋里最大的动物。|The whale is the largest animal in the ocean.
鲨鱼=鲨鱼在礁石附近游动。|The shark swims near the reef.
青蛙=青蛙跳进了池塘。|The frog jumped into the pond.
乌龟=乌龟背着它的壳慢慢爬。|The turtle moves slowly with its shell.
蛇=蛇钻进了草丛。|The snake slipped into the grass.
蜥蜴=蜥蜴在石头上晒太阳。|The lizard is sunbathing on a rock.
蜜蜂=蜜蜂在花丛中采蜜。|The bee gathers nectar among the flowers.
蝴蝶=一只蝴蝶落在了她的手上。|A butterfly landed on her hand.
蚂蚁=蚂蚁把食物搬回了洞里。|The ants carried food back to their hole.
蜘蛛=蜘蛛在墙角结了一张网。|The spider spun a web in the corner.
老鹰=老鹰在天空中盘旋。|An eagle circles in the sky.
猫头鹰=猫头鹰在夜里出来找食物。|Owls come out at night to find food.
鹦鹉=这只鹦鹉会说你好。|This parrot can say hello.
家庭=他们家是一个幸福的家庭。|Their family is a happy family.
家人=周末他和家人一起去公园。|He goes to the park with his family on weekends.
父母=父母都很关心孩子的成长。|Parents both care about their children's growth.
妈妈=妈妈正在厨房做饭。|Mom is cooking in the kitchen.
爸爸=爸爸每天晚上给我讲故事。|Dad tells me stories every night.
母亲=母亲节那天，他送给了妈妈一束花。|He gave his mother flowers on Mother's Day.
父亲=父亲教他骑自行车。|Father taught him to ride a bicycle.
孩子=这个孩子正在认真地看书。|The child is reading attentively.
儿子=他们的儿子今年上小学了。|Their son started primary school this year.
女儿=女儿喜欢画画和跳舞。|The daughter likes drawing and dancing.
哥哥=哥哥比我高半个头。|My elder brother is half a head taller than me.
弟弟=弟弟正在房间里做作业。|My younger brother is doing homework in his room.
姐姐=姐姐在上海工作。|My elder sister works in Shanghai.
妹妹=妹妹喜欢和同学一起唱歌。|My younger sister likes singing with her classmates.
兄弟=他们兄弟俩长得很像。|The two brothers look very alike.
姐妹=她们姐妹俩一起开了这家店。|The two sisters opened this shop together.
丈夫=她的丈夫在医院工作。|Her husband works at a hospital.
妻子=他的妻子是一位老师。|His wife is a teacher.
伴侣=她向朋友介绍了自己的伴侣。|She introduced her partner to her friends.
爷爷=爷爷每天早上在公园锻炼。|Grandfather exercises in the park every morning.
奶奶=奶奶给我织了一条围巾。|Grandmother knitted a scarf for me.
外公=外公喜欢给我们讲过去的故事。|My maternal grandfather likes telling us stories about the past.
外婆=外婆做的红烧肉特别香。|My maternal grandmother's braised pork smells wonderful.
孙子=奶奶每天接孙子放学。|Grandmother picks up her grandson from school every day.
孙女=他们的孙女刚刚上幼儿园。|Their granddaughter has just started kindergarten.
叔叔=叔叔开车送我们去火车站。|Uncle drove us to the railway station.
阿姨=阿姨做的蛋糕非常好吃。|Aunt's cake is very delicious.
舅舅=舅舅从外地来看我们了。|My uncle came from another city to visit us.
侄子=她的侄子非常喜欢踢足球。|Her nephew likes playing football very much.
侄女=我侄女给我画了一幅画。|My niece drew a picture for me.
表哥=表哥和我在同一所学校上学。|My elder male cousin and I go to the same school.
表姐=表姐周末带我去逛街。|My elder female cousin took me shopping on the weekend.
亲戚=过年时，亲戚们会互相拜年。|Relatives visit each other to offer New Year greetings.
婴儿=婴儿在床上安静地睡着了。|The baby fell asleep quietly in bed.
儿童=儿童节那天，孩子们玩得很开心。|The children had a great time on Children's Day.
青少年=青少年需要足够的睡眠。|Teenagers need enough sleep.
成人=成人票比儿童票贵一些。|Adult tickets are a little more expensive than children's tickets.
双胞胎=这对双胞胎长得很像。|These twins look very much alike.
婆婆=婆婆经常给我们送自己种的蔬菜。|My mother-in-law often brings us vegetables she grows herself.
岳父=他和岳父一起下棋。|He plays chess with his father-in-law.
婚礼=他们的婚礼在一个小花园里举行。|Their wedding was held in a small garden.
婚姻=他们已经庆祝了三十周年婚姻。|They have celebrated thirty years of marriage.
交通=这座城市交通很方便。|Transportation in this city is very convenient.
汽车=汽车停在房子外面。|The car is parked outside the house.
公共汽车=她每天乘公共汽车上班。|She takes the bus to work every day.
火车=火车准时到达了车站。|The train arrived at the station on time.
地铁=我每天坐地铁去公司。|I take the subway to the office every day.
电车=老电车沿着河边行驶。|The old tram runs along the river.
出租车=我们坐出租车去了机场。|We took a taxi to the airport.
自行车=他骑自行车上学。|He rides a bicycle to school.
摩托车=摩托车停在大门旁边。|The motorcycle is parked beside the gate.
卡车=一辆卡车把货物运到了工地。|A truck delivered goods to the construction site.
货车=那辆货车装满了新鲜的蔬菜。|That van is full of fresh vegetables.
飞机=飞机穿过云层飞向南方。|The airplane flew south through the clouds.
直升机=直升机降落在楼顶上。|The helicopter landed on the roof.
船=这艘船在黎明时离开了港口。|The ship left the harbor at dawn.
轮船=长江上有一艘大轮船。|There is a large steamship on the Yangtze River.
小船=湖面上漂着一只小船。|A small boat floats on the lake.
渡船=我们坐渡船过了河。|We crossed the river by ferry.
机场=我们提前两个小时到了机场。|We arrived at the airport two hours early.
车站=早上车站里人很多。|The station is crowded in the morning.
公交站=我在公交站等你。|I will wait for you at the bus stop.
站台=火车停在二号站台。|The train is waiting at platform two.
车票=我买了一张明天去北京的车票。|I bought a ticket to Beijing for tomorrow.
票=请把票放在包里。|Please put the ticket in your bag.
司机=司机在红灯前停了下来。|The driver stopped at the red light.
飞行员=飞行员在起飞前检查了仪器。|The pilot checked the instruments before takeoff.
乘客=每位乘客都要系好安全带。|Every passenger must fasten a seat belt.
道路=这条道路穿过群山。|This road winds through the mountains.
街道=这条街道两旁有很多商店。|There are many shops on both sides of this street.
公路=我们沿着公路开车去海边。|We drove along the highway to the seaside.
高速=高速公路上车辆很多。|There are many vehicles on the expressway.
桥=这座桥横跨宽阔的河流。|This bridge crosses the wide river.
隧道=火车驶入了一条长隧道。|The train entered a long tunnel.
红绿灯=请在红绿灯前停下。|Please stop at the traffic light.
停车=这里不能停车。|You cannot park here.
停车场=停车场里已经没有空位了。|There are no empty spaces left in the parking lot.
车库=他把工具放在车库里。|He keeps his tools in the garage.
燃料=汽车快没有燃料了。|The car is almost out of fuel.
汽油=汽油的价格又上涨了。|The price of gasoline has risen again.
柴油=这辆卡车使用柴油。|This truck runs on diesel.
发动机=发动机发出很大的声音。|The engine makes a loud noise.
车轮=小推车的一个车轮坏了。|One wheel of the cart is broken.
安全带=开车时一定要系安全带。|Be sure to fasten your seat belt while driving.
地图=她看着地图寻找博物馆。|She looked at the map to find the museum.
家=下班以后我直接回家了。|I went straight home after work.
房子=他们的房子有一个蓝色的屋顶。|Their house has a blue roof.
房间=这个房间又明亮又干净。|This room is bright and clean.
门=请你随手关门。|Please close the door behind you.
窗户=她打开窗户，让新鲜空气进来。|She opened the window to let in fresh air.
床=我今天早上整理了床铺。|I made my bed this morning.
椅子=书桌旁放着一把木椅子。|There is a wooden chair by the desk.
桌子=我们把盘子放在了桌子上。|We put the plates on the table.
书桌=他的书都放在书桌上。|His books are all on the desk.
灯=打开灯，我们就可以看书了。|Turn on the light so we can read.
钥匙=我把储物柜的钥匙弄丢了。|I lost the key to my locker.
手机=我的手机正在桌子上充电。|My phone is charging on the table.
电话=他接到一个来自学校的电话。|He received a call from school.
电脑=我用电脑写作业。|I use the computer to do my homework.
书=这本书的封面很漂亮。|This book has a beautiful cover.
笔=我能借一下你的笔吗？|May I borrow your pen?
包=她的包太重了，提不动。|Her bag is too heavy to carry.
衣服=她把衣服装进了行李箱。|She packed her clothes in the suitcase.
衬衫=开会前他熨好了衬衫。|He ironed his shirt before the meeting.
裤子=这条裤子穿着很舒服。|These trousers are comfortable to wear.
鞋=我的新鞋被雨淋湿了。|My new shoes got wet in the rain.
帽子=他戴着帽子遮太阳。|He wears a hat to keep off the sun.
钟=墙上的钟显示九点。|The clock on the wall shows nine.
手表=我的手表快了两分钟。|My watch is two minutes fast.
早晨=我通常在早晨去散步。|I usually go for a walk in the morning.
上午=今天上午我们有一场会议。|We have a meeting this morning.
中午=中午我们一起在食堂吃饭。|We eat together in the canteen at noon.
下午=今天下午我要去图书馆。|I am going to the library this afternoon.
晚上=晚上一家人围坐在一起聊天。|In the evening the family sits together and chats.
今天=今天天气很好，适合出去走走。|The weather is nice today, perfect for a walk.
明天=我明天会把报告交给你。|I will hand you the report tomorrow.
昨天=我们昨天看了一部电影。|We watched a movie yesterday.
星期=下个星期我要去上海出差。|I am going to Shanghai on business next week.
月=这个月有三十天。|This month has thirty days.
年=她在这里已经住了一年。|She has lived here for a year.
工作=我喜欢在图书馆的工作。|I enjoy my work at the library.
学校=孩子们一起走路去学校。|The children walk to school together.
商店=拐角处有一家小商店。|There is a small shop around the corner.
钱=她攒钱买了一辆自行车。|She saved money to buy a bicycle.
水=请多喝点水。|Please drink plenty of water.
厕所=厕所在走廊的尽头。|The toilet is at the end of the hall.
厨房=厨房里飘着新鲜面包的香味。|The kitchen smells of fresh bread.
""".trimIndent().lineSequence().filter { it.isNotBlank() }.associate { line ->
    val (term, rest) = line.split('=', limit = 2)
    val (sentence, translation) = rest.split('|', limit = 2)
    term to (sentence to translation)
}

private fun chineseEntries(category: WordCategory, rows: String): List<WordEntry> =
    rows.trimIndent().lineSequence().filter { it.isNotBlank() }.map { row ->
        val (term, pinyin, meaning) = row.trim().split('|')
        val (sentence, translation) = chineseExampleRows[term]
            ?: error("Missing example for Chinese term: $term")
        WordEntry(
            term = term,
            meaning = meaning,
            category = category,
            pronunciation = pinyin,
            romanization = pinyin,
            example = sentence,
            exampleTranslation = translation,
        )
    }.toList()
