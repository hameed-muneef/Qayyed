package app.qayyid.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * One reminder run marks every account it named, in one map built before anything is written. The run used to write each
 * account on its own after posting the notification, so a kill between two accounts left the rest to be reminded again
 * the same day.
 */
class ReminderFiredAllTest {
    private val today = "2026-11-29"
    private val a = "p1|RECEIVABLE|YER"
    private val b = "p2|RECEIVABLE|YER"
    private val c = "p3|RECEIVABLE|YER"

    private val settings = ReminderSettings()
        .withInterval(a, 7).let { it as ReminderSettings.Change.Ok }.settings
        .withInterval(b, 14).let { it as ReminderSettings.Change.Ok }.settings

    @Test fun everyAccountTheRunNamedIsMarkedWithTheSameDay() {
        val next = settings.firedAll(listOf(a, b), today)
        assertEquals(2, next.size)
        assertEquals(today, next.getValue(a).lastRemindedAt)
        assertEquals(today, next.getValue(b).lastRemindedAt)
        assertTrue(c !in next, "an account not named is not in the map")
    }

    @Test fun theSettingsItWasGivenAreNotChanged() {
        settings.firedAll(listOf(a, b), today)
        assertNull(settings.state(a).lastRemindedAt, "building the states must not write into the settings read")
        assertEquals(7, settings.state(a).intervalDays)
    }

    @Test fun whatEachAccountAlreadyCarriedIsKept() {
        val next = settings.firedAll(listOf(a, b), today)
        assertEquals(7, next.getValue(a).intervalDays, "the interval is not lost by a reminder")
        assertEquals(14, next.getValue(b).intervalDays)
    }

    @Test fun noAccountsMeansNoWrite() {
        assertTrue(settings.firedAll(emptyList(), today).isEmpty())
    }

    @Test fun anImpossibleDateMarksNobodyRatherThanTheWrongDay() {
        val next = settings.firedAll(listOf(a), "not a date")
        assertNull(next.getValue(a).lastRemindedAt, "an invalid date marks nobody")
    }
}
