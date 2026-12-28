package net.quinnmchugh.checklists.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownSourceTest {
    /** Reads a text in which "|" is the cursor, or two of them are the ends of the selection. */
    private fun source(marked: String): MarkdownSource {
        val start = marked.indexOf('|')
        val text = marked.replace("|", "")
        return MarkdownSource(text, start, marked.lastIndexOf('|').let { if (it == start) it else it - 1 })
    }

    private fun marked(source: MarkdownSource?): String? = source?.run {
        if (start == end) text.replaceRange(start, start, "|") else text.replaceRange(end, end, "|").replaceRange(start, start, "|")
    }

    private fun check(before: String, after: String?, tool: MarkdownSource.() -> MarkdownSource?) =
        assertEquals(before, after, marked(source(before).tool()))

    private val bold: MarkdownSource.() -> MarkdownSource? = { withStyle(InlineMarkdown.BOLD) }
    private val italic: MarkdownSource.() -> MarkdownSource? = { withStyle(InlineMarkdown.ITALIC) }

    @Test
    fun `adds and removes checkboxes`() {
        check("|", "- [ ] |") { withCheckbox() }
        check("- [ ] |", "|") { withCheckbox() }
        check("Wa|ter", "- [ ] Wa|ter") { withCheckbox() }
        check("  - |a", "  - [ ] |a") { withCheckbox() }
        check("-|", "- [ ] |") { withCheckbox() }
        check("2. a|", "2. [ ] a|") { withCheckbox() }
        check("## |a", "- [ ] |a") { withCheckbox() }
        check("|a\n\n- [x] b\n|c", "- [ ] |a\n\n- [x] b\n|c") { withCheckbox() }
        check("- [ ] a| ^id", "a| ^id") { withCheckbox() }
        check("|- [ ] a\r\n- [x] b|\r\n", "|a\r\nb|\r\n") { withCheckbox() }
    }

    @Test
    fun `adds and removes headings`() {
        check("Day|", "## Day|") { withHeading() }
        check("### Day|", "Day|") { withHeading() }
        check("  - [x] Day| ^id", "## Day|") { withHeading() }
        check("- [ ] ^id|", "## ^id|") { withHeading() }
        check("|", "## |") { withHeading() }
    }

    @Test
    fun `nests items with everything below them`() {
        check("- [ ] a\n- [ ] b|\n  - [ ] c", "- [ ] a\n  - [ ] b|\n    - [ ] c") { indented() }
        check("- [ ] a\n  - [ ] b|\n    - [ ] c", "- [ ] a\n- [ ] b|\n  - [ ] c") { outdented() }
        check("10. a\n\n- b|", "10. a\n\n    - b|") { indented() }
        check("- a\n  - b|", null) { indented() }
        check("## A\n- a|", null) { indented() }
        check("- a|", null) { outdented() }
    }

    @Test
    fun `moves lines with everything below them`() {
        check("- a\n  - b\n- c|\n  - d\n", "- c|\n  - d\n- a\n  - b\n") { movedUp() }
        check("- a|\n  - b\n- c\n  - d", "- c\n  - d\n- a|\n  - b") { movedDown() }
        check("- a\n\n## B\n- |b|", "- a\n\n- |b|\n## B") { movedUp() }
        check("- a|\n\n## B", "\n- a|\n## B") { movedDown() }
        check("a\n|\n- b|", "a\n|- b|\n") { movedUp() }
        check("a\r\n|b", "|b\r\na") { movedUp() }
        check("- a\n  - b|\n- c", null) { movedUp() }
        check("- a\n  - b|\n- c", null) { movedDown() }
        check("- a|\n", null) { movedDown() }
        check("|a\n|b\nc", "b\n|a|\nc") { movedDown() }
    }

    @Test
    fun `leaves the front matter alone`() {
        val front = "---\nreset: \"04:00\"\n---\n"
        check("---\nre|set: \"04:00\"\n---\n- a", null) { withCheckbox() }
        check("---\nre|set: \"04:00\"\n---\n- a", null, bold)
        check("$front- a|", null) { movedUp() }
        check("|${front}a|", "|$front- [ ] a|") { withCheckbox() }
        assertEquals(null, source("---\nreset_days:\n  - mon\n|\n---\n").continuedAfterEnter("---\nreset_days:\n  - mon\n---\n"))
    }

    @Test
    fun `makes words and selections bold or italic`() {
        check("- [ ] Wa|ter it", "- [ ] **Wa|ter** it", bold)
        check("- [ ] **Wa|ter** it", "- [ ] Wa|ter it", bold)
        check("- [ ] **Water the| plants**", "- [ ] Water the| plants", bold)
        check("**a**|", "a|", bold)
        check("- [ ] Water| ^1e59ftu", "- [ ] **Water|** ^1e59ftu", bold)
        check("- [ ] Water ^1e59ftu|", "- [ ] **Water** ^1e59ftu|", bold)
        check("- [ ] |Water it ^1e59ftu|", "- [ ] **|Water it** ^1e59ftu|", bold)
        check("- [ ] **|Water it** ^1e59ftu|", "- [ ] |Water it ^1e59ftu|", bold)
        check("|2 *| 3", null, bold)
        check("| a |b", "| **a** |b", bold)
        check("**|a|**", "***|a|***", italic)
        check("***|a|***", "*|a|*", bold)
        check("|a **b** c|", "**|a b c|**", bold)
        check("**a |b** c|", "**a |b c|**", bold)
        check("*a |b* c|", "***a |b* c|**", bold)
        check("a|(b)|c d", "**a|(b)|c** d", bold)
        check("- [ ] |a\n\n- [x] b|", "- [ ] **|a**\n\n- [x] **b|**", bold)
    }

    @Test
    fun `waits for text between the marks`() {
        check("- [ ] |", "- [ ] **|**", bold)
        check("- [ ] **|**", "- [ ] |", bold)
        check("a |", "a *|*", italic)
        check("a *|*", "a |", italic)
        check("| |", null, bold)
    }

    @Test
    fun `Enter goes on with a list`() {
        fun enter(before: String, after: String?) {
            val source = source(before)
            val typed = source.copy(source.text.replaceRange(source.start, source.end, "\n"), source.start + 1, source.start + 1)
            assertEquals(before, after, marked(typed.continuedAfterEnter(source.text)))
        }
        enter("- [x] Water|", "- [x] Water\n- [ ] |")
        enter("  * a|\n", "  * a\n  * |\n")
        enter("9. [ ] a|", "9. [ ] a\n10. [ ] |")
        enter("- [ ] a\n- [ ] |", "- [ ] a\n|")
        enter("- [ ] a\n- [ ]|\nb", "- [ ] a\n|\nb")
        enter("- [ ] Water| ^id", "- [ ] Water ^id\n- [ ] |")
        enter("- [ ] Water ^id|", "- [ ] Water ^id\n- [ ] |")
        enter("- [ ] Water| plants ^id\n", "- [ ] Water ^id\n- [ ] |plants\n")
        enter("- [ ] **Water|** ^id", "- [ ] **Water** ^id\n- [ ] |")
        enter("|- [ ] a", null)
        enter("text|", null)
        enter("## Day|", null)
        // Typing and deleting something else
        assertEquals(null, source("- a\nb|").continuedAfterEnter("- a\n"))
        assertEquals(null, source("- a\n|").continuedAfterEnter("- a\nb"))
    }

    @Test
    fun `tells what the text at the cursor already has`() {
        assertTrue(source("- [ ] a|").hasCheckbox)
        assertTrue(!source("|- [ ] a\nb|").hasCheckbox)
        assertTrue(source("## a|").isHeading)
        assertTrue(source("**a| b**").hasStyle(InlineMarkdown.BOLD))
        assertTrue(source("**|**").hasStyle(InlineMarkdown.BOLD))
        assertTrue(!source("**a| b**").hasStyle(InlineMarkdown.ITALIC))
        assertTrue(!source("|").hasStyle(InlineMarkdown.BOLD))
    }

    @Test
    fun `random tools lose no text`() {
        val random = Random(3)
        val words = listOf("Water", "it", "**Run**", "*fast*", "now", "a_b_c", "2 * 3", "_x_")
        fun letters(text: String) = text.filter { it.isLetterOrDigit() }.toList().sorted()
        repeat(100000) {
            val text = (if (random.nextInt(4) == 0) "---\nreset: \"04:00\"\n---\n" else "") + List(random.nextInt(1, 7)) { line ->
                val content = List(random.nextInt(4)) { words.random(random) }.joinToString(" ")
                when (random.nextInt(6)) {
                    0 -> ""
                    1 -> "## $content"
                    2 -> content
                    else -> "  ".repeat(random.nextInt(3)) + "- [ ] $content ^id$line"
                }
            }.joinToString("\n")
            val start = random.nextInt(text.length + 1)
            val source = MarkdownSource(text, start, if (random.nextBoolean()) start else random.nextInt(start, text.length + 1))
            val style = if (random.nextBoolean()) InlineMarkdown.BOLD else InlineMarkdown.ITALIC
            val isStyle = random.nextBoolean()
            val changed = when {
                isStyle -> source.withStyle(style)
                else -> when (random.nextInt(5)) {
                    0 -> source.withCheckbox()
                    1 -> source.indented()
                    2 -> source.outdented()
                    3 -> source.movedUp()
                    else -> source.movedDown()
                }
            } ?: return@repeat
            val message = "${marked(source)}\n->\n${marked(changed)}"
            assertTrue(message, changed.start in 0..changed.end && changed.end <= changed.text.length)
            assertEquals(message, letters(text), letters(changed.text))
            val document = ChecklistDocument(text)
            assertEquals(message, text.take(document.bodyStart), changed.text.take(document.bodyStart))
            if (!isStyle) return@repeat
            // Bold and italic change neither the items, nor their IDs, nor what a reader sees
            val after = ChecklistDocument(changed.text)
            assertEquals(message, document.items.map { it.marker }, after.items.map { it.marker })
            if (source.start < source.end) {
                assertEquals(message, document.items.map { InlineMarkdown(it.text).plain }, after.items.map { InlineMarkdown(it.text).plain })
            }
        }
    }
}
