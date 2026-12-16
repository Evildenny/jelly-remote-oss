package dev.jellyremote.ui.livetv

import dev.jellyremote.data.livetv.Program
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class LiveTvFormattingTest {

    @Test
    fun initialsIgnoreProviderTags() {
        assertEquals("HC", channelInitials("(US) (CX) Hallmark Channel (East)"))
        assertEquals("CNN", channelInitials("CNN"))
        assertEquals("BN", channelInitials("BBC-News"))
        assertEquals("BN", channelInitials("[UK] BBC-News"))
        assertEquals("((", channelInitials("(()"))
    }

    @Test
    fun programProgressAndAiring() {
        val start = LocalDateTime.of(2026, 12, 12, 16, 0)
        val program = Program("p", "c", "Show", null, null, start, start.plusHours(2), null)
        assertTrue(program.isAiringAt(start))
        assertFalse(program.isAiringAt(start.plusHours(2)))
        assertEquals(0.5f, program.progressAt(start.plusHours(1)), 0.001f)
        assertEquals(1f, program.progressAt(start.plusHours(3)), 0.001f)
    }
}
