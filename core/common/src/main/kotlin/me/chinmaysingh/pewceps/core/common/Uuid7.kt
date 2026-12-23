package me.chinmaysingh.pewceps.core.common

import java.security.SecureRandom

/**
 * RFC 9562 UUIDv7 generator.
 *
 * Layout: 48-bit unix millis | version 7 | 12-bit counter (`rand_a`) | variant 10 | 62 random bits.
 *
 * Monotonic within one process: when the clock has not advanced (or went back), the counter is
 * incremented instead. If the counter overflows, the timestamp is bumped by 1 ms. Ids therefore
 * sort in creation order as plain strings. Thread-safe.
 */
object Uuid7 {
    private const val COUNTER_MAX = 0xFFF
    private const val COUNTER_INITIAL_MASK = 0x7FF // keep the top bit clear so there is headroom to count up
    private const val VERSION_7 = 0x7000L
    private const val VARIANT = Long.MIN_VALUE // top two bits 10 after the random mask below
    private const val RAND_B_MASK = 0x3FFF_FFFF_FFFF_FFFFL

    private val random = SecureRandom()
    private val lock = Any()
    private var lastMillis = Long.MIN_VALUE
    private var counter = 0

    fun next(nowMillis: Long = System.currentTimeMillis()): String {
        val timestamp: Long
        val count: Int
        synchronized(lock) {
            if (nowMillis > lastMillis) {
                lastMillis = nowMillis
                counter = random.nextInt() and COUNTER_INITIAL_MASK
            } else if (counter < COUNTER_MAX) {
                counter++
            } else {
                lastMillis++
                counter = random.nextInt() and COUNTER_INITIAL_MASK
            }
            timestamp = lastMillis
            count = counter
        }
        val high = (timestamp shl 16) or VERSION_7 or count.toLong()
        val low = VARIANT or (random.nextLong() and RAND_B_MASK)
        return format(high, low)
    }

    private fun format(high: Long, low: Long): String {
        val h = high.toULong().toString(16).padStart(16, '0')
        val l = low.toULong().toString(16).padStart(16, '0')
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12)}-${l.substring(0, 4)}-${l.substring(4)}"
    }
}
