package io.github.samolego.canta.util

/**
 * The share code of one community plan: `CANTA-PLAN-<id>-<check>`.
 *
 * A plan can be handed to someone else without a link, an account or a server call: sharing copies
 * the code to the clipboard, and the receiver's app reads the clipboard at launch, recognises the
 * code and opens that plan. The last four characters are a checksum of the id, so a code copied
 * half-way, or a random sentence that happens to contain the prefix, is rejected instead of opening
 * plan number whatever-the-digits-were.
 *
 * The code is found *inside* a longer text on purpose: the share sheet sends a sentence with the
 * plan's name in it, and only the code part matters.
 */
object ShareCode {

    /** What every code starts with; the app looks for this before it parses anything. */
    const val PREFIX: String = "CANTA-PLAN-"

    /** `CANTA-PLAN-1234-0A1B`, with the checksum in upper-case hex. */
    private val PATTERN = Regex(
        pattern = PREFIX.replace("-", "\\-") + "(\\d{1,18})-([0-9A-F]{4})",
        option = RegexOption.IGNORE_CASE,
    )

    /** The code of plan [planId], e.g. `CANTA-PLAN-42-1A2B`. */
    fun of(planId: Long): String = "$PREFIX$planId-${checksumOf(planId)}"

    /**
     * The share message: the plan's name and the phone it was proven on for the reader, the code
     * for the app. Empty when [planId] is not a plan id, so a caller never copies a code that would
     * not resolve.
     *
     * [device] is the plan's own device line ("Redmi K70 · HyperOS 2"), not the reader's: the same
     * plan sold as "safe on my phone" is a different claim on somebody else's, and the receiver has
     * to be able to see whose phone it was before opening anything. It is optional because old rows
     * carry no device at all, and a blank one must not leave a dangling separator in the message.
     */
    fun message(planId: Long, title: String = "", device: String = ""): String {
        if (planId <= 0) return ""
        val code = of(planId)
        val name = title.trim()
        val phone = device.trim()
        val headline = when {
            name.isNotEmpty() && phone.isNotEmpty() -> "Canta 方案「$name」｜$phone"
            name.isNotEmpty() -> "Canta 方案「$name」"
            phone.isNotEmpty() -> "Canta 方案（$phone）"
            else -> ""
        }
        return if (headline.isEmpty()) {
            "$code\n打开 Canta 会自动识别这段分享码。"
        } else {
            "$headline\n分享码：$code\n打开 Canta 会自动识别剪贴板里的分享码。"
        }
    }

    /** The plan id inside [text], or null when it holds no valid code. */
    fun parse(text: String?): Long? {
        val raw = text ?: return null
        if (!raw.contains(PREFIX, ignoreCase = true)) return null
        val match = PATTERN.find(raw) ?: return null
        val planId = match.groupValues[1].toLongOrNull() ?: return null
        if (planId <= 0) return null
        val check = match.groupValues[2].uppercase()
        return planId.takeIf { checksumOf(it) == check }
    }

    /** True when [text] carries a valid share code, i.e. [parse] would open something. */
    fun isCode(text: String?): Boolean = parse(text) != null

    /** 已处理记录里时间戳与正文之间的分隔符；剪贴板正文的换行是 `\n`，`\r` 不会混进来。 */
    private const val RECORD_SEPARATOR = '\r'

    /** 已处理记录里最多保留多少字正文（与 `CantaSettings` 那边同一个上限）。 */
    private const val MAX_RECORDED_CHARS = 2000

    /**
     * 把这一次处理过的剪贴板内容记成一行：`<stamp>\r<正文>`。
     *
     * [stamp] 是剪贴板内容的时间戳（平台拿不到就是 0）。为什么要它：判断「同一份内容」和
     * 「同一段文字」不是一回事——同一段文字被重新复制一次，人期待它再打开；同一份内容在冷启动、
     * 回到前台、界面重组后被重复读到，则什么都不该发生。只有时间戳能区分这两种情况。
     */
    fun consumedRecord(stamp: Long, text: String): String =
        "$stamp$RECORD_SEPARATOR${text.take(MAX_RECORDED_CHARS)}"

    /**
     * [text] 是不是已经在 [record] 里处理过。
     *
     * **只比正文**：逐字相同就是同一段内容，已经打开过，不再打开。这样判据不依赖剪贴板时间戳，
     * 也就不会被"戳读不出来"或"戳每次读都不一样"的机型拖成反复打开。换一段文字（哪怕指向同一个
     * 方案）算新的复制，仍然打开。
     *
     * 记录格式里那个时间戳照旧写着（以后要区分"同文再复制"时有据可查），但这一版按"一次"处理。
     * 老格式记录（只存了正文、没有分隔符）同样适用。
     */
    fun alreadyConsumed(record: String, text: String): Boolean {
        if (record.isEmpty()) return false
        val at = record.indexOf(RECORD_SEPARATOR)
        val storedText = if (at > 0) record.substring(at + 1) else record
        return storedText == text.take(MAX_RECORDED_CHARS)
    }

    /**
     * Four upper-case hex characters derived from [planId]: FNV-1a over its digits, folded to 16
     * bits. Written out by hand instead of using `hashCode()`, because that differs between the
     * platforms this app ships on and a code made on Android has to open on the desktop.
     */
    fun checksumOf(planId: Long): String {
        var hash = 0x811C9DC5.toInt()
        planId.toString().forEach { char ->
            hash = hash xor char.code
            hash *= 16777619
        }
        val folded = (hash ushr 16 xor hash) and 0xFFFF
        return folded.toString(16).uppercase().padStart(4, '0')
    }
}
