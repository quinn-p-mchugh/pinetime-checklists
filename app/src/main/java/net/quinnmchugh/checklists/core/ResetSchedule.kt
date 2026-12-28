package net.quinnmchugh.checklists.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Works out which day a moment belongs to for a list that clears at a set time. */
object ResetSchedule {
    /**
     * Finds the day a moment belongs to.
     *
     * With a reset at 04:00, a check at 01:00 on Tuesday still belongs to Monday.
     *
     * Args:
     *   reset: When the list clears.
     *   moment: The local time in question.
     *
     * Returns:
     *   The date on which that day started.
     */
    fun dayOf(reset: LocalTime, moment: LocalDateTime): LocalDate =
        if (moment.toLocalTime() < reset) moment.toLocalDate().minusDays(1) else moment.toLocalDate()

    /** Finds the next time a list clears after a moment. */
    fun nextReset(reset: LocalTime, moment: LocalDateTime): LocalDateTime = dayOf(reset, moment).plusDays(1).atTime(reset)
}
