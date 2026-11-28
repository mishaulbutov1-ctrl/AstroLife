package com.astrolife.app
import org.junit.Test
import org.junit.Assert.*
class AutoUpdateScheduleTest {
    @Test fun allReadinessCombinations() {
        val s = AutoUpdateSchedule()
        for (mask in 0..31) {
            val flags = (0..4).map { mask and (1 shl it) != 0 }
            assertEquals(mask == 15, s.due(4000, flags[0],flags[1],flags[2],flags[3],flags[4]))
        }
    }
    @Test fun cooldowns() {
        val s = AutoUpdateSchedule()
        fun due(t: Long) = s.due(t,true,true,true,true,false)
        assertTrue(due(0)); assertFalse(due(-1))
        s.record(1000,true); assertFalse(due(21600999)); assertTrue(due(21601000))
        s.record(2000,false); assertFalse(due(901999)); assertTrue(due(902000))
        s.reset(); assertTrue(due(0))
        s.record(Long.MAX_VALUE,true); assertFalse(due(Long.MAX_VALUE-1)); assertTrue(due(Long.MAX_VALUE))
    }
}
