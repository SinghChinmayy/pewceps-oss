package me.chinmaysingh.pewceps.feature.body.reminder

import me.chinmaysingh.pewceps.feature.body.data.Site
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BodyReminderModuleTest {
    @Test
    fun `a weight reminder is skipped once weight is logged, a measurements one once another site is`() {
        assertTrue(alreadyLogged(ReminderKind.WEIGHT, setOf(Site.WEIGHT)))
        assertFalse(alreadyLogged(ReminderKind.WEIGHT, setOf(Site.WAIST)))
        assertTrue(alreadyLogged(ReminderKind.MEASUREMENTS, setOf(Site.WAIST)))
        assertFalse(alreadyLogged(ReminderKind.MEASUREMENTS, setOf(Site.WEIGHT)))
        assertFalse(alreadyLogged(ReminderKind.MEASUREMENTS, emptySet()))
    }
}
