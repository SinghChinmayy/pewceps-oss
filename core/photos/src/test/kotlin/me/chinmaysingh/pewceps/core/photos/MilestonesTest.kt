package me.chinmaysingh.pewceps.core.photos

import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MilestonesTest {
    private val today = LocalDate.of(2026, 12, 12)
    private var created = 0L

    private fun photo(id: String, daysAgo: Long, createdAt: Long = ++created) =
        ProgressPhoto(id, Pose.FRONT, today.minusDays(daysAgo), File("/fake/$id.jpg"), createdAt)

    private val after = photo("after", 0)

    @Test
    fun `an exact match is picked`() {
        val target = photo("t", 90)

        assertEquals(target, milestoneBefore(listOf(photo("a", 20), target, photo("b", 200)), after, 90))
    }

    @Test
    fun `the closest photo within 10 days wins on either side of the target`() {
        val near = photo("near", 85)
        val far = photo("far", 100)

        assertEquals(near, milestoneBefore(listOf(far, near), after, 90))
        assertEquals(photo("x", 97).id, milestoneBefore(listOf(photo("x", 97), photo("y", 60)), after, 90)?.id)
    }

    @Test
    fun `exactly 10 days away still counts`() {
        assertEquals("edge", milestoneBefore(listOf(photo("edge", 100)), after, 90)?.id)
        assertEquals("edge", milestoneBefore(listOf(photo("edge", 80)), after, 90)?.id)
    }

    @Test
    fun `more than 10 days away is null`() {
        assertNull(milestoneBefore(listOf(photo("a", 101), photo("b", 79)), after, 90))
    }

    @Test
    fun `a tie prefers the earlier photo`() {
        val earlier = photo("earlier", 95)
        val later = photo("later", 85)

        assertEquals(earlier, milestoneBefore(listOf(later, earlier), after, 90))
        assertEquals(earlier, milestoneBefore(listOf(earlier, later), after, 90))
    }

    @Test
    fun `a tie on the same day prefers the earlier created`() {
        val first = photo("first", 90, createdAt = 1)
        val second = photo("second", 90, createdAt = 2)

        assertEquals(first, milestoneBefore(listOf(second, first), after, 90))
    }

    @Test
    fun `after is never its own milestone`() {
        val other = photo("other", 5)

        assertEquals(other, milestoneBefore(listOf(after, other), after, 0))
        assertNull(milestoneBefore(listOf(after), after, 0))
    }

    @Test
    fun `an empty list gives null`() {
        assertNull(milestoneBefore(emptyList(), after, 30))
        assertNull(firstBefore(emptyList(), after))
    }

    @Test
    fun `first is the oldest photo without after`() {
        val oldest = photo("oldest", 400)

        assertEquals(oldest, firstBefore(listOf(after, photo("mid", 100), oldest, photo("new", 3)), after))
    }

    @Test
    fun `first breaks a date tie by earliest created`() {
        val a = photo("a", 50, createdAt = 1)
        val b = photo("b", 50, createdAt = 2)

        assertEquals(a, firstBefore(listOf(b, a), after))
    }

    @Test
    fun `first with only after in the list is null`() {
        assertNull(firstBefore(listOf(after), after))
    }

    @Test
    fun `milestones come in display order with their day counts`() {
        assertEquals(
            listOf<Int?>(null, 365, 182, 90, 60, 30),
            Milestone.entries.map { it.days },
        )
        assertEquals(
            listOf("First", "OneYear", "SixMonths", "Days90", "Days60", "Days30"),
            Milestone.entries.map { it.name },
        )
    }
}
