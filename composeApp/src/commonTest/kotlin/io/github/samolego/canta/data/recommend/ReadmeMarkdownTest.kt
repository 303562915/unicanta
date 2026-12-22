package io.github.samolego.canta.data.recommend

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * README 的链接整理：相对链接要变成能点开的 GitHub 绝对地址，同仓库的 Markdown 文件链接
 * 要能被 README 页认出来、在应用内打开（切换语言版本就是这一类）。
 */
class ReadmeMarkdownTest {

    @Test
    fun relativeLinksBecomeGithubBlobUrls() {
        val out = normalizeReadmeMarkdown(
            "English | [简体中文](README.zh_CN.md) | [releases](../../releases)",
            "https://github.com/aistra0528/Hail",
        )
        assertEquals(
            "English | [简体中文](https://github.com/aistra0528/Hail/blob/HEAD/README.zh_CN.md)" +
                " | [releases](https://github.com/aistra0528/Hail/releases)",
            out,
        )
    }

    @Test
    fun relativeLinksInSubdirectoryReadmeResolveFromThatDirectory() {
        val out = normalizeReadmeMarkdown(
            "See [guide](guide.md) and [root](../README.md)",
            "https://github.com/o/r",
            filePath = "docs/README.md",
        )
        assertEquals(
            "See [guide](https://github.com/o/r/blob/HEAD/docs/guide.md)" +
                " and [root](https://github.com/o/r/blob/HEAD/README.md)",
            out,
        )
    }

    @Test
    fun sameRepoMarkdownLinksAreReadmeTargets() {
        val repo = "https://github.com/aistra0528/Hail"
        assertEquals(
            "README.zh_CN.md",
            githubReadmeFileTarget(repo, "https://github.com/aistra0528/Hail/blob/HEAD/README.zh_CN.md#top"),
        )
        assertEquals(
            "docs/guide.md",
            githubReadmeFileTarget(repo, "https://raw.githubusercontent.com/aistra0528/Hail/main/docs/guide.md"),
        )
    }

    @Test
    fun otherLinksAreNotReadmeTargets() {
        val repo = "https://github.com/aistra0528/Hail"
        assertNull(githubReadmeFileTarget(repo, "https://github.com/aistra0528/Hail/blob/HEAD/LICENSE"))
        assertNull(githubReadmeFileTarget(repo, "https://github.com/other/repo/blob/HEAD/README.md"))
        assertNull(githubReadmeFileTarget(repo, "https://example.com/README.md"))
    }
}
