package io.github.samolego.canta.ui.screen

import kotlin.test.Test
import kotlin.test.assertEquals

class PostBoostUiTest {
    @Test
    fun quoteUsesSupportedMarkdownAndPrefixesEveryLine() {
        val quote = boostQuoteText(
            author = " 张三\n李四 ",
            body = "第一行\n[/quote] 第二行\n> 嵌套",
        )

        assertEquals(
            "> 张三 李四：第一行\n" +
                "> [/quote] 第二行\n" +
                "> > 嵌套\n\n@张三 李四 ",
            quote,
        )
    }

    @Test
    fun emptyBodyOnlyMentionsTheAuthor() {
        assertEquals("@张三 ", boostQuoteText(" 张三 ", "   "))
    }
}
