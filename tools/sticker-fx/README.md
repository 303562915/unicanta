# 发送动效素材（sticker fx）

「发送一颗表情之后播一下」用的 18 段 mp4。素材本身**不进包**：转码后 3.1MB，放图床
`unicanta/fx/<id>.mp4`，发送后按需下载（见 `data/stickerfx/StickerFx.kt` 与
`ui/component/StickerEffectOverlay.android.kt`）。这份文件只记**怎么把原始素材变成图上那 18 个文件**。

## 原始素材

2026-12-06 那份「表情包交付」里的 `动效视频/`：18 段 HEVC、2K 方图（2160×1920 ~ 2256×2448）、
25–60fps、无音轨、合计 14.0MB。

## 转码

```powershell
$vf = 'scale=720:720:force_original_aspect_ratio=decrease,pad=720:720:(ow-iw)/2:(oh-ih)/2:black,eq=brightness=0.18:saturation=1.1'
ffmpeg -i "<原文件>" -vf $vf -c:v libx264 -profile:v high -level 4.0 -preset slow -crf 26 `
       -r 30 -pix_fmt yuv420p -an -movflags +faststart "<id>.mp4"
```

为什么是这套参数：

- **720×720 补边**：18 段里有的 1.125:1、有的 0.91:1，不补边的话客户端要么裁要么变形；
  统一成方图之后，界面上按 1:1 摆就永远不变形。
- **`eq=brightness=0.18:saturation=1.1` 压亮**：这几段是**黑底光效**，原片里相当一部分帧几乎全黑
  （比如默认的「续火花」，开头 0.3 秒整帧亮度只有 2/255）。压亮之后素材底色变成 `(50, 52, 49)`，
  光效一眼看得见——客户端用 `0xFF323431` 的深色卡片兜底，素材的四角跟卡片同色，不会出现
  「补边露出来」的灰边。**改这个亮度就要同步改客户端的卡片底色**（见
  `StickerEffectOverlay.android.kt` 的 `ClipBackdrop`）。压亮必须放在补边**之后**：先补黑边再压亮，
  整帧底色才均匀。
- **H.264 + yuv420p + no audio**：老机型也硬解得到（原素材是 HEVC，个别机器没有解码器）；
  这几段本来就没有音轨，`-an` 只是保证容器里也不写。
- **`-r 30`**：原素材 25/30/60fps 混着，60 那一段（晚安）白占一倍帧数。
- **`+faststart`**：moov 放前面，边下边播才有可能（客户端其实是下完再播，但这条不花什么钱）。

合计约 3.1MB，最大一段 430KB（元宵吉庆），最小 20KB（嗨 / 戳一戳）。

## 上传

```powershell
curl.exe -sS -X POST 'https://cloudflare-imgbed-erh.pages.dev/api/upload' `
  -H 'Referer: https://303562915.github.io/unicanta/' `
  -F 'uid=<图床 token，见 ImageBed.TOKEN>' `
  -F 'fileName=<id>.mp4' -F 'folder=unicanta/fx' -F 'overwrite=1' `
  -F 'file=@<id>.mp4;type=video/mp4'
```

目录用 ASCII（`unicanta/fx`）：文件名本身就是 URL 的一部分，中文目录要多一层百分号编码。

## id 对照

| 原文件 | id | 秒 | KB |
|---|---|---|---|
| 嗨 - sayhi1 | `sayhi` | 1.45 | 20 |
| 戳一戳 - chuochuo | `chuochuo` | 1.60 | 27 |
| 早上好 - sun | `zaoshang` | 2.50 | 66 |
| 晚上好 - star | `wanshang` | 2.00 | 71 |
| 早点睡 - moon | `zaodian` | 2.50 | 63 |
| 晚安 - output | `wanan` | 3.02 | 87 |
| 续火花 - fire | `fire` | 2.50 | 95 |
| 元宵吉庆_5 | `yuanxiao` | 3.54 | 429 |
| 劳动威风_5 | `laodong` | 3.01 | 189 |
| 纸鸢寄思_5 | `zhiyuan` | 4.42 | 335 |
| 绝代风华_5 | `juedai` | 4.01 | 306 |
| 龙舟载福_9 | `longzhou` | 3.35 | 200 |
| 甜甜童年-喜羊羊糖画v2.5_9 | `tanghua_xiyangyang` | 3.35 | 186 |
| 甜甜童年-小马糖画v2_5 | `tanghua_xiaoma` | 3.35 | 227 |
| 甜甜童年-杀马特糖画v2_5 | `tanghua_shamate` | 3.35 | 190 |
| 甜甜童年-灰太狼糖画v2_6 | `tanghua_huitailang` | 3.35 | 161 |
| 甜甜童年-熊猫糖画v2_5 | `tanghua_xiongmao` | 3.35 | 194 |
| 甜甜童年-龙糖画v2_5 | `tanghua_long` | 3.35 | 292 |

表情 → 动效的对应在 `StickerFx.byEmotion` 里：只有名字对得上的 5 段（戳一戳 / 嗨 / 灰太狼 /
喜羊羊 / 杀马特）和太阳、月亮两颗对上了，其余走默认 `fire`。节日与糖画那 11 段留在
`StickerFx.ALL` 里，要按分类接上时只改那张表。
