package io.github.samolego.canta.data.bloat

import io.github.samolego.canta.data.app.AppBadgeInfo
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.bloat_description_language
import io.github.samolego.canta.util.LogUtils
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.getString

/**
 * One correction to what the UAD list says about a package.
 *
 * [removal] replaces the list's level and [notes] is appended to its description. Both are
 * optional: an entry with only a note fixes the wording, an entry with only a level fixes the
 * badge.
 */
@Serializable
data class BloatOverrideEntry(
    /** Same vocabulary as the list's `removal`; blank means "keep the list's level". */
    val removal: String = "",
    /** Extra sentence per interface language (`en` is the fallback). */
    val notes: Map<String, String> = emptyMap(),
    /** 谁定下这条：`maintainer` = 我们自己写的（随包发），`community` = 用户提、工作流合并的。 */
    val source: String = "",
    /** 用户提案所在的那张 issue 的编号；我们自己写的那几条是 0。 */
    val issue: Int = 0,
    /** 这个包的人话名字（用户上报时填的，如「漩涡」）：本机没装它时，详情页拿它当标题。 */
    val name: String = "",
)

/**
 * One package's entry in the corrections table, as this project publishes it in
 * `site/bloat/level_fixes.json` (and ships the same shape in `files/bloat_overrides.json`).
 *
 * 为什么带着 [source] / [issue]：这两个字段让「这条是谁改的、依据是什么」跟着文件走。一类是
 * 我们自己写下的（[source] = `maintainer`），一类是用户从应用里提、工作流核对合并的
 * （[source] = `community`，[issue] 指向那张提案）。
 */
@Serializable
data class BloatOverrideTable(
    /** Free-form explanation for whoever edits the file; never read by the app. */
    val about: String = "",
    val version: Int = 1,
    val updated: String = "",
    /** Package name -> the correction. */
    val packages: Map<String, BloatOverrideEntry> = emptyMap(),
)

/**
 * The corrections this build ships for the bloat list.
 *
 * The list is the UAD community's, graded **per package name**: it cannot know that a vendor ROM
 * gave a package an extra job, so a level that is right on AOSP can be wrong on one phone — the
 * Honor `com.qualcomm.location` case, listed as "Recommended" while being the emergency-call
 * locator. Editing the downloaded list is not an option (it is replaced on the next refresh) and
 * forking the list is worse; this table is the smallest thing that stays under our control.
 *
 * 两张同样的表：随包发的 `files/bloat_overrides.json`（我们写完要等下一个版本），以及仓库里
 * `site/bloat/level_fixes.json`（改一行、推上去，一周内所有手机都拿到，不用发版）。后者叠在前者
 * 上面，见 [overriddenBy]。
 *
 * Everything here degrades to "no correction": a missing or malformed file leaves the upstream
 * list exactly as it is, which is the behaviour every earlier build had.
 */
class BloatOverrides(
    private val table: BloatOverrideTable,
    /** Interface language, matching [BloatDescriptionTable.language] conventions ("zh", "en"). */
    val language: String = "en",
) {

    /** How many packages this build corrects; 0 means "the list is taken as published". */
    val size: Int get() = table.packages.size

    /**
     * [this] with [remote] laid over it: a package both sides correct takes the remote entry.
     *
     * The database row is the newer of the two — it is the one an operator can change today, while
     * the bundled table only moves with a release — so it wins wherever they disagree. The language
     * of the result stays this table's, because the notes are picked at [apply] time either way.
     */
    fun overriddenBy(remote: BloatOverrides): BloatOverrides {
        if (remote.size == 0) return this
        return BloatOverrides(table.copy(packages = table.packages + remote.table.packages), language)
    }

    /**
     * [data] as this table wants it. Returns [data] itself when there is no correction, so callers
     * can tell "unchanged" by reference and hand back the original map.
     */
    fun apply(pkg: String, data: BloatData): BloatData {
        val entry = table.packages[pkg] ?: return data
        val badge = if (entry.removal.isBlank()) {
            data.badgeInfo
        } else {
            // An unreadable level is a typo in the file, not a reason to drop the badge: keep the
            // list's level and let the note (if any) still land.
            AppBadgeInfo.byNameIgnoreCaseOrNull(entry.removal) ?: data.badgeInfo
        }
        val note = entry.notes[language]?.takeIf { it.isNotBlank() }
            ?: entry.notes["en"]?.takeIf { it.isNotBlank() }
        val name = entry.name.trim()
        // 名字抄进 BloatData：没有名字的条目保持原样，引用不变、调用方靠 `===` 判断有没有被改过。
        val named = if (name.isEmpty()) data else data.copy(name = name)
        if (note == null) {
            return if (badge == named.badgeInfo) named else named.copy(badgeInfo = badge)
        }
        val description = if (named.description.isNullOrBlank()) note else "${named.description}\n\n$note"
        // The note is our wording, not the list's: the app page has to stop calling the whole
        // description "the upstream text" once one is appended.
        return named.copy(description = description, badgeInfo = badge, translated = true)
    }

    /**
     * 修正表里有、名单里没有的那些包，按 [BloatData] 拼好。
     *
     * 为什么需要：**用户上报进总库的包**就是从这里下发的（见 `bloat-corrections.yml` 里
     * `package_addition` 那条腿）。它本来就不在上游名单里，没有"上游条目"可以叠——只按
     * [apply] 那样逐条改已有的包，那条修正落在 map 上无处可去，界面上仍然搜不到这个包。
     * 所以这一类要能"从表里长出一条来"：级别取表里的，说明取表里的 notes。
     *
     * [known] 是名单里已经有的包名；这些交给 [apply]，这里不重复造。
     */
    fun extrasMissingFrom(known: Set<String>): Map<String, BloatData> {
        if (size == 0) return emptyMap()
        var built: MutableMap<String, BloatData>? = null
        table.packages.forEach { (pkg, entry) ->
            if (pkg in known) return@forEach
            val badge = AppBadgeInfo.byNameIgnoreCaseOrNull(entry.removal)
            val note = entry.notes[language]?.takeIf { it.isNotBlank() }
                ?: entry.notes["en"]?.takeIf { it.isNotBlank() }
            // 级别和说明都没有的一条画不出任何东西：当作没有这条。
            if (badge == null && note == null) return@forEach
            (built ?: LinkedHashMap<String, BloatData>().also { built = it })[pkg] =
                BloatData(description = note, badgeInfo = badge, translated = note != null, name = entry.name.trim())
        }
        return built ?: emptyMap()
    }

    companion object {
        /** Path of the corrections under `composeResources`. */
        const val RESOURCE_PATH = "files/bloat_overrides.json"

        /** No corrections: the list is shown exactly as published. */
        fun empty(): BloatOverrides = BloatOverrides(BloatOverrideTable())

        /**
         * The corrections as **we publish them in `site/bloat/level_fixes.json`**, or [empty] when
         * the payload is unreadable.
         *
         * Same shape as the bundled `files/bloat_overrides.json`, deliberately: one format means the
         * repository copy can be laid straight over the shipped one ([overriddenBy]), and a maintainer
         * moving an entry between them never has to translate it.
         *
         * Nothing here is fatal: a missing file, a build with no route to GitHub, or a payload someone
         * broke leaves the shipped table in charge — which is exactly what earlier builds did.
         */
        fun fromRemote(json: String, language: String = "en"): BloatOverrides = runCatching {
            val table = Json { ignoreUnknownKeys = true }
                .decodeFromString(BloatOverrideTable.serializer(), json)
            BloatOverrides(table.copy(packages = table.packages.filterValues { it.removal.isNotBlank() || it.notes.isNotEmpty() }), language)
        }.onFailure {
            LogUtils.w("BloatOverrides", "Remote corrections are unreadable: $it")
        }.getOrDefault(empty())

        /**
         * The bundled table, or [empty] when it is missing or unreadable.
         *
         * Same language probe as [BloatDescriptions.bundled]: Compose Resources already picked the
         * interface language, so the notes follow it instead of a platform locale that may differ.
         */
        suspend fun bundled(): BloatOverrides = runCatching {
            val language = getString(Res.string.bloat_description_language)
            val table = Json { ignoreUnknownKeys = true }.decodeFromString(
                BloatOverrideTable.serializer(),
                Res.readBytes(RESOURCE_PATH).decodeToString(),
            )
            BloatOverrides(table, language)
        }.onFailure {
            LogUtils.w("BloatOverrides", "Shipped corrections are unreadable: $it")
        }.getOrDefault(empty())
    }
}

/** [this] with every package [overrides] corrects replaced; identical when nothing matches. */
internal fun Map<String, BloatData>.withOverrides(overrides: BloatOverrides): Map<String, BloatData> {
    if (overrides.size == 0) return this
    var replaced = false
    val out = mapValues { (pkg, data) ->
        val patched = overrides.apply(pkg, data)
        if (patched === data) {
            data
        } else {
            replaced = true
            patched
        }
    }
    // 表里有、名单里没有的包（用户上报进总库的那些）在这里长出来。它们多半也不在这台手机上，
    // 于是不会出现在应用列表里——但详情页与本机装了它的手机都能读到这一条。
    val extras = overrides.extrasMissingFrom(keys)
    // Most packages are not in the table: hand back the original map instead of a copy of it.
    if (!replaced && extras.isEmpty()) return this
    return if (extras.isEmpty()) out else out + extras
}
