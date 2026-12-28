package net.quinnmchugh.checklists.core

import java.text.Normalizer

/** Converts text to what the watch can display: plain letters, digits, and common punctuation. */
object WatchText {
    private val LINK = Regex("""!?\[([^\]]*)]\([^)]*\)""")
    private val WIKI_LINK = Regex("""\[\[(?:[^\]|]*\|)?([^\]]*)]]""")
    private val OTHER_MARKS = Regex("""(~~|==|`)(.+?)\1""")
    private val COMBINING_MARKS = Regex("""\p{M}+""")
    private val SPACES = Regex(""" {2,}""")
    private val REPLACEMENTS = mapOf(
        '\u2018' to "'", '\u2019' to "'", '\u201C' to "\"", '\u201D' to "\"",
        '\u2013' to "-", '\u2014' to "-", '\u2026' to "...", '\u00A0' to " ",
        '\u00D7' to "x", '\u2022' to "-", '\u2192' to "->",
        '\u00DF' to "ss", '\u00E6' to "ae", '\u00C6' to "AE", '\u00F8' to "o", '\u00D8' to "O",
        '\u0153' to "oe", '\u0152' to "OE", '\u0142' to "l", '\u0141' to "L",
        '\u00BD' to "1/2", '\u00BC' to "1/4", '\u00BE' to "3/4",
    )

    /**
     * Converts a text for the watch.
     *
     * Emoji disappear, and any other character the watch cannot show becomes "?".
     *
     * Args:
     *   text: The text, which may contain markdown.
     *   maxLength: The most characters the watch accepts.
     *
     * Returns:
     *   The text, cut to the length. It is "?" if nothing can be shown.
     */
    fun convert(text: String, maxLength: Int): String {
        val replaced = withoutMarkdown(text).map { REPLACEMENTS[it] ?: it.toString() }.joinToString("")
        val plain = Normalizer.normalize(replaced, Normalizer.Form.NFD).replace(COMBINING_MARKS, "")
        val shown = buildString { plain.codePoints().forEach { append(convertCodePoint(it)) } }
        return shown.replace(SPACES, " ").trim().take(maxLength).trimEnd().ifEmpty { "?" }
    }

    private fun withoutMarkdown(text: String): String =
        InlineMarkdown(text.replace(WIKI_LINK, "$1").replace(LINK, "$1")).plain.replace(OTHER_MARKS, "$2")

    private fun convertCodePoint(codePoint: Int): String = when {
        codePoint in 0x20..0x7E -> codePoint.toChar().toString()
        codePoint == '\t'.code -> " "
        isEmojiPart(codePoint) -> ""
        else -> "?"
    }

    private fun isEmojiPart(codePoint: Int): Boolean =
        codePoint == 0x200D || codePoint in 0xFE00..0xFE0F || codePoint in 0x1F000..0x1FAFF || codePoint in 0xE0020..0xE007F ||
            Character.getType(codePoint) == Character.OTHER_SYMBOL.toInt()
}
