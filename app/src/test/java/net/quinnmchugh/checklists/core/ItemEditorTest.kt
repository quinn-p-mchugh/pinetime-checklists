package net.quinnmchugh.checklists.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemEditorTest {
    /** Applies edits to a file. A number keeps an item, a pair renames it, and a text adds a new one. */
    private fun edit(source: String, vararg edits: Any): String {
        val document = ChecklistDocument(source)
        fun depthOf(edit: Any?) = (edit as? Int ?: (edit as? Pair<*, *>)?.first as? Int)?.let { document.items[it].depth }
        val items = edits.mapIndexed { place, edit ->
            when (edit) {
                is Int -> EditedItem(edit, document.items[edit].text, document.items[edit].depth)
                is Pair<*, *> -> EditedItem(edit.first as Int, edit.second as String, document.items[edit.first as Int].depth)
                // On the level of its neighbors, like in the app
                else -> EditedItem(
                    null,
                    edit as String,
                    maxOf(depthOf(edits.getOrNull(place - 1)) ?: 0, depthOf(edits.getOrNull(place + 1)) ?: 0),
                )
            }
        }
        return ItemEditor(document).apply(items).source
    }

    @Test
    fun `changes nothing if nothing was edited`() {
        listOf("", "\n", "# A\r\n\r\n-   [X] a ^id  \r\n\t- [ ] b\r\nend", "- [ ] a").forEach { source ->
            val all = ChecklistDocument(source).items.indices.toList().toTypedArray()
            assertEquals(source, edit(source, *all))
        }
    }

    @Test
    fun `renames only the text`() {
        assertEquals("* [x] x and x ^id  \r\n", edit("* [x] x ^id  \r\n", 0 to "x and x"))
        assertEquals("1. [ ] \$1 \\\\", edit("1. [ ] 1.", 0 to "\$1 \\\\"))
    }

    @Test
    fun `moves items with their checks and markers`() {
        assertEquals("1. [x] b ^2\n2. [ ] c\n\n3. [ ] a ^1", edit("1. [ ] a ^1\n2. [x] b ^2\n\n3. [ ] c", 1, 2, 0))
    }

    @Test
    fun `adds items like the ones around them`() {
        assertEquals("- [ ] a\n- [ ] new", edit("- [ ] a", 0, "new"))
        assertEquals("- [ ] new\n- [ ] a\n", edit("- [ ] a\n", "new", 0))
        assertEquals("1) [ ] a\r\n2) [ ] new\r\n", edit("1) [ ] a\r\n", 0, "new"))
        assertEquals("# Title\n- [ ] a\n- [ ] b\n", edit("# Title\n", "a", "b"))
        assertEquals("---\nreset: 04:00\n---\n- [ ] a\n", edit("---\nreset: 04:00\n---\n", "a"))
        assertEquals("- [ ] a\n", edit("", "a"))
    }

    @Test
    fun `new items do not take over notes or nested items`() {
        assertEquals("- [ ] a\n  note\n- [ ] new\n\ntext", edit("- [ ] a\n  note\n\ntext", 0, "new"))
        assertEquals("- [ ] a\n  - [ ] new\n  - [ ] b\n", edit("- [ ] a\n  - [ ] b\n", 0, "new", 1))
        assertEquals("- [ ] a\n  - [ ] b\n  - [ ] new\n", edit("- [ ] a\n  - [ ] b\n", 0, 1, "new"))
    }

    @Test
    fun `deleting an item keeps what is nested below it`() {
        assertEquals("- [ ] b\n  - [ ] c\n- [ ] d\n", edit("- [ ] a\n    - [ ] b\n      - [ ] c\n- [ ] d\n", 1, 2, 3))
        assertEquals("# A\n\n# B", edit("# A\n- [ ] a\n\n# B"))
        assertEquals("- [ ] a", edit("- [ ] a\n- [ ] b", 0))
    }

    @Test
    fun `items move only within their section`() {
        val source = "# A\n- [ ] a\n\n- [ ] b\n# B\n- [ ] c\n  note\n- [ ] d\n  - [ ] e\n  - [ ] f\n- [ ] g"
        val editor = ItemEditor(ChecklistDocument(source))
        assertEquals(listOf(0, 0, 1, 1, 2, 2, 1), editor.groups)
        val items = ChecklistDocument(source).items
        assertEquals(listOf(0, 0, 0, 0, 1, 1, 0), items.map { it.depth })
        assertEquals(listOf("A", "A", "B", "B", "B", "B", "B"), items.map { it.heading })
        assertEquals(1, items.first { it.heading == "B" }.section - items.first().section)
    }

    @Test
    fun `items move with everything below them`() {
        val source = "9. [ ] a\n   - [x] b\n   note\n\n10. [ ] c\n    - [ ] d\n11. [ ] e\n"
        assertEquals("9. [ ] c\n   - [ ] d\n\n10. [ ] a\n    - [x] b\n    note\n11. [ ] e\n", edit(source, 2, 3, 0, 1, 4))
        assertEquals("9. [ ] e\n\n10. [ ] a\n    - [x] b\n    note\n11. [ ] c\n    - [ ] d\n", edit(source, 4, 0, 1, 2, 3))
    }

    @Test
    fun `a dragged item takes the place of a whole block`() {
        val draft = ListDraft.of("List", "- [ ] a\n- [ ] b\n  - [ ] c\n  - [ ] d\n- [ ] e\n# B\n- [ ] f")
        fun order(changed: ListDraft?) = changed?.items?.joinToString("") { it.text }
        assertEquals("abcdef", order(draft.dragged(0, 1)))
        assertEquals("bcdaef", order(draft.dragged(0, 3)))
        assertEquals("bcdeaf", order(draft.dragged(0, 4)))
        assertEquals("abcdef", order(draft.dragged(0, 5)))
        assertEquals("aebcdf", order(draft.dragged(4, 1)))
        assertEquals("abdcef", order(draft.movedUp(3)))
        assertEquals(null, draft.movedDown(4))
        assertEquals(setOf(2, 3), draft.nestedIn(1))
    }

    @Test
    fun `undoing a deletion keeps newer texts`() {
        val draft = ListDraft.of("List", "- [ ] a\n  - [ ] b\n- [ ] c")
        val deleted = draft.without(0)
        assertEquals(listOf(0, 0), deleted.items.map { it.depth })
        val restored = deleted.withText(2, "changed").first.withItemsOf(draft)
        assertEquals(draft.withText(2, "changed").first, restored)
    }

    @Test
    fun `random edits lose no other line and match the draft`() {
        val random = kotlin.random.Random(5)
        repeat(3000) {
            val source = List(random.nextInt(12)) { line ->
                val indent = "  ".repeat(random.nextInt(3))
                when (random.nextInt(8)) {
                    0 -> "# heading $line"
                    1 -> "${indent}note $line"
                    2 -> ""
                    else -> "$indent- [${if (random.nextBoolean()) "x" else " "}] item $line"
                }
            }.joinToString("\n")
            var draft = ListDraft.of("List", source)
            repeat(random.nextInt(6)) {
                val key = draft.items.randomOrNull(random)?.key
                draft = when (random.nextInt(4)) {
                    0 -> (if (key == null) draft.withNewItem() else draft.withNewItem(key)).let { (added, new) -> added.withText(new, "new $new").first }
                    1 -> when {
                        key == null -> draft
                        random.nextBoolean() -> draft.dragged(key, draft.items.random(random).key)
                        random.nextBoolean() -> draft.movedUp(key) ?: draft
                        else -> draft.movedDown(key) ?: draft
                    }
                    2 -> if (key == null) draft else draft.without(key)
                    else -> if (key == null) draft else draft.withText(key, "changed $key").first
                }
            }
            val before = ChecklistDocument(source)
            val after = ItemEditor(before).apply(draft.toEditedItems())
            assertEquals(source, draft.toEditedItems().map { it.text }, after.items.map { it.text })
            draft.items.zip(after.items).filter { it.first.index != null }.forEach { (item, saved) ->
                assertEquals(source, before.items[checkNotNull(item.index)].isChecked, saved.isChecked)
            }
            fun linesWith(text: String, start: String) = text.lines().map { it.trim() }.filter { it.startsWith(start) }
            assertEquals(source, linesWith(source, "#"), linesWith(after.source, "#"))
            // Notes move with their items
            assertEquals(source, linesWith(source, "note").sorted(), linesWith(after.source, "note").sorted())
        }
    }

    @Test
    fun `Enter and pasted lists make new items`() {
        val draft = ListDraft.of("List", "- [ ] ab\n- [ ] z")
        val (split, focus) = draft.withText(0, "a\nb")
        assertEquals(listOf("a", "b", "z"), split.items.map { it.text })
        assertEquals(split.items[1].key, focus)
        assertEquals(listOf("Tofu", "Oats", ""), ListDraft.splitItems("- [ ] Tofu\r\n\r\n2. Oats\n"))
        assertEquals(listOf("1. Stretch", ""), ListDraft.splitItems("1. Stretch\n"))
        assertEquals("Tofu", draft.withText(0, "- [ ] Tofu").first.toEditedItems()[0].text)
    }

    @Test
    fun `knows what saving would change`() {
        val draft = ListDraft.of("List", "- [ ] a")
        assertTrue(draft.withNewItem().first.isUnchanged)
        assertFalse(draft.withText(0, "b").first.isUnchanged)
        val emptied = draft.withText(0, " ").first
        assertEquals("a", draft.originalText(emptied.emptiedItems.single()))
    }

    @Test
    fun `checks names`() {
        assertEquals("Dailies", ListName.clean(" Dailies.MD "))
        assertEquals(null, ListName.problem("A Project", listOf("Dailies")))
        assertEquals(NameProblem.TAKEN, ListName.problem("dailies", listOf("Dailies")))
        assertEquals(NameProblem.CHARACTERS, ListName.problem("a/b", emptyList()))
        assertEquals(NameProblem.DOT, ListName.problem(".a", emptyList()))
        assertEquals(NameProblem.EMPTY, ListName.problem("", emptyList()))
        assertEquals(NameProblem.LENGTH, ListName.problem("ä".repeat(101), emptyList()))
    }
}
