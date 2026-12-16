package dev.jellyremote

import dev.jellyremote.util.TICKS_PER_MILLISECOND
import dev.jellyremote.util.formatTicks
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTicksTest {
    private fun seconds(s: Long) = s * 1000 * TICKS_PER_MILLISECOND

    @Test fun zero() = assertEquals("0:00", formatTicks(0))

    @Test fun underAnHour() = assertEquals("4:05", formatTicks(seconds(245)))

    @Test fun overAnHour() = assertEquals("1:02:03", formatTicks(seconds(3723)))

    @Test fun negativeClampsToZero() = assertEquals("0:00", formatTicks(-5))
}
