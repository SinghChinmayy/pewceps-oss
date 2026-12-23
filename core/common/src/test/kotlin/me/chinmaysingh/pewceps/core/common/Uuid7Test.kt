package me.chinmaysingh.pewceps.core.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Uuid7Test {
    private val format =
        Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    @Test
    fun `matches the RFC 9562 version 7 format in lowercase`() {
        val id = Uuid7.next(1_700_000_000_000L)
        assertTrue(format.matches(id), "not a UUIDv7: $id")
        assertEquals(36, id.length)
    }

    @Test
    fun `first 48 bits hold the timestamp passed in`() {
        val millis = 1_700_000_123_456L
        val id = Uuid7.next(millis)
        val timestampHex = id.take(8) + id.substring(9, 13)
        assertEquals(millis, timestampHex.toLong(16))
    }

    @Test
    fun `same millisecond calls are strictly increasing and unique`() {
        val millis = 1_700_000_000_000L
        val ids = List(10_000) { Uuid7.next(millis) }
        for (i in 1 until ids.size) {
            assertTrue(ids[i] > ids[i - 1], "not increasing at $i: ${ids[i - 1]} then ${ids[i]}")
        }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `an earlier clock reading still sorts after the previous id`() {
        val first = Uuid7.next(1_700_000_000_500L)
        val second = Uuid7.next(1_700_000_000_000L)
        assertTrue(second > first, "clock going back broke ordering: $first then $second")
    }
}
