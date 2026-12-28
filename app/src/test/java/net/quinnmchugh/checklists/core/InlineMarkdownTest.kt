package net.quinnmchugh.checklists.core

import org.junit.Assert.assertEquals
import org.junit.Test

class InlineMarkdownTest {
    /** Writes bold parts in <b> and italic ones in <i>. */
    private fun html(text: String): String {
        val markdown = InlineMarkdown(text)
        return buildString {
            for (index in 0..text.length) {
                val closed = markdown.spans.filter { it.end == index }.sortedByDescending { it.start }
                closed.forEach { append(if (it.width == InlineMarkdown.BOLD) "</b>" else "</i>") }
                val opened = markdown.spans.filter { it.start == index }.sortedByDescending { it.end }
                opened.forEach { append(if (it.width == InlineMarkdown.BOLD) "<b>" else "<i>") }
                if (index < text.length && !markdown.isMark(index)) append(text[index])
            }
        }
    }

    @Test
    fun `finds bold and italic parts`() {
        assertEquals("<b>Water</b> the <i>big</i> <i>plants</i>", html("**Water** the *big* _plants_"))
        assertEquals("<i>a <b>b</b></i>", html("*a **b***"))
        assertEquals("<b>a <i>b</i></b>", html("**a *b***"))
        assertEquals("<b>a</b>", html("__a__"))
        assertEquals("wa<b>te</b>r", html("wa**te**r"))
        // From the CommonMark specification
        assertEquals("<i>foo**bar</i>", html("*foo**bar*"))
        assertEquals("<i>foo<b>bar</b>baz</i>", html("*foo**bar**baz*"))
    }

    @Test
    fun `leaves other characters alone`() {
        listOf(
            "2 * 3 * 4", "file_name_here", "** a **", "\\*a\\*", "`*a*`", "[a](x_*b*_)", "https://example.com/_a_/*b*c", "*", "****", "a*",
        ).forEach { assertEquals(it, InlineMarkdown(it).plain) }
        assertEquals("<b>https://example.com</b>", html("**https://example.com**"))
    }
}
