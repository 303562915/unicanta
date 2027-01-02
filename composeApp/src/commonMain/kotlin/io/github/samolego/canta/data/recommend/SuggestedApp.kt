package io.github.samolego.canta.data.recommend

import kotlinx.serialization.Serializable

/**
 * One app the community proposed for the recommendations page, and how the votes stand.
 *
 * The shipped catalog is written by the maintainers; this is the other half — anybody can put an
 * app up, as long as it is open source and lives on GitHub, and everybody else votes on whether it
 * belongs. It needs at least [needed] agreeing votes and an agree rate of [shareNeeded]:
 * ten agrees and two disagrees pass; ten agrees and three disagrees do not.
 * Until both hold, the entry waits with its counts showing.
 *
 * @param url the GitHub project page, normalized by [githubProjectUrl]; the backend refuses
 *   anything else, because "open source and on GitHub" is the only thing this list promises.
 */
@Serializable
data class SuggestedApp(
    /** The entry's own id; 0 when the server did not send one. */
    val id: Long = 0L,
    val name: String = "",
    val url: String = "",
    /** One of [Recommendations.CATEGORIES]; an unknown key is shown under its own name. */
    val category: String = "",
    val summary: String = "",
    val license: String = "",
    /**
     * 这条上榜后的图标：图床直链（`https://…/file/unicanta/推荐图标/x.png`），空串 = 没有图，
     * 退回 [tileMark] 那个色块。后端按条维护（见 `recommend_suggestions.icon`），提交者不填。
     */
    val icon: String = "",
    /** The display name it was filed under. */
    val author: String = "",
    /** The identity number behind [author]: what "mine" and one pending entry are keyed on. */
    val authorId: String = "",
    val createdAt: String = "",
    /** Votes saying the app belongs on the page. */
    val agrees: Int = 0,
    /** Votes saying it does not. */
    val disagrees: Int = 0,
    /** How this install voted: true 认同, false 不认同, null while it did not vote. */
    val mine: Boolean? = null,
    /** True once the entry cleared the rule and joined the page. */
    val applied: Boolean = false,
    /** Agreeing votes needed before it can join; the backend's number, not a guess. */
    val needed: Int = VOTES_NEEDED,
    /** Share of all votes that has to agree; the backend's number, not a guess. */
    val shareNeeded: Float = SHARE_NEEDED,
    /**
     * 当前查看者的 `mine` 是否由服务端（带 token 的边缘读）明确给出。
     * false = 旧边缘 / 公开静态快照缺这一格，客户端继续按本机记忆叠加。
     */
    val mineKnown: Boolean = false,
    /** 由推荐目录统计接口补充的真实最新 release tag。 */
    val latestVersion: String? = null,
    /** 最新 tag 是否预发布版。 */
    val latestPrerelease: Boolean = false,
    /** 本应用完成下载的累计计数。 */
    val downloadCount: Long? = null,
) {
    val votes: Int get() = agrees + disagrees

    /** Share of the votes that agree, null while nobody voted. */
    val share: Float? get() = if (votes == 0) null else agrees.toFloat() / votes

    /** True when the counts here are enough for the entry to be shown as part of the page. */
    val satisfied: Boolean get() = agrees >= needed && (share ?: 0f) >= shareNeeded

    /** Agreeing votes still missing; disagreeing votes never fill this minimum. */
    val missingVotes: Int get() = (needed - agrees).coerceAtLeast(0)

    /**
     * 点击投票后的即时状态：先把颜色和票数改掉，网络回来后再以服务端数字为准。
     * 换边时会把旧方向那一票减掉，避免只加不减。
     */
    fun optimisticVote(agree: Boolean): SuggestedApp {
        if (mine == agree) return this
        var nextAgrees = agrees
        var nextDisagrees = disagrees
        when (mine) {
            true -> nextAgrees = (nextAgrees - 1).coerceAtLeast(0)
            false -> nextDisagrees = (nextDisagrees - 1).coerceAtLeast(0)
            null -> Unit
        }
        if (agree) nextAgrees += 1 else nextDisagrees += 1
        return copy(
            agrees = nextAgrees,
            disagrees = nextDisagrees,
            mine = agree,
        )
    }

    /** The letter drawn in the icon tile, the same stand-in the shipped entries use. */
    val tileMark: String get() = name.trim().take(1).ifBlank { "?" }

    companion object {
        /** Minimum agreeing votes before an entry can join the page. */
        const val VOTES_NEEDED = 10

        /** Agreeing votes divided by all votes, inclusive of the 80% boundary. */
        const val SHARE_NEEDED = 0.8f
    }
}

/** 最近一次推荐列表拉到的已上榜社区条目；分享集用它判断「待通过」是否已经转正。 */
object ApprovedSuggestionsCache {
    private var rows: List<SuggestedApp> = emptyList()

    fun update(all: List<SuggestedApp>) {
        rows = all.filter { it.applied }
    }

    fun current(): List<SuggestedApp> = rows
}

fun rememberSuggestedApps(rows: List<SuggestedApp>?): List<SuggestedApp>? {
    if (rows != null) ApprovedSuggestionsCache.update(rows)
    return rows
}

/** What the backend answered after one vote: the fresh counts and whether the entry now stands. */
data class SuggestedAppVote(
    val agrees: Int = 0,
    val disagrees: Int = 0,
    val applied: Boolean = false,
) {
    val votes: Int get() = agrees + disagrees
}

/**
 * 这条上榜跟我有没有关系：**我提的**，或者**我投过票的**。
 *
 * 社区里别人提、别人投的东西上了精选，对我来说和一条陌生广告没有区别——提醒我一次，我就得
 * 点进去确认一次"这跟我有关吗"。只有参与过的条目才值得叫一声。
 *
 * [viewer] 是这台手机的身份（认出来的号码，认不出来时是 token）。空串表示"没有身份"，
 * 那时只有投过票（[mine] 非空）的算数——没有身份也就提不了、投不了，等于什么都不推。
 */
fun SuggestedApp.concernsMe(viewer: String): Boolean =
    (viewer.isNotEmpty() && authorId == viewer) || mine != null

/**
 * 「与我有关的那些上榜」的指纹：`applied:3,7`，升序。
 *
 * 只记 id、只记与我有关的那些，不记票数。这是红点的全部定义：别人的每一票都要算消息的话，
 * 红点等于常亮——那条东西既不是你投的、也没上榜，来了三票和你没有一点关系。
 *
 * 空串表示「从没看过」；只带前缀（`applied:`）表示「看过，当时一条与我有关的都没有上榜」。
 * 两者不同：后者之后有人上榜就该亮。
 */
fun appliedQueueFingerprint(apps: List<SuggestedApp>, viewer: String): String =
    APPLIED_PREFIX + apps.asSequence()
        .filter { it.applied && it.concernsMe(viewer) }
        .map { it.id }
        .sorted()
        .joinToString(",")

/** 指纹前缀。升级前存的是 `id:认同:不认同` 或 `empty`，对不上一律当没看过。 */
private const val APPLIED_PREFIX = "applied:"

/**
 * 自 [seen] 之后，**与我有关的**条目里新上榜的个数。
 *
 * [seen] 为空、或者不是 [appliedQueueFingerprint] 写出来的格式（老版本留下来的指纹）时返回 0：
 * 换一个版本不该换来一次「历史全算新」的红点。
 */
fun newAppliedSince(seen: String, apps: List<SuggestedApp>, viewer: String): Int {
    if (!seen.startsWith(APPLIED_PREFIX)) return 0
    val before = seen.removePrefix(APPLIED_PREFIX).idsOf()
    return apps.count { it.applied && it.concernsMe(viewer) && it.id !in before }
}

/** 指纹后半段那串 id；认不出来的跳过。 */
private fun String.idsOf(): Set<Long> =
    splitToSequence(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

/** 有没有与我有关的新上榜：底栏那格和投票标签上那个点，问的都是这一句。 */
fun hasNewApplied(seen: String, apps: List<SuggestedApp>, viewer: String): Boolean =
    newAppliedSince(seen, apps, viewer) > 0

/**
 * `owner/repo` of a GitHub project page, or null when [text] is not one.
 *
 * The recommendation list promises exactly one thing — open source, on GitHub — so the submission
 * form accepts nothing else, and this is the check both the form and the backend's own guard use.
 * A pasted link keeps only its project root: `github.com/x/y/releases/tag/v1` is stored as
 * `github.com/x/y`, because the page opens the project and the releases tab is one tap further.
 *
 * A bare `owner/repo` is accepted too: that is what people copy out of a chat.
 */
fun githubProjectUrl(text: String): String? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    // Only the two spellings that can be pasted from a browser bar; anything with a scheme this
    // does not know is not a GitHub link, and is not guessed at.
    val withScheme = when {
        trimmed.startsWith("https://", ignoreCase = true) -> trimmed
        trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring("http://".length)
        trimmed.contains("://") -> return null
        // `owner/repo` pasted out of a chat has no host at all. A first segment carrying a dot is a
        // host (`github.com/owner/repo`), which only needs the scheme put in front of it.
        isBareProjectPath(trimmed) -> "https://github.com/$trimmed"
        else -> "https://$trimmed"
    }
    val match = GITHUB_PROJECT.matchEntire(withScheme) ?: return null
    val owner = match.groupValues[1]
    // One `.git` is the suffix a clone URL carries; a second one is a typo, not a repository.
    val repo = match.groupValues[2].replace(TRAILING_GIT, "")
    if (owner.isEmpty() || repo.isEmpty() || repo == "." || repo == "..") return null
    if (repo.endsWith(".git", ignoreCase = true)) return null
    return "https://github.com/$owner/$repo"
}

/**
 * 两个链接指的是不是**同一个项目**：比较用的键。
 *
 * 推荐目录（打包 JSON）与社区条目（`recommend_suggestions`）是两份数据，同一条东西可能两边都有：
 * 目录里写了 FlClash，社区里又有人提了一次 FlClash。界面要认得出"这是同一个"，不能因为大小写、
 * `www.`、末尾斜杠、`.git`、`/releases` 这类写法差异就把同一条画成两条。
 *
 * [githubProjectUrl] 认得的链接一律折算成项目根再小写；不认得的（`t.me`、App Store 那几条）退回
 * 去空白、去末尾斜杠、小写——**不猜**，猜错了会把两条不相干的东西合并掉。
 */
fun recommendProjectKey(url: String): String =
    (githubProjectUrl(url) ?: url.trim()).trimEnd('/').lowercase()

/** The account a [githubProjectUrl] belongs to, which is the author the form pre-fills. */
fun githubOwnerOf(url: String): String =
    GITHUB_PROJECT.matchEntire(url.trim())?.groupValues?.getOrNull(1).orEmpty()

/**
 * `github.com/<owner>/<repo>` with an optional trailing path; the owner is a real account name and
 * the repository is anything GitHub allows, minus the `.git` suffix a clone URL carries.
 */
private val GITHUB_PROJECT = Regex(
    "^https://(?:www\\.)?github\\.com/([A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)/([A-Za-z0-9._-]+)(?:[/?#].*)?$",
    RegexOption.IGNORE_CASE,
)

/** The `.git` a clone URL ends with, in whatever case it was copied: `Repo.GIT` is `Repo`. */
private val TRAILING_GIT = Regex("\\.git$", RegexOption.IGNORE_CASE)

/**
 * True for `owner/repo` with no host in front of it: the first segment has no dot, so it cannot be
 * a host name. `Obtainium` on its own is neither a host nor a path, and is left to be refused.
 */
private fun isBareProjectPath(text: String): Boolean {
    val first = text.substringBefore('/')
    return text.contains('/') && first.isNotEmpty() && !first.contains('.')
}

/** `repo` of a GitHub project page: the second half the releases API needs. */
fun githubRepoOf(url: String): String =
    GITHUB_PROJECT.matchEntire(url.trim())?.groupValues?.getOrNull(2).orEmpty()