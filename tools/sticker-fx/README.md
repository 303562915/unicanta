# 发送动效素材（sticker fx）

「发送一颗表情之后动那几下」用的素材。**客户端现在不做视频播放**：动效做在**这条表情消息自己**上
（发送成功之后弹一下、带点回弹、动完落定，见 `ChatScreen` 里 `ChatBubble` 的 `animateSticker`）。
这份文件只记两件事：18 段视频当初怎么来的、现在放在哪。

## 为什么视频没接上

需求里那份「动效视频」是**黑底光效**（yuv420p、四角纯黑、1.5–4.4 秒）。放在聊天页上播，要么
叠一层黑底盖住整页，要么黑底在浅色页面上成一个黑方块——用户实测就是「发个表情整页全黑、看不到
动效」。而真正要的是**表情本身动一下**，所以改成了消息自身动画，视频只留作备用素材：以后要按
表情配视频时，读素材的目录和 id 表都在下面，不用重新找。

## 素材在哪

18 段已传图床：`https://cloudflare-imgbed-erh.pages.dev/file/unicanta/fx/<id>.mp4`，
目录 `unicanta/fx`，公开免鉴权。原素材 14MB（HEVC、2K），压成 720×720 的 H.264 后共 3.1MB。

## 转码（备用）

```powershell
$vf = 'scale=720:720:force_original_aspect_ratio=decrease,pad=720:720:(ow-iw)/2:(oh-ih)/2:black,eq=brightness=0.18:saturation=1.1'
ffmpeg -i "<原文件>" -vf $vf -c:v libx264 -profile:v high -level 4.0 -preset slow -crf 26 `
       -r 30 -pix_fmt yuv420p -an -movflags +faststart "<id>.mp4"
```

`eq=brightness=0.18` 把黑底压成 `(50, 52, 49)` 的灰，光效才看得见；补边必须放在压亮**之后**，
整帧底色才均匀。

## id 对照

| 原文件 | id |
|---|---|
| 嗨 - sayhi1 | `sayhi` |
| 戳一戳 - chuochuo | `chuochuo` |
| 早上好 - sun | `zaoshang` |
| 晚上好 - star | `wanshang` |
| 早点睡 - moon | `zaodian` |
| 晚安 - output | `wanan` |
| 续火花 - fire | `fire` |
| 元宵吉庆_5 | `yuanxiao` |
| 劳动威风_5 | `laodong` |
| 纸鸢寄思_5 | `zhiyuan` |
| 绝代风华_5 | `juedai` |
| 龙舟载福_9 | `longzhou` |
| 甜甜童年-喜羊羊糖画v2.5_9 | `tanghua_xiyangyang` |
| 甜甜童年-小马糖画v2_5 | `tanghua_xiaoma` |
| 甜甜童年-杀马特糖画v2_5 | `tanghua_shamate` |
| 甜甜童年-灰太狼糖画v2_6 | `tanghua_huitailang` |
| 甜甜童年-熊猫糖画v2_5 | `tanghua_xiongmao` |
| 甜甜童年-龙糖画v2_5 | `tanghua_long` |
