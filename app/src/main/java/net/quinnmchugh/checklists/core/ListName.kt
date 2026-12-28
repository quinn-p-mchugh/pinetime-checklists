package net.quinnmchugh.checklists.core

/** What is wrong with the name of a list. */
enum class NameProblem { EMPTY, CHARACTERS, DOT, LENGTH, TAKEN }

/** Checks names of lists, which are also file names. */
object ListName {
    private const val EXTENSION = ".md"
    private const val MAX_BYTES = 200

    /** The characters that Android replaces in file names, because memory cards and Windows do not allow them. */
    const val FORBIDDEN = "\" * / : < > ? \\ |"

    /** Removes spaces around a name, and ".md" if someone typed it. */
    fun clean(name: String): String = name.trim().let {
        if (it.endsWith(EXTENSION, ignoreCase = true)) it.dropLast(EXTENSION.length).trimEnd() else it
    }

    /**
     * Checks a name.
     *
     * Args:
     *   name: The name, as [clean] returns it.
     *   taken: The names of the other files. Storage on Android does not tell apart uppercase and lowercase.
     *
     * Returns:
     *   What is wrong with it, or null if it can be used.
     */
    fun problem(name: String, taken: Collection<String>): NameProblem? = when {
        name.isEmpty() -> NameProblem.EMPTY
        name.any { it.isISOControl() || (it != ' ' && it in FORBIDDEN) } -> NameProblem.CHARACTERS
        name.startsWith(".") -> NameProblem.DOT
        name.encodeToByteArray().size > MAX_BYTES -> NameProblem.LENGTH
        taken.any { it.equals(name, ignoreCase = true) } -> NameProblem.TAKEN
        else -> null
    }
}
