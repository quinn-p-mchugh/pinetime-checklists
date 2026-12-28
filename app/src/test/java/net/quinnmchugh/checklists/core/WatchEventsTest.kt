package net.quinnmchugh.checklists.core

import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchEventsTest {
    private val now = LocalDateTime.of(2026, 3, 20, 12, 0)
    private val list = ListState("Morning", 240, now.toLocalSeconds(), listOf(ItemState("Stretch", false)))

    private fun corrections(list: ListState, time: LocalDateTime): List<LocalDate> {
        val event = WatchEvent(list.itemIds().single(), time.toLocalSeconds(), true)
        return WatchEvents.apply(listOf(list), listOf(event), now).corrections.map { it.date }
    }

    @Test
    fun `corrects days of the last two weeks only`() {
        assertEquals(listOf(LocalDate.of(2026, 3, 7)), corrections(list, now.minusDays(13)))
        assertEquals(emptyList<LocalDate>(), corrections(list, now.minusDays(15)))
    }

    @Test
    fun `does not correct frozen days`() {
        val frozen = list.copy(frozenDay = LocalDate.of(2026, 3, 18).toEpochDay())
        assertEquals(emptyList<LocalDate>(), corrections(frozen, now.minusDays(2)))
        assertEquals(listOf(LocalDate.of(2026, 3, 19)), corrections(frozen, now.minusDays(1)))
    }
}
