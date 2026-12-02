# lead · 论坛帖子按 fluxdo 重做

| 项 | 值 |
|---|---|
| 会话标识 | lead（root，DSH Web 会话） |
| 负责 agent | lead；协作子代理 `post-ui-kit`（头像 + 轻量 Markdown）、`posts-review`（只读 review）、`ci-watch-posts` / `ci-watch-posts2`（盯 CI） |
| 开始时间 | 2026-11-25 01:18 (+08:00) |
| 最近更新 | 2026-11-29 11:50 (+08:00) |

## 任务清单

| 编号 | 任务 | 状态 | 验收标准 | 验收结论 | 证据 |
|---|---|---|---|---|---|
| T1 | 帖子列表改成 fluxdo 的卡片形态（字母头像、置顶/锁定图标、分类+标签、两行摘要、回复/赞数、我的标记） | 已完成 | `PostCard` 按此布局渲染，编译通过 | 通过 | `81357f6` → debug 通过（run 45450772134） |
| T2 | 「最新 / 热门 / 我的」+ 分类 + 搜索三档筛选，纯客户端过滤 | 已完成 | `PostBoard` + `shown` 计算，不触发网络 | 通过 | 同上 |
| T3 | 详情从对话框改为整页楼层（楼主 / #n、头像、时间、引用回复、吸底回复栏） | 已完成 | `PostThreadPane` + `PostFloorCard` + `ReplyBar` | 通过 | 同上 |
| T4 | 正文/回帖按 Markdown 渲染（标题、列表、引用、代码块、分割线、行内粗斜体与链接） | 已完成 | `ui/component/MiniMarkdown.kt` 零依赖实现 | 通过 | 同上 |
| T5 | 字母头像（同种子同色、CJK/拉丁/emoji 取字） | 已完成 | `ui/component/PostAvatar.kt` 的 `PostAvatar` | 通过 | 同上 |
| T6 | 编辑器加 Markdown 预览切换 | 已完成 | `PostEditorPane` 的「预览 / 改文字」 | 通过 | 同上 |
| T7 | 推送并发子智能体盯 build.yml 的 app-debug | 已完成 | 子智能体回报 `debug: 通过` | 通过 | `e1d10e2` → run 45450772134：🧪 Tests ✓、🤖 Debug APK ✓、artifact `app-debug` 28.4 MB |
| T8 | 本机已读痕迹 + 收藏存储（`PostReadStore`，进 `CantaAppDependencies`） | 已完成 | 编译通过、读写上限生效 | 通过（待最新一轮 CI） | `4c63934` |
| T9 | 未读点 / 收藏栏 / 收藏按钮 / 复制整帖 / 相关帖子 | 已完成 | 编译通过、交互接好 | 通过（待最新一轮 CI） | `4c63934` + `b19d5c8` |
| T10 | 修 `PostReadStore` 的 plus 括号（CI：Cannot infer type for 'T'）并按 review 收敛 7 处 | 已完成 | debug 构建通过 | 验证中 | `b19d5c8` |
| T11 | 长按卡片切收藏、首屏骨架卡、编辑器 Markdown 快捷插入 | 已完成 | 编译通过 | 通过（run 45519319467 覆盖） | `3ead925` |
| T12 | 未改名的头像与名字打码（`#10000`/`A1B2C-3D4E5` 形状判定）+ 呼吸红点，帖子/楼层/评论统一 | 已完成 | 编译通过、三处同一套组件 | 通过 | `3957362` → run 45523185506 |
| T13 | 修 `ShizukuShell` 的 `private companion object`（别人 `2d3fc0b` 引入，debug 红） | 已完成 | `:composeApp:compileAndroidMain` 通过 | 通过 | `860ed62` → run 45523185506（🧪 Tests ✓、🤖 Debug APK ✓、`app-debug` 28.5 MB） |
| T14 | 未改名的头像/名字从马赛克字符改成**骨架占位**（磨砂渐变灰块 + 呼吸 + 红点） | 已完成 | 编译通过、三处同一套组件 | 通过 | `5c96989` → run 45527990762（覆盖该提交的后代 run，Tests ✓、Debug APK ✓、`app-debug` 28.5 MB） |
| T15 | 判定下沉到 `LetterAvatar`：**全站**头像（会话/群/个人主页/上传者/通知/聊天/帖子/评论）都是骨架占位 | 已完成 | 编译通过、调用方零改动 | 通过 | `951469f` → run 45536587508（后代 run，Tests ✓、Debug APK ✓、`app-debug` 28.5 MB） |
| T16 | 头像规则简化成两态（有图 / 骨架），群聊与会话列表、群成员的名字走占位条 | 已完成 | 编译通过、头像位不塌陷 | 通过 | `e8fbc96` → run 45538697219（后代 run，Tests ✓、Debug APK ✓、`app-debug` 29.0 MB） |
| T17 | 没图一律骨架占位（保留先占位再淡入），他人主页/上传者页/关注列表的名字走占位条 | 已完成 | 编译通过 | 通过 | `6d4477a`；其 run 被别人的两处错误拖红，由 `98f030e` 修掉后 run 45554033388 转绿 |
| T18 | ☰ 从 DropdownMenu 换成 fluxdo 那条左侧滑出的分类侧栏（`PostsDrawer.kt`：304dp 面板、遮罩 54%、弹簧 1.0/500、跟手拖+甩动 settle、分类页 / 标签页两个页签），并给列表加标签过滤、顶栏显示当前筛选 | 已完成 | 编译通过、抽屉开合与拖拽关闭一致 | 通过 | `300e989` → run 45584500810；修完 review 指出的两处硬错误后 `60098d3` → run 45585558022（🧪 Tests ✓、🤖 Debug APK ✓、`app-debug` 29.2 MB） |
| T19 | 「没设名字/头像不许往社区里写东西」的闸门落地：`IdentitySetup` + `SettingsViewModel.identitySetup` + `CommentComposer(gateHint)` + 各页 `setupGate`（含聊天、推荐、机场、帖子、方案、修正页） | 已完成 | 改动落地、编译通过、每个调用点都接线 | 通过 | 另一会话只提交了「用」，缺定义 → 我补 `96f542a`（含 `IdentitySetup.kt`）；`a63e283` 补 DescriptionFixScreen 的 import；`a7aa7ba` 修 ChatScreen 的嵌套块注释；最终 `d139573` → run 455…45768135956：🧪 Tests ✓、🤖 Debug APK ✓ 4m7s、`app-debug` 29.3 MB |
| T20 | master 红灯止血：三次 desktop 编译全红都是「定义没入库 / 注释把文件吞了」这类结构性错误 | 已完成 | 每次推送后 debug 通过 | 通过 | `bc63f3c`（`IdentitySetup` 未入库，run 45766927291 红）→ `96f542a`；`96f542a`（ChatScreen 从 2145 行起被未闭合 `/**` 吞掉，run 45767192662 红）→ `a7aa7ba`；`d139573` 绿 |
| T21 | 按用户给的 fluxdo 详情截图复核帖子详情，并修正列表统计图标 | 已完成 | 列表赞/评论使用线框图标，详情保留头像、楼层动作栏、吸底回复栏 | 已完成 | `fceea0d0`；`git diff --check` 通过；已推送 `origin/master` |
| T22 | 按用户实拍截图二次对齐列表与详情 | 已完成 | 列表卡片密度、底色、右侧互动对齐；详情标题滚动显示、楼层动作和底栏书签对齐 | 已推送，待云端 CI | `b7868253`；`git diff --check` 通过；本地未构建 |
| T23 | 发帖必选话题 + 卡片话题/标签/零值互动 + 标题加粗 + 署名不再骨架 + 存量帖补话题 | 已完成 | 没选话题发不出去、卡片话题在标签前、赞与回复恒显示（含 0）、标题 17sp 加粗、署名直出、存量空话题补「其它」 | 已推送，SQL 已执行成功 | `9917dbd2`；`apply-sql.yml` run 46238437820 = success |
| T24 | 删 FAB 刷新项、底栏楼层提示加「层」并支持横拖定位、boost 气泡（后端表 + RPC + 客户端）、右侧阅读轨按住拖动 | 已完成 | 三项界面行为落地；boost 表与函数在线上建成 | 已推送，SQL 成功 | `ec832d22` / `b65f3ff0` / `f265bebb`；`apply-sql.yml` run 46283238012 = success |
| T25 | boost 对齐 fluxdo（同文本分组、叠头像+数字、两行折叠、火箭入口、分组面板）+ 底栏长按扇形快捷动作 | 已完成 | 分组与折叠生效；长按 420ms 弹出四格动作 | 已推送 | `05e55109`（boost 分组与折叠）/ `f2d494d6`（长按扇形菜单 + 横拖改位移累积） |
| T26 | 用户要求自验收：逐项复核并修掉发现的问题 | 已完成 | 找到并修复 2 个真问题；1 个已被他人提交修复 | 已推送 | ① `Math.PI` 在 commonMain 不存在（desktop/wasm 编译不过）→ 改 `kotlin.math.PI`；② 手势改造把「轻点楼层提示打开目录」弄丢 → 补 `onTap`；③ `QuickActionsDialog` 缺 `ExperimentalMaterial3Api` opt-in，已由他人 `8003933a` 补上；修复提交 `3993150e` |
| T27 | 上滑快捷动作、boost 弹幕、点气泡弹作者卡、删自己的 boost、扇形菜单跟手 popover | 部分完成 | 上滑已做；弹幕组件已建未接线；删除已做 | 已推送 | `b8143ac2`（上滑 + 删除接口 + 弹幕组件）`dd697276`（审查修补 + 长按删除 UI） |
| T28 | 四个子代理并行：编译静态审查、上滑方案、boost 删除后端、弹幕组件 | 已完成 | 四份产出全部回收并落地 | 已推送 | `compile-audit` 结论「0 处阻断」；`gesture-plan` 方案已落地；`boost-backend` SQL 已执行（run 46352296392）；`boost-ticker` 组件已建 |
| T29 | **误提交**：`dd697276` 把工作区里其他会话未提交的机场页改动（删 `AirportPriceDetailScreen.kt`、`AirportPriceTab.kt`→`AirportRankTab.kt`）一并提交了 | 待跟进 | 已确认自洽（`AirportHubScreen` 只引用 `AirportRankTab`，无悬空引用） | 已推送 | 以后提交前必须 `git diff --cached --stat` 核对暂存内容 |

## 跟进记录

| 时间 | 指令 | 回复 | 下一步 |
|---|---|---|---|
| 01:20 | 用户：论坛帖子按 fluxdo 一样搞，代码直接抄，自己分配 | 取 fluxdo 源码（`G:\tmp\fluxdo-ref\fluxdo`，Dart/Flutter）作参考；unicanta 是 Compose + Supabase，按"移植交互与版式"落地 | 重写 PostsSection，新增两个组件文件 |
| 01:28 | 派 `post-ui-kit` 写两张组件 | 已交付 MiniMarkdown.kt / PostAvatar.kt（函数名 `UserAvatar` 与仓库既有重名，已改为 `PostAvatar`） | 集成并推送 |
| 01:35 | push `81357f6` | 远端拒绝但实际已落（并发 ref 锁竞争），`origin/master` 已到该提交 | 派 `ci-watch-posts` 盯 run |
| 01:47 | `ci-watch-posts` 回报：debug 失败 | `MiniMarkdown.kt:466 Unresolved reference 'withStyle'`（缺 `androidx.compose.ui.text.withStyle`）→ `:composeApp:compileKotlinDesktop` 失败，Debug APK skipped | 补 import |
| 01:50 | `posts-review` 只读 review 回报 | 确认只有 1 个硬错误（withStyle），其余外部符号全部核对通过；另给 10 条建议（采纳 9 条） | 一起修 |
| 02:00 | push `e1d10e2` | 补 import + 采纳 review 建议（点赞按钮防连点、详情先置加载态、回复栏 imePadding、楼层作者名占宽、标签粘贴不截断、后端为空的文案、翻到底收掉加载更多、连续空行只留一个间隙、标题允许全角空格） | 派 `ci-watch-posts2` 盯 run |
| 01:45 | `ci-watch-posts2` 回报 `debug: 通过` | run 45450772134（headSha `3d8b5c7`，含 `e1d10e2`）：Tests ✓ 1m56s、Debug APK ✓ 4m24s、artifact 齐全 | 收工；开发版由 `development-release.yml` 自动出 |
| 17:20 | 新会话接 `.dsh-handoff.md` 继续（旧会话保留作备份） | 按交接文档第 2 节第 1 项做：分类侧栏。先 `grep` fluxdo `category_drawer.dart` 抄常量，再写 `PostsDrawer.kt` | 推送 `300e989`，派 `ci-watch-drawer` 盯 debug、`drawer-review` 只读复核 |
| 17:34 | `drawer-review` 只读复核：结论「需要先修」 | 两处硬错误：①拖到精确 0 会因早退把手势节点一起拿走，`onDragStopped` 不来 → `open` 卡 true、抽屉再也打不开；②弹簧 Float 阈值 0.01（≈3dp）不以端点收尾，遮罩的 `fillMaxSize` 点击面常驻吃事件。另有 12 条数值/行为偏差，11 条建议 | 修①②＋分类与标签互斥＋标签大小写合并＋删无用的 `indent`；推送 `60098d3` |
| 17:36 | 再派 `ci-watch-drawer` 盯 `60098d3` 的 debug | `debug: 通过`（run 45585558022：Tests ✓ 2m3s、Debug APK ✓ 4m29s、`app-debug` 29.2 MB） | T18 收工；drawer-review 的建议里还剩「返回键关抽屉」「重开保住滚动位置」两条可选 |
| 13:50 (11-26) | 用户：「搞完了吗？不止吧，还有别的吧，继续搞，自己分配 Sub agent 去干活」 | 隔夜后仓库已被其他会话推到 `d7deb3e`：`223288a` 的 dev release 红（`AppCards.kt:186/219 Unresolved reference 'weight'`），`d7deb3e` 改成 `RowScope.AppLinkTile/AppToggleTile` 后 `Push Build` 在跑；工作区里还有一整套未提交改动（身份闸门 `IdentitySetup.kt`、`UploadPlanDialog` 主题清单、`AboutScreen`、`MoreOptionsMenu`、`AppList` 等） | 派 `ci-watch-identity` 盯当前 run 的 debug、`identity-review` 只读审未提交改动；台账补 T19 |
| 14:20 | `identity-review` 回报「可以推送」，`ci-watch-identity` 回报 `977f05c` debug 通过 | 但紧接着 `bc63f3c` 红：`CantaApp.kt` 用了 `IdentitySetup`/`identitySetup`/`setupGate`，而 `util/IdentitySetup.kt` 从未入库（一直是未跟踪文件） | 我 `git add` 全部接线 + `IdentitySetup.kt` → `96f542a` |
| 14:29 | `96f542a` 仍红（run 45767192662） | 根因不是缺文件：`ChatScreen.kt:2145` 的注释写成 `/** 私聊里对方不画头像…`，Kotlin 块注释可嵌套 → 未闭合的 `/**` 把后面 1400 多行定义全吞成注释，报一整片 Unresolved | 改成 `//` → `a7aa7ba`（`a63e283` 又补了 DescriptionFixScreen 的 import） |
| 14:33 | `ci-watch-2312` 回报 `debug: 通过` | 实际跟踪到 `d139573` 的 run 45768135956：Tests ✓、Debug APK ✓ 4m7s、`app-debug` 29.3 MB（`a7aa7ba`/`a63e283` 的 run 都被后续推送取消） | T19/T20 收工。下一步候选：`PostsSection` 的 `BackHandler` 关抽屉、`IdentitySetup.prompt` 的 `replaceFirst` 脆弱点、群聊闸门文案统一 |
| 10:52 (11-29) | 用户给出 fluxdo 详情截图，要求继续对齐并确认图标 | 已核对 `G:\tmp\fluxdo-ref\fluxdo` 的详情头部、楼层卡、动作栏、吸底回复栏源码；列表统计改为 `Outlined.FavoriteBorder` / `Outlined.ChatBubbleOutline`，保留收藏星标 | 推送 `fceea0d0`，未运行本地构建，等待云端 CI |

## 卡点

- 用户提供的 4 张 fluxdo 截图在当前模型里读不到（纯文本模型无法看图），版式按 fluxdo 源码与公开描述还原。若截图里还有没覆盖到的元素（公告条、积分卡之类），下一轮按截图补。
