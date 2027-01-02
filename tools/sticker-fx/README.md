# 发送动效素材（sticker fx）

「发送一颗表情之后动那几下」用的素材，全部放在图床上，**不进包**。客户端把这套透明帧叠在
那条表情消息上按 10fps 播一遍（见 `composeApp/.../ui/component/StickerFxLayer.android.kt`）。

## 素材在哪

```
https://cloudflare-imgbed-erh.pages.dev/file/unicanta/fx/<id>/manifest.json   # {"fps":10,"frames":N}
https://cloudflare-imgbed-erh.pages.dev/file/unicanta/fx/<id>/f000.png ... fNN.png
```

18 套、共 535 帧，合计约 9.4MB。读是公开免鉴权直链，客户端只带 `Referer`。

## 为什么不放 mp4

18 段原素材是 **HEVC 黑底光效**（14MB）。在手机上播只有两种结局：铺黑底（整页变黑，用户实测
就是"发个表情屏幕全黑"）或者带 alpha 的解码器（各家支持参差）。所以离线转成**带透明通道的
PNG 帧**，黑底在转码时就抠成透明，客户端只是把一串图按 10fps 贴上去——不需要播放器，
任何平台表现一致。

## 转码

```powershell
$vf = 'fps=10,scale=160:160:force_original_aspect_ratio=decrease,pad=160:160:(ow-iw)/2:(oh-ih)/2:black,colorkey=0x000000:0.32:0.12,format=rgba'
ffmpeg -i "<原文件>" -vf $vf "<id>/f%03d.png"
```

- `fps=10`：和 `StickerFx.FPS` 对齐，改一处改两处。
- 160×160 补边：原素材 1.125:1 与 0.91:1 混着，不补边客户端要么裁要么变形。
- `colorkey` 把纯黑抠成透明（相似度 0.32、平滑 0.12）；太松会把光效边缘也抠掉。
- **不要**在这里加 `eq=brightness`：提亮之后底色变灰，colorkey 认不出，会在画面上留一圈灰边。

## 上传

```powershell
curl.exe -sS -X POST 'https://cloudflare-imgbed-erh.pages.dev/api/upload' `
  -H 'Referer: https://303562915.github.io/unicanta/' `
  -F 'uid=<图床 token，见 ImageBed.TOKEN>' -F 'fileName=<文件名>' -F 'folder=unicanta/fx/<id>' `
  -F 'overwrite=1' -F 'file=@<文件>'
```

## id 对照

| 原文件 | id | 帧数 |
|---|---|---|
| 嗨 - sayhi1 | `sayhi` | 14 |
| 戳一戳 - chuochuo | `chuochuo` | 16 |
| 早上好 - sun | `zaoshang` | 25 |
| 晚上好 - star | `wanshang` | 20 |
| 早点睡 - moon | `zaodian` | 25 |
| 晚安 - output | `wanan` | 30 |
| 续火花 - fire（默认） | `fire` | 25 |
| 元宵吉庆_5 | `yuanxiao` | 35 |
| 劳动威风_5 | `laodong` | 30 |
| 纸鸢寄思_5 | `zhiyuan` | 44 |
| 绝代风华_5 | `juedai` | 40 |
| 龙舟载福_9 | `longzhou` | 33 |
| 甜甜童年-喜羊羊糖画v2.5_9 | `tanghua_xiyangyang` | 33 |
| 甜甜童年-小马糖画v2_5 | `tanghua_xiaoma` | 33 |
| 甜甜童年-杀马特糖画v2_5 | `tanghua_shamate` | 33 |
| 甜甜童年-灰太狼糖画v2_6 | `tanghua_huitailang` | 33 |
| 甜甜童年-熊猫糖画v2_5 | `tanghua_xiongmao` | 33 |
| 甜甜童年-龙糖画v2_5 | `tanghua_long` | 33 |

## 表情 → 动效

`StickerFx.byEmotion`：能对上名字的 5 段（戳一戳 / 嗨起来 / 灰太狼 / 喜羊羊 / 杀马特）加太阳、
月亮两颗；其余走默认的「续火花」。节日与糖画那 11 段留在 `StickerFx.ALL` 里，要按分类接上时
只改那张表。

原 mp4 也还在图床上（`unicanta/fx/<id>.mp4`），只是客户端不再播放它们。
