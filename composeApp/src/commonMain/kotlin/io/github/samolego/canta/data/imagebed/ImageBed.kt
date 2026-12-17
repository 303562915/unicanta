package io.github.samolego.canta.data.imagebed

import kotlin.random.Random
import org.kotlincrypto.hash.sha2.SHA256

/**
 * 图片放在哪儿、地址怎么拼：一个自建的 Cloudflare ImageBed（就是 `cloudflare-imgbed` 那套的部署）。
 *
 * 为什么不用 Supabase storage 了：那个 bucket 跟着 Supabase 走，读一张图要带上 `apikey`，还得先在
 * 库里存"对象路径"，客户端再拼出 `.../storage/v1/object/chat-images/<路径>`。图床的读是**公开免鉴权**
 * 的直链，消息里可以直接存网址，别的地方（网页版、分享出去的一段文本）也能拿去用。
 *
 * 接口细节照 `cloudflare-imgbed/对接文档.md`（那份仓库只读，别按这里改它）：
 *  * 上传 `POST [UPLOAD_URL]`，`multipart/form-data`，字段 `file`（必须带文件名）、`uid`、`fileName`、
 *    `folder`、`overwrite`。**`folder` 优先**：同时给了 `fileName` 里的目录也只用文件名那一截。
 *    重名默认 409（`overwrite=0`）。
 *  * 成功回 `{"code":0,"id":"...","url":"https://.../file/...","size":...}`；失败是 4xx/5xx + `{"code":1,"msg":"..."}`。
 *  * 读图 `GET [BASE_URL]/file/<id>`，免鉴权。
 *
 * 这里只放**协议常量与拼装**（地址、目录、上限、请求体编码），发请求的那一半在
 * `SocialRepository.uploadChatImageToImageBed`——它已经有 HttpClient 和 JSON 解析器，不必为一个上传
 * 再养一个客户端。
 */
object ImageBed {
    /** 图床的根。 */
    const val BASE_URL = "https://cloudflare-imgbed-erh.pages.dev"

    /** 上传入口；拼在 [BASE_URL] 上。 */
    const val UPLOAD_URL = "$BASE_URL/api/upload"

    /**
     * 上传用的 Token（`uid` 字段）。写死在这里是因为它就是个上传权限的匿名 Token，没有用户身份；
     * 换 Token 只改这一行。
     */
    const val TOKEN = "imgbed_a9ca1aaf9b3ada8ef67725bc04122824f1db3123dc4a5b46434f1fad2c24cb20"

    /**
     * 请求图床时带上的 `Referer`。
     *
     * 图床的读是**公开免鉴权**的直链，被外站直接引用时图床也照样服侍，一个请求都不少花。
     * 这一行是给将来「只认自家来源」的规则铺路：客户端所有直接读到图床的请求（头像、正文图、
     * 聊天图）都带同一个值，等新版本覆盖率够了，在 Cloudflare 那边按 `Referer` 加一条规则就能
     * 把外链盗用挡在 Functions 之外（挡掉的是**请求数**，不是流量）。
     *
     * 现在只带不校验：老客户端不带也不会被拒，图床侧规则在覆盖率到 90% 之前别开。
     * 落地步骤见仓库本地笔记 `ops-notes/cloudflare-workers-pages-limit.md`。
     */
    const val REFERER = "https://303562915.github.io/unicanta/"

    /** 所有东西都在这个根目录下面，图床后台一眼能认出哪些是本 app 传的。 */
    const val ROOT = "unicanta"

    /**
     * 头像的目录。
     *
     * 传成 `[AVATAR_FOLDER]/<owner>.jpg`（见 [avatarId]），**覆盖式写**：同一个人重传就是换头像，
     * 不生成新名字——设置里存的是这条直链，名字一变那个地址就 404 了。
     * owner 是纯数字，不用编码。
     */
    const val AVATAR_FOLDER = "$ROOT/头像"

    /**
     * 聊天图片的目录；每个会话再分一层（[chatImageId]），这样清一个会话的图不用扫全库。
     */
    const val CHAT_FOLDER = "$ROOT/群聊"

    /** 评论区图片的目录：独立放在 `unicanta/评论` 下面，和头像、群聊图分开。 */
    const val COMMENT_FOLDER = "$ROOT/评论"

    /**
     * 群头像的目录。
     *
     * 传成 `[GROUP_AVATAR_FOLDER]/<会话号>-<时间戳>-<随机数>.jpg`（见 [groupAvatarNewId]）。
     *
     * **2026-11-28 之前是 `<会话号>.jpg` 覆盖式写**，配合写死在这里的上传 token，等于任何人按会话号
     * 就能把任何群的头像换掉（对象名能推、token 在 APK 里、还带 `overwrite=1`）。现在改成每次上传
     * 都是一个新对象名，地址由后端 `group_set_avatar` 存进 `conversations.avatar`、只有群主能写；
     * 旧的固定名不再被任何地方引用。
     */
    const val GROUP_AVATAR_FOLDER = "$ROOT/群头像"

    /**
     * 单张聊天图的上限：6 兆（6 MiB = 6_291_456 字节）。
     *
     * 图床自己没有这个限制（单请求 100MB），这是**我们自己的产品规则**，而这条线的作用是
     * **决定"压不压"**，不是"压到多小"：
     *
     * - **没超上限：原字节直传**，一次解码、一次重编码都不做。截图（PNG，1080×2400 常见
     *   1.5～4MB）以前被无条件降采样 + 转 JPEG，字边全是毛刺——这是 2.5MB 那版最被诟病的地方。
     * - **超了上限：才交给 `CantaPlatform.compressImage`**，压不下来就不发，不硬塞一张大图。
     *
     * 6MB 是按"手机直出照片 + 高分辨率截图"定的：常见的相机原图（3～6MB）和大部分截图都落在
     * 线内，等于完全不动它们。真正要压的是十几兆的超清照片和长截图。
     */
    const val MAX_BYTES = 6 * 1024 * 1024

    /**
     * 头像的体积上限：200 KiB。
     *
     * 头像最后画的是一个 96dp 的圆（3 倍屏也就 288 像素），200KB 已经比"足够清楚"多出好几倍；
     * 再往上只是白花流量和图床空间。裁剪 + 压缩由平台层做（`CantaPlatform.compressAvatar`）。
     */
    const val AVATAR_MAX_BYTES = 204_800

    /**
     * 头像的体积下限：20 KiB。
     *
     * 这不是硬性要求，是一条"别压过头"的线：256×256 的图如果只剩几 KB，圆里就会出色块。
     * 但纯色、插画这类图本来就只有几 KB，不必为了凑体积把质量调上去——所以平台层压到
     * [AVATAR_MAX_BYTES] 以内就收工，不会回头再加质量。
     */
    const val AVATAR_MIN_BYTES = 20_480

    /**
     * 裁剪预览图的上限：长边 ≤2048、≤400 KiB（由 `CantaPlatform.compressImage` 压出来）。
     *
     * 换头像时先把原图缩成这一份再摆裁剪框：原图可能两千万像素，直接解成位图要几十 MB，低端机会闪退；
     * 而裁剪只需要"看得清挪到哪儿了"。**真正下刀的是原图**，预览只用来量比例。
     */
    const val AVATAR_PREVIEW_BYTES = 409_600

    /** [id] 的公开地址。读图不需要任何鉴权。 */
    fun fileUrl(id: String): String = "$BASE_URL/file/" + encodePath(id.trimStart('/'))

    /** 内容指纹：同一张图（字节相同）在任何设备上得到同一个文件名。 */
    fun sha256Hex(bytes: ByteArray): String =
        SHA256().digest(bytes).joinToString("") { byte ->
            val value = byte.toInt() and 0xFF
            "0123456789abcdef"[value shr 4].toString() + "0123456789abcdef"[value and 0xF]
        }

    /**
     * 这些字节能不能原样直传——判断只看文件头，不解码。
     *
     * 直传的前提是"所有客户端都画得出来"：JPEG / PNG / GIF / WebP 浏览器和安卓都认得，可以
     * 一个字不动地发出去（截图就是这样保住清晰的，PNG 转一次 JPEG 字就毛了）。
     *
     * **HEIC/HEIF 不行**：它是 iPhone 和一些安卓相机的默认格式，网页端和低版本安卓解不开，
     * 原样发出去就是"别人点开是一张破图"。这类只能走 [MAX_BYTES] 那条压缩路，压成 JPEG 再发。
     * 认识不出来的格式同样按"不可直传"处理——宁可多压一次，也不要发一张别人打不开的图。
     */
    fun isWebReadable(bytes: ByteArray): Boolean {
        fun at(index: Int): Int = if (index < bytes.size) bytes[index].toInt() and 0xFF else -1
        fun tag(offset: Int, text: String): Boolean = text.indices.all { at(offset + it) == text[it].code }

        return when {
            at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF -> true // JPEG
            at(0) == 0x89 && tag(1, "PNG") -> true // PNG（截图）
            tag(0, "GIF8") -> true // GIF
            tag(0, "RIFF") && tag(8, "WEBP") -> true // WebP
            else -> false
        }
    }

    /**
     * 上传时该报的 MIME，同样只看文件头。
     *
     * 以前这条路固定写 `image/jpeg`，因为出去的字节一定是重编码过的 JPEG。现在线内的图原字节
     * 直传，手机截图就是 PNG——再按 jpeg 标，等于对 CDN 说假话：带 `X-Content-Type-Options:
     * nosniff` 的响应会让浏览器拒绝渲染，用户看到的就是一张打不开的图。
     */
    fun contentTypeOf(bytes: ByteArray): String {
        fun at(index: Int): Int = if (index < bytes.size) bytes[index].toInt() and 0xFF else -1
        fun tag(offset: Int, text: String): Boolean = text.indices.all { at(offset + it) == text[it].code }

        return when {
            at(0) == 0x89 && tag(1, "PNG") -> "image/png"
            tag(0, "GIF8") -> "image/gif"
            tag(0, "RIFF") && tag(8, "WEBP") -> "image/webp"
            else -> "image/jpeg"
        }
    }

    /**
     * 聊天图片按会话和北京时间日期分目录；私聊再按对方账号分目录，同一天的相同内容使用同一个
     * SHA-256 文件名。
     */
    fun chatImageId(conversationId: Long, day: String, digest: String, peerAccount: String? = null): String =
        if (peerAccount == null) "$CHAT_FOLDER/$conversationId/$day/$digest.jpg"
        else "$ROOT/私聊/$peerAccount/$day/$digest.jpg"

    /**
     * 是不是本项目图床里"同一天、同内容"的那张图。
     *
     * 只比日期目录和文件名，不比会话目录：字节相同就是同一张图，换个会话再发一次直接用
     * 已有链接（这正是去重要达到的效果）。升级前那批随机文件名对不上，自然不会被误认。
     */
    fun isChatImageOf(url: String, conversationId: Long, digest: String, peerAccount: String? = null): Boolean {
        val normalized = percentEscape.replace(url) { it.value.uppercase() }
        val base = BASE_URL + "/file/"
        if (!normalized.startsWith(base)) return false
        val parts = normalized.removePrefix(base).split('/')
        if (parts.size < 3) return false
        return chatImageDay.matches(parts[parts.size - 2]) && parts.last() == "$digest.jpg"
    }

    private val chatImageDay = Regex("""\d{4}-\d{2}-\d{2}""")
    private val percentEscape = Regex("%[0-9a-fA-F]{2}")

    /**
     * 头像的 id：`unicanta/头像/<owner>.jpg`，**[owner] 一个人一个名字**。
     *
     * 聊天图按内容复用且不覆盖，头像则是"重传就是换一张"。名字固定，所以上传时必须带 `overwrite=1`（见
     * `SocialRepository.uploadAvatar`），否则图床会拿 409 把第二次上传挡回去。
     */
    fun avatarId(owner: String): String = "$AVATAR_FOLDER/${owner.trim()}.jpg"

    /**
     * 群头像的 id：`unicanta/群头像/<会话号>-<时间戳>-<随机数>.jpg`，**换一次落一个新对象**。
     *
     * 和 [avatarId] 相反，这里刻意不做"固定名 + 覆盖"：固定名能被任何人按会话号推出来，
     * 而上传 token 是写死在客户端里的匿名 token，覆盖式写就等于"谁都能换任何群的头像"。
     * 名字每次都不一样，旧对象留着也无害（没人引用它），地址由 `group_set_avatar` 存进库。
     */
    fun groupAvatarNewId(conversationId: Long, stamp: Long, salt: Int): String =
        "$GROUP_AVATAR_FOLDER/$conversationId-$stamp-$salt.jpg"

    /** [id] 里目录那一段（没有目录就是空串）。上传时要单独交给 `folder` 字段。 */
    fun folderOf(id: String): String = id.substringBeforeLast('/', "")

    /** [id] 里文件名那一段。 */
    fun fileNameOf(id: String): String = id.substringAfterLast('/')

    /** 一次请求用的 multipart 分隔串。 */
    fun newBoundary(): String = "----Unicanta" + Random.nextInt(Int.MAX_VALUE).toString(16)

    /**
     * 手工拼一个 `multipart/form-data` 请求体，交给 Ktor 当普通 `ByteArray` 发出去。
     *
     * 不用 Ktor 的 `MultiPartFormDataContent` 是有意的：那个东西要靠 `formData {}` 那一组 builder，
     * 拼出来的边界和文件名编码在这里看不见、也没法只靠读代码确认；这份仓库又不能在本地构建，
     * 出问题只能去翻 CI 日志。二十行字节拼接换来的是"字节长什么样，读一遍就知道"。
     *
     * 文件名只用 ASCII（`1699-314.jpg`），目录（可能带中文，如 `unicanta/群聊/12`）走 `folder` 字段——表单
     * 值按 UTF-8 原样写进请求体，不需要 RFC 5987 那套编码，图床那边解出来就是对的。
     *
     * 字段顺序：先普通字段，`file` 放最后（有的服务端读到 file 就开始写盘，前面缺字段就白写了）。
     */
    fun multipartBody(
        boundary: String,
        fields: List<Pair<String, String>>,
        fileName: String,
        contentType: String,
        bytes: ByteArray,
    ): ByteArray {
        val dash = "--"
        val crlf = "\r\n"
        val head = buildString {
            for ((name, value) in fields) {
                append(dash).append(boundary).append(crlf)
                append("Content-Disposition: form-data; name=\"").append(name).append('"').append(crlf)
                append(crlf).append(value).append(crlf)
            }
            append(dash).append(boundary).append(crlf)
            append("Content-Disposition: form-data; name=\"file\"; filename=\"")
                .append(fileName).append('"').append(crlf)
            append("Content-Type: ").append(contentType).append(crlf)
            append(crlf)
        }
        val tail = crlf + dash + boundary + dash + crlf
        val headBytes = head.encodeToByteArray()
        val tailBytes = tail.encodeToByteArray()
        val body = ByteArray(headBytes.size + bytes.size + tailBytes.size)
        headBytes.copyInto(body, 0)
        bytes.copyInto(body, headBytes.size)
        tailBytes.copyInto(body, headBytes.size + bytes.size)
        return body
    }

    /**
     * 路径按 URL 的规矩编码：只留 unreserved（字母、数字、`-._~`）和 `/`，其余按 UTF-8 逐字节写成
     * `%XX`。图床回的 `url` 本来就是编码好的，这一层是它没回 `url` 时的兜底（中文目录不编码就是
     * 一个非法 URL，Ktor 那边可能直接抛）。
     */
    private fun encodePath(path: String): String {
        val hex = "0123456789ABCDEF"
        return buildString(path.length + 16) {
            for (ch in path) {
                if (ch == '/' || ch == '-' || ch == '.' || ch == '_' || ch == '~' ||
                    (ch.code < 128 && ch.isLetterOrDigit())
                ) {
                    append(ch)
                } else {
                    for (byte in ch.toString().encodeToByteArray()) {
                        val value = byte.toInt()
                        append('%').append(hex[(value shr 4) and 0xF]).append(hex[value and 0xF])
                    }
                }
            }
        }
    }
}
