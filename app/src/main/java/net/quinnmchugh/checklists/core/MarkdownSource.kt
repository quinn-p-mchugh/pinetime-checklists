package net.quinnmchugh.checklists.core

/**
 * The text of a markdown file with the selection in it, for the tools of the text editor.
 *
 * Every tool returns a new source, or null if it can do nothing there. The front matter never changes.
 *
 * @property text The whole text.
 * @property start Where the selection starts. It is the same as [end] if there is only a cursor.
 * @property end Where the selection ends.
 */
data class MarkdownSource(val text: String, val start: Int, val end: Int) {
    /** A line without its line break. */
    private inner class Line(val start: Int, val end: Int) {
        val text: String get() = this@MarkdownSource.text.substring(start, end)
        val isBlank: Boolean get() = text.isBlank()
        val indent: Int get() = text.length - text.trimStart().length

        /** The bullet and the checkbox, or null. */
        val item: MatchResult? get() = ITEM.find(text)
        val heading: MatchResult? get() = HEADING.find(text)
        val hasCheckbox: Boolean get() = item?.groupValues?.get(CHECKBOX_GROUP)?.isNotEmpty() == true

        /** Where the ID of the item starts, with the space before it, or else the end of the line. */
        val markerStart: Int
            get() {
                val marker = ChecklistDocument.MARKER.find(text.trimEnd())?.range?.first
                val textStart = item?.value?.length ?: 0
                return start + (marker?.takeIf { hasCheckbox && it >= textStart } ?: text.length)
            }
    }

    /** Text that takes the place of a range. If [staysBehind], a cursor at the start does not move behind it. */
    private class Replacement(val start: Int, val end: Int, val text: String, val staysBehind: Boolean = false)

    private val lines: List<Line> = findLines()
    private val firstLine: Int = ChecklistDocument(text).bodyStart.let { body -> lines.indexOfFirst { it.start >= body } }

    /** The selected lines below the front matter. */
    private val selected: IntRange = findSelected()

    /** Whether all selected lines have a checkbox, so that [withCheckbox] removes them. */
    val hasCheckbox: Boolean get() = targets().let { lines -> lines.isNotEmpty() && lines.all { it.hasCheckbox } }

    /** Whether all selected lines are headings, so that [withHeading] removes the "#". */
    val isHeading: Boolean get() = targets().let { lines -> lines.isNotEmpty() && lines.all { it.heading != null } }

    /** Whether the selected text or the word at the cursor is bold or italic, so that [withStyle] removes that. */
    fun hasStyle(width: Int): Boolean {
        if (start == end && withoutEmptyMarks(width) != null) return true
        val parts = selected.mapNotNull { partOf(lines[it], width) }
        return parts.isNotEmpty() && parts.all { it.styledSpan != null }
    }

    /** Turns lines into items with a checkbox. If all of them are, it removes bullets and checkboxes. */
    fun withCheckbox(): MarkdownSource? {
        val targets = targets()
        val isRemoving = hasCheckbox
        return replaced(
            targets.filter { isRemoving || !it.hasCheckbox }.map { line ->
                val item = line.item
                val prefixStart = line.start + line.indent
                when {
                    item != null && isRemoving -> Replacement(prefixStart, line.start + item.range.last + 1, "")
                    item != null -> (line.start + item.range.last + 1).let {
                        Replacement(it, it, if (item.value.last().isWhitespace()) CHECKBOX else " $CHECKBOX")
                    }
                    else -> Replacement(prefixStart, line.start + (line.heading?.range?.last?.plus(1) ?: line.indent), "- $CHECKBOX")
                }
            },
        )
    }

    /** Turns lines into headings. If all of them are, it removes the "#". */
    fun withHeading(): MarkdownSource? {
        val targets = targets()
        val isRemoving = isHeading
        return replaced(
            targets.filter { isRemoving || it.heading == null }.flatMap { line ->
                val prefix = line.heading ?: line.item
                val prefixEnd = line.start + (prefix?.range?.last?.plus(1) ?: line.indent)
                listOfNotNull(
                    Replacement(line.start, prefixEnd, if (isRemoving) "" else "## "),
                    // A heading has no history, so an ID would only be visible clutter
                    Replacement(line.markerStart, line.end, "").takeIf { line.markerStart < line.end },
                )
            },
        )
    }

    /** Nests the selected lines, with everything below them, in the item above. */
    fun indented(): MarkdownSource? {
        val block = block() ?: return null
        val first = lines[block.first]
        if (block.any { lines[it].heading != null }) return null
        val parent = above(block.first).firstOrNull { it.indent <= first.indent } ?: return null
        val column = parent.item?.groupValues?.get(BULLET_GROUP)?.length ?: return null
        val added = column - first.indent
        if (added <= 0) return null
        return replaced(filled(block).map { Replacement(it.start, it.start, " ".repeat(added)) })
    }

    /** Moves the selected lines, with everything below them, out by one level. */
    fun outdented(): MarkdownSource? {
        val block = block() ?: return null
        val first = lines[block.first]
        val target = above(block.first).firstOrNull { it.indent < first.indent }?.indent ?: 0
        val removed = first.indent - target
        if (removed <= 0) return null
        return replaced(filled(block).map { Replacement(it.start, it.start + minOf(removed, it.indent), "") })
    }

    /** Moves the selected lines up, with everything nested below them. They stay within the item they are nested in. */
    fun movedUp(): MarkdownSource? {
        val block = block() ?: return null
        val previous = block.first - 1
        if (previous < firstLine) return null
        if (lines[previous].isBlank) return swapped(previous..previous, block, block)
        val indent = lines[block.first].indent
        val start = (previous downTo firstLine).firstOrNull { !lines[it].isBlank && lines[it].indent <= indent } ?: previous
        return if (lines[start].indent < indent) null else swapped(start..previous, block, block)
    }

    /** Moves the selected lines down. It is the reverse of [movedUp]. */
    fun movedDown(): MarkdownSource? {
        val block = block() ?: return null
        val next = block.last + 1
        // The empty line after the last line break is not a real one
        val lineCount = if (lines.last().text.isEmpty()) lines.lastIndex else lines.size
        return when {
            next >= lineCount -> null
            lines[next].isBlank -> swapped(block, next..next, block)
            lines[next].indent < lines[block.first].indent -> null
            else -> swapped(block, next..contentEnd(next), block)
        }
    }

    /**
     * Makes the selected text or the word at the cursor bold or italic. If it already is, it removes that.
     *
     * Args:
     *   width: [InlineMarkdown.BOLD] or [InlineMarkdown.ITALIC].
     */
    fun withStyle(width: Int): MarkdownSource? {
        if (selected.isEmpty()) return null
        val marks = "*".repeat(width)
        if (start == end) {
            val inEmptyMarks = withoutEmptyMarks(width)
            if (inEmptyMarks != null) return inEmptyMarks
        }
        val parts = selected.mapNotNull { partOf(lines[it], width) }
        if (parts.isEmpty()) {
            if (start != end) return null
            val line = lines[selected.first]
            val textStart = contentOf(line).first
            val cursor = start.coerceIn(textStart, maxOf(textStart, line.markerStart))
            return copy(
                text = text.replaceRange(cursor, cursor, marks + marks),
                start = cursor + width,
                end = cursor + width,
            )
        }
        val isRemoving = parts.all { it.styledSpan != null }
        val changed = parts.filter { isRemoving || it.styledSpan == null }
        val result = replaced(changed.flatMap { if (isRemoving) it.unstyled() else it.styled(marks) })
        // Next to a "*" that is part of the text, markdown would read the new marks differently
        return result?.takeIf { it.plainLines(selected) == plainLines(selected) }
    }

    /** What a reader sees of some lines. */
    private fun plainLines(range: IntRange): List<String> = range.map { index ->
        contentOf(lines[index]).let { InlineMarkdown(text.substring(it.first, it.last + 1)).plain }
    }

    /**
     * Goes on with a list after someone pressed Enter.
     *
     * An item gets a new one below it. An item without text ends the list.
     *
     * Args:
     *   before: The text before the key was pressed.
     *
     * Returns:
     *   The changed source, or null if the last change was something else or the cursor is not in a list.
     */
    fun continuedAfterEnter(before: String): MarkdownSource? {
        val lineBreak = start - 1
        val isEnter = start == end && text.length == before.length + 1 && text.getOrNull(lineBreak) == '\n' &&
            text.removeRange(lineBreak, start) == before
        if (!isEnter) return null
        val index = lines.indexOfFirst { it.start == start } - 1
        val line = lines.getOrNull(index)?.takeIf { index >= firstLine } ?: return null
        val item = line.item ?: return null
        val next = lines[index + 1]
        val hasText = line.text.length > item.value.length
        if (!hasText && next.isBlank) return replaced(listOf(Replacement(line.start, next.start, "")))
        val oldBullet = item.groupValues[BULLET_GROUP].let { if (it.last().isWhitespace()) it else "$it " }
        val bullet = NUMBER.replace(oldBullet) { (it.value.toLong() + 1).toString() }
        val prefix = bullet + if (line.hasCheckbox) CHECKBOX else ""
        return continued(line, next, prefix)
    }

    /**
     * Starts the next item. The ID stays with the first part of an item that was split. So do marks if there is nothing
     * else behind the cursor, because the cursor is still in front of them after a word was made bold.
     */
    private fun continued(line: Line, next: Line, prefix: String): MarkdownSource? {
        val marker = MARKER_AT_END.find(next.text)?.takeIf { line.hasCheckbox }
        val markerText = marker?.value?.trim()?.let { " $it" }.orEmpty()
        val split = next.text.substring(0, marker?.range?.first ?: next.text.length).trimStart()
        val marks = split.trimEnd().takeIf { text -> text.all { it in "*_" } }.orEmpty()
        val rest = split.removePrefix(marks)
        val lineEnd = line.start + line.text.trimEnd().length.coerceAtLeast(line.item?.value?.length ?: 0)
        val lineBreak = text.substring(line.end, next.start)
        val first = text.substring(0, lineEnd) + marks + markerText + lineBreak + prefix
        return MarkdownSource(first + rest + text.substring(next.end), first.length, first.length)
    }

    private fun findLines(): List<Line> {
        val result = mutableListOf<Line>()
        var start = 0
        while (true) {
            val lineBreak = text.indexOf('\n', start)
            val end = if (lineBreak < 0) text.length else lineBreak
            result += Line(start, if (lineBreak > start && text[end - 1] == '\r') end - 1 else end)
            if (lineBreak < 0) return result
            start = lineBreak + 1
        }
    }

    private fun findSelected(): IntRange {
        if (firstLine < 0) return IntRange.EMPTY
        val first = lines.indexOfLast { it.start <= start }
        val last = lines.indexOfLast { it.start <= end }
        // A selection that ends at the start of a line does not include that line
        val lastIncluded = if (last > first && lines[last].start == end) last - 1 else last
        return maxOf(first, firstLine)..lastIncluded
    }

    /** The selected lines with text, or else the first selected line, so that an empty line can become an item. */
    private fun targets(): List<Line> = filled(selected).ifEmpty { selected.take(1).map(lines::get) }

    private fun filled(range: IntRange): List<Line> = range.map(lines::get).filterNot { it.isBlank }

    /** The lines with text above a line, from the closest one. */
    private fun above(index: Int): Sequence<Line> =
        (index - 1 downTo firstLine).asSequence().map(lines::get).filterNot { it.isBlank }

    /** The selected lines and everything nested below them, or null if they are blank. */
    private fun block(): IntRange? {
        val first = selected.firstOrNull { !lines[it].isBlank } ?: return null
        return first..(first..selected.last).filterNot { lines[it].isBlank }.maxOf(::contentEnd)
    }

    /** Finds the last line that is nested below a line, or the line itself. */
    private fun contentEnd(index: Int): Int {
        val next = (index + 1..lines.lastIndex).firstOrNull { !lines[it].isBlank && lines[it].indent <= lines[index].indent }
        return ((next ?: lines.size) - 1 downTo index).first { !lines[it].isBlank }
    }

    /** Swaps two ranges of lines that follow each other. The selection moves with [block], which is one of them. */
    private fun swapped(first: IntRange, second: IntRange, block: IntRange): MarkdownSource {
        val order = lines.indices.toList().let { it.take(first.first) + second + first + it.drop(second.last + 1) }
        val starts = IntArray(lines.size)
        val result = StringBuilder()
        order.forEachIndexed { place, index ->
            starts[index] = result.length
            result.append(lines[index].text)
            // The line breaks stay where they are, because the last line may not have one
            if (place < lines.lastIndex) result.append(text, lines[place].end, lines[place + 1].start)
        }
        fun moved(position: Int): Int {
            val index = lines.indexOfLast { it.start <= position }.coerceIn(block)
            return starts[index] + (position - lines[index].start).coerceIn(0, lines[index].text.length)
        }
        return MarkdownSource(result.toString(), moved(start), moved(end))
    }

    /** Returns the text of a line without its bullet, checkbox, "#", ID, and spaces around it. */
    private fun contentOf(line: Line): IntRange {
        val prefix = (line.heading ?: line.item)?.range?.last?.plus(1) ?: line.indent
        val contentStart = line.start + prefix
        val content = text.substring(contentStart, maxOf(contentStart, line.markerStart))
        // Without text, there is only the place for the cursor
        return contentStart until contentStart + content.trimEnd().length
    }

    /** Text in one line that becomes bold or italic. It is a part of [content]. */
    private inner class Part(
        val start: Int,
        val end: Int,
        val content: IntRange,
        val spans: List<InlineMarkdown.Span>,
        val width: Int,
    ) {
        /** The bold or italic part around this text, or null. */
        val styledSpan = spans.firstOrNull { it.width == width && it.outerStart <= start && end <= it.outerEnd }

        fun unstyled(): List<Replacement> = marksOf(checkNotNull(styledSpan))

        fun styled(marks: String): List<Replacement> {
            var range = start to end
            // Marks must not end inside another marked part, so the text grows until it contains all of it
            while (true) {
                val grown = spans.filter { cuts(it, range) }
                    .fold(range) { (from, to), span -> minOf(from, span.outerStart) to maxOf(to, span.outerEnd) }
                    .let { (from, to) -> startOfWord(from) to endOfWord(to) }
                if (grown == range) break
                range = grown
            }
            val (from, to) = range
            val replacedSpans = spans.filter { it.width == width && it.outerStart >= from && it.outerEnd <= to }
            return listOf(Replacement(from, from, marks)) + replacedSpans.flatMap(::marksOf) +
                Replacement(to, to, marks, staysBehind = true)
        }

        /** Markdown ignores marks between a letter and a sign like "(". The whole word is marked then. */
        private fun startOfWord(from: Int): Int {
            val isIgnored = from > content.first && text[from - 1].isLetterOrDigit() && !text[from].isLetterOrDigit()
            return if (isIgnored) (from downTo content.first + 1).firstOrNull { text[it - 1].isWhitespace() } ?: content.first else from
        }

        private fun endOfWord(to: Int): Int {
            val isIgnored = to <= content.last && text[to].isLetterOrDigit() && !text[to - 1].isLetterOrDigit()
            return if (isIgnored) (to..content.last).firstOrNull { text[it].isWhitespace() } ?: (content.last + 1) else to
        }

        private fun cuts(span: InlineMarkdown.Span, range: Pair<Int, Int>): Boolean {
            val (from, to) = range
            val isApart = span.outerEnd <= from || span.outerStart >= to
            val isAround = span.start <= from && span.end >= to
            val isInside = span.outerStart >= from && span.outerEnd <= to
            return !isApart && !isAround && !isInside
        }

        private fun marksOf(span: InlineMarkdown.Span) =
            listOf(Replacement(span.outerStart, span.start, ""), Replacement(span.end, span.outerEnd, ""))
    }

    /** Finds the selected text in a line, or the word at the cursor. Returns null if there is none. */
    private fun partOf(line: Line, width: Int): Part? {
        val content = contentOf(line)
        val limit = content.last + 1
        var from = start.coerceIn(content.first, limit)
        var to = end.coerceIn(content.first, limit)
        val spans = InlineMarkdown(text.substring(content.first, limit)).spans
            .map { it.copy(start = it.start + content.first, end = it.end + content.first) }
        if (start == end) {
            // A cursor behind the last word, with only spaces between, does not mean that word
            if (start > limit && start <= line.markerStart) return null
            if (spans.any { it.width == width && from in it.outerStart..it.outerEnd }) return Part(from, to, content, spans, width)
            while (from > content.first && isWordCharacter(from - 1)) from--
            while (to < limit && isWordCharacter(to)) to++
        } else {
            while (from < to && text[from].isWhitespace()) from++
            while (to > from && text[to - 1].isWhitespace()) to--
        }
        return if (from < to) Part(from, to, content, spans, width) else null
    }

    private fun isWordCharacter(index: Int): Boolean =
        text[index].isLetterOrDigit() || text[index].isSurrogate() || text[index] in "'\u2019-"

    /** Removes marks with only the cursor between them. Returns null if there are none. */
    private fun withoutEmptyMarks(width: Int): MarkdownSource? {
        val before = text.take(start).takeLastWhile { it == '*' }.length
        val after = text.drop(start).takeWhile { it == '*' }.length
        val count = minOf(before, after)
        val hasStyle = if (width == InlineMarkdown.BOLD) count >= width else count % 2 == 1
        if (!hasStyle || firstLine < 0 || start < lines[firstLine].start) return null
        return MarkdownSource(text.removeRange(start - width, start + width), start - width, start - width)
    }

    /** Replaces ranges and moves the selection with the text. Returns null if there is nothing to replace. */
    private fun replaced(replacements: List<Replacement>): MarkdownSource? {
        if (replacements.isEmpty()) return null
        // Sorting keeps the order of those that start at the same place
        val sorted = replacements.sortedBy { it.start }
        val result = StringBuilder()
        var position = 0
        sorted.forEach {
            result.append(text, position, it.start).append(it.text)
            position = it.end
        }
        result.append(text, position, text.length)
        return MarkdownSource(result.toString(), moved(start, sorted), moved(end, sorted))
    }

    private fun moved(position: Int, replacements: List<Replacement>): Int {
        var shift = 0
        replacements.forEach {
            if (position < it.start || (position == it.start && it.staysBehind)) return@forEach
            if (position < it.end) return it.start + shift + minOf(position - it.start, it.text.length)
            shift += it.text.length - (it.end - it.start)
        }
        return position + shift
    }

    private companion object {
        const val CHECKBOX = "[ ] "
        const val BULLET_GROUP = 1
        const val CHECKBOX_GROUP = 2
        val ITEM = Regex("""^(\s*(?:[-*+]|\d{1,9}[.)])(?:\s+|$))(\[[ xX]](?:\s+|$))?""")
        val HEADING = Regex("""^\s{0,3}#{1,6}(?:\s+|$)""")
        val NUMBER = Regex("""\d+""")
        val MARKER_AT_END = Regex("""(?:^|\s+)\^[A-Za-z0-9-]+\s*$""")
    }
}
