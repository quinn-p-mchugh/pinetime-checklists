package net.quinnmchugh.checklists.core

/** The bold and italic parts of a line of markdown. It follows the rules of CommonMark. */
class InlineMarkdown(private val text: String) {
    /**
     * A bold or italic part.
     *
     * @property start Where its content starts, after the "*" or "_".
     * @property end Where its content ends.
     * @property width How many characters mark each side: 2 for bold, 1 for italic.
     */
    data class Span(val start: Int, val end: Int, val width: Int) {
        val outerStart: Int get() = start - width
        val outerEnd: Int get() = end + width
    }

    /** A row of "*" or "_". The characters that are not used up yet start at [start]. */
    private class Delimiter(val char: Char, var start: Int, val length: Int, val canOpen: Boolean, val canClose: Boolean) {
        var count = length

        /** Whether this can start what [closer] ends. The rule about 3 keeps "**a*b**" from being split in the middle. */
        fun matches(closer: Delimiter): Boolean {
            val isAmbiguous = canClose || closer.canOpen
            val isUneven = (length + closer.length) % 3 == 0 && (length % 3 != 0 || closer.length % 3 != 0)
            return count > 0 && canOpen && char == closer.char && !(isAmbiguous && isUneven)
        }
    }

    /** The bold and italic parts. They can be nested, but never overlap otherwise. */
    val spans: List<Span> = findSpans(findDelimiters())

    /** The text without the characters that mark bold and italic parts. */
    val plain: String get() = text.filterIndexed { index, _ -> !isMark(index) }

    /** Whether a character marks a bold or italic part. */
    fun isMark(index: Int): Boolean =
        spans.any { index in it.outerStart until it.start || index in it.end until it.outerEnd }

    private fun findDelimiters(): List<Delimiter> {
        val result = mutableListOf<Delimiter>()
        var index = 0
        while (index < text.length) {
            val literal = LITERAL.matchAt(text, index)
            val char = text[index]
            when {
                literal != null -> index = literal.range.last + 1
                char == '*' || char == '_' -> {
                    val end = (index until text.length).firstOrNull { text[it] != char } ?: text.length
                    result += delimiterAt(index, end)
                    index = end
                }
                else -> index++
            }
        }
        return result
    }

    private fun delimiterAt(start: Int, end: Int): Delimiter {
        val before = text.getOrElse(start - 1) { ' ' }
        val after = text.getOrElse(end) { ' ' }
        val touchesNext = !after.isWhitespace() && (after.isLetterOrDigit() || !before.isLetterOrDigit())
        val touchesPrevious = !before.isWhitespace() && (before.isLetterOrDigit() || !after.isLetterOrDigit())
        // An underscore inside a word, like in "file_name", marks nothing
        val isWordMark = text[start] == '*'
        return Delimiter(
            text[start],
            start,
            end - start,
            canOpen = touchesNext && (isWordMark || !before.isLetterOrDigit()),
            canClose = touchesPrevious && (isWordMark || !after.isLetterOrDigit()),
        )
    }

    private fun findSpans(delimiters: List<Delimiter>): List<Span> {
        val result = mutableListOf<Span>()
        delimiters.forEachIndexed { index, closer ->
            while (closer.canClose && closer.count > 0) {
                val openerIndex = (index - 1 downTo 0).firstOrNull { delimiters[it].matches(closer) } ?: break
                val opener = delimiters[openerIndex]
                val width = if (opener.count >= 2 && closer.count >= 2) 2 else 1
                result += Span(opener.start + opener.count, closer.start, width)
                opener.count -= width
                closer.count -= width
                closer.start += width
                (openerIndex + 1 until index).forEach { delimiters[it].count = 0 }
            }
        }
        return result
    }

    companion object {
        const val BOLD = 2
        const val ITALIC = 1

        /** Escaped characters, code, the address of a link, and web addresses. Nothing in them is bold or italic. */
        private val LITERAL = Regex("""\\[*_`\\]|(`+)(?!`).+?(?<!`)\1(?!`)|]\([^)]*\)|https?://\S*[^\s*_]""")
    }
}
