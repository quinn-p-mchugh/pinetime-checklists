package net.quinnmchugh.checklists.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * When a list clears, and which day a moment belongs to for that list.
 *
 * @property time The time of day.
 * @property days The days on which the list clears. There is at least one.
 */
data class ResetSchedule(val time: LocalTime, val days: Set<DayOfWeek> = EVERY_DAY) {
    init {
        require(days.isNotEmpty()) { "A list must clear on at least one day" }
    }

    /** The other days, with one bit for each. The lowest bit is Monday. */
    val skippedDays: Int get() = (EVERY_DAY - days).sumOf { 1 shl it.ordinal }

    /**
     * Finds the day a moment belongs to.
     *
     * With a reset at 04:00, a check at 01:00 on Tuesday still belongs to Monday. If the list does not clear on the
     * weekend, a check on Sunday still belongs to Friday.
     *
     * Args:
     *   moment: The local time in question.
     *
     * Returns:
     *   The date on which the list last cleared.
     */
    fun dayOf(moment: LocalDateTime): LocalDate {
        val date = moment.toLocalDate()
        val latest = if (moment.toLocalTime() < time) date.minusDays(1) else date
        return generateSequence(latest) { it.minusDays(1) }.first { it.dayOfWeek in days }
    }

    /** Finds the next time the list clears after a moment. */
    fun nextReset(moment: LocalDateTime): LocalDateTime = nextDay(dayOf(moment)).atTime(time)

    /** Finds the next date on which the list clears after another date. */
    fun nextDay(date: LocalDate): LocalDate =
        generateSequence(date.plusDays(1)) { it.plusDays(1) }.first { it.dayOfWeek in days }

    companion object {
        val EVERY_DAY: Set<DayOfWeek> = DayOfWeek.entries.toSet()

        /** Creates a schedule from the days it leaves out. See [ResetSchedule.skippedDays]. */
        fun of(time: LocalTime, skippedDays: Int): ResetSchedule =
            ResetSchedule(time, EVERY_DAY.filter { skippedDays and (1 shl it.ordinal) == 0 }.toSet())
    }
}
