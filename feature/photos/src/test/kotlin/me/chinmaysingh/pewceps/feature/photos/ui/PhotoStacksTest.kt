package me.chinmaysingh.pewceps.feature.photos.ui

import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PhotoStacksTest {
    private val d24 = LocalDate.of(2026, 9, 24)
    private val d23 = LocalDate.of(2026, 9, 23)

    private fun photo(id: String, pose: Pose?, date: LocalDate, createdAt: Long) =
        ProgressPhoto(id, pose, date, File("/fake/$id.jpg"), createdAt)

    private fun stack(photos: List<ProgressPhoto>) =
        stackByPoseAndDay(photos) { PhotoTile(it.id, it.file, it.pose, "Thu 24 Sep") }

    private fun List<GridItem>.shape() = map {
        when (it) {
            is SingleItem -> it.tile.id
            is StackItem -> it.tiles.joinToString("+", "[", "]") { t -> t.id }
        }
    }

    @Test
    fun `an empty list gives no items`() {
        assertTrue(stack(emptyList()).isEmpty())
    }

    @Test
    fun `labelled photos of the same pose on the same day collapse into one stack`() {
        val items = stack(
            listOf(
                photo("a", Pose.FRONT, d24, 3),
                photo("b", Pose.FRONT, d24, 2),
                photo("c", Pose.FRONT, d24, 1),
            ),
        )
        assertEquals(listOf("[a+b+c]"), items.shape())
        val stack = assertIs<StackItem>(items.single())
        assertEquals(Pose.FRONT, stack.pose)
        assertEquals(3, stack.count)
    }

    @Test
    fun `a different pose does not stack`() {
        val items = stack(listOf(photo("a", Pose.FRONT, d24, 2), photo("b", Pose.BACK, d24, 1)))
        assertEquals(listOf("a", "b"), items.shape())
    }

    @Test
    fun `a different day does not stack`() {
        val items = stack(listOf(photo("a", Pose.FRONT, d24, 2), photo("b", Pose.FRONT, d23, 1)))
        assertEquals(listOf("a", "b"), items.shape())
    }

    @Test
    fun `unlabelled photos never stack`() {
        val items = stack(listOf(photo("a", null, d24, 3), photo("b", null, d24, 2), photo("c", Pose.FRONT, d24, 1)))
        assertEquals(listOf("a", "b", "c"), items.shape())
        assertTrue(items.all { it is SingleItem })
    }

    @Test
    fun `a lone labelled photo stays a normal tile`() {
        assertIs<SingleItem>(stack(listOf(photo("a", Pose.FRONT, d24, 1))).single())
    }

    @Test
    fun `the newest photo is the cover and leads the stack`() {
        // Input deliberately not in capture order.
        val items = stack(listOf(photo("old", Pose.FRONT, d24, 1), photo("new", Pose.FRONT, d24, 9), photo("mid", Pose.FRONT, d24, 5)))
        val stack = assertIs<StackItem>(items.single())
        assertEquals("new", stack.cover.id)
        assertEquals(listOf("new", "mid", "old"), stack.tiles.map { it.id })
    }

    @Test
    fun `order is kept and a stack takes the place of its newest member`() {
        val items = stack(
            listOf(
                photo("s1", Pose.BACK, d24, 9),
                photo("f-new", Pose.FRONT, d24, 8),
                photo("x", null, d24, 7),
                photo("f-old", Pose.FRONT, d24, 6),
                photo("s2", Pose.BACK, d24, 5),
            ),
        )
        assertEquals(listOf("[s1+s2]", "[f-new+f-old]", "x"), items.shape())
    }

    @Test
    fun `when the newest member is not first the stack moves to it`() {
        val items = stack(
            listOf(
                photo("a", Pose.FRONT, d24, 1),
                photo("b", Pose.BACK, d24, 2),
                photo("c", Pose.FRONT, d24, 3),
            ),
        )
        assertEquals(listOf("b", "[c+a]"), items.shape())
    }

    @Test
    fun `stacks keep their day apart`() {
        val items = stack(
            listOf(
                photo("a", Pose.FRONT, d24, 4),
                photo("b", Pose.FRONT, d24, 3),
                photo("c", Pose.FRONT, d23, 2),
                photo("d", Pose.FRONT, d23, 1),
            ),
        )
        assertEquals(listOf("[a+b]", "[c+d]"), items.shape())
        assertEquals(listOf(d24.toEpochDay(), d23.toEpochDay()), items.map { (it as StackItem).epochDay })
    }

    @Test
    fun `stack keys are stable per day and pose`() {
        val items = stack(listOf(photo("a", Pose.FRONT, d24, 2), photo("b", Pose.FRONT, d24, 1)))
        assertEquals("stack-${d24.toEpochDay()}-front", items.single().key)
    }
}
