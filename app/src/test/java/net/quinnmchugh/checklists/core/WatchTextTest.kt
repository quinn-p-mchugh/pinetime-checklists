package net.quinnmchugh.checklists.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchTextTest {
    private fun convert(text: String) = WatchText.convert(text, 60)

    @Test
    fun `removes markdown and emoji`() {
        assertEquals("Read the guide", convert("**Read** [the guide](https://example.com) 📚"))
        assertEquals("Call Sam", convert("Call [[people/Sam|Sam]]"))
        assertEquals("Water plants", convert("🪴 Water plants ✅"))
    }

    @Test
    fun `replaces letters the watch does not have`() {
        assertEquals("Creme brulee, don't - 1/2 cup", convert("Crème brûlée, don’t — ½ cup"))
        assertEquals("??", convert("茶道"))
        assertEquals("?", convert("🎉"))
    }

    @Test
    fun `cuts long text`() = assertEquals("abc", WatchText.convert("abc defgh", 4))
}
