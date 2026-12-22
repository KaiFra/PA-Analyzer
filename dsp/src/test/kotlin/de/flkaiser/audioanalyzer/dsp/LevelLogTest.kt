package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.log10
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LevelLogTest {

    private val zone = ZoneId.of("Europe/Berlin")

    private fun reading(laeq: Double, lceq: Double = laeq + 5, peak: Double = laeq + 15, duration: Double = 0.1) = LevelReading(
        timeSec = 0.0, durationSec = duration, laDb = laeq, lcDb = lceq, lzDb = lceq, laeqDb = laeq, lceqDb = lceq,
        lafMaxDb = laeq + 2, lcPeakDb = peak, laeqTotalDb = laeq, lcPeakMaxDb = peak, inputPeakDbfs = -10.0,
    )

    private fun epoch(hour: Int, minute: Int, second: Int = 0) =
        LocalDateTime.of(2026, 7, 4, hour, minute, second).atZone(zone).toEpochSecond()

    /** Logs [seconds] seconds of a constant level starting at [startEpochSec], ten readings per second. */
    private fun LevelLog.fill(startEpochSec: Long, seconds: Int, laeq: Double, peak: Double = laeq + 15) {
        for (s in 0 until seconds) for (r in 0 until 10) add(reading(laeq, peak = peak), (startEpochSec + s) * 1000 + r * 100 + 50)
        flush()
    }

    @Test
    fun readingsAreCollectedIntoSeconds() {
        val log = LevelLog(zone = zone)
        val t = epoch(20, 0)
        for (r in 0 until 10) log.add(reading(if (r < 5) 90.0 else 80.0), t * 1000 + r * 100)
        log.add(reading(70.0), (t + 1) * 1000)
        log.flush()
        assertEquals(2, log.entries.size)
        assertEquals(10 * log10((1e9 + 1e8) / 2), log.entries[0].laeqDb, 1e-9)
        assertEquals(92.0, log.entries[0].lafMaxDb, 1e-9)
        assertEquals(105.0, log.entries[0].lcPeakDb, 1e-9)
        assertEquals(t, log.entries[0].epochSec)
        assertEquals(70.0, log.entries[1].laeqDb, 1e-9)
    }

    @Test
    fun correctionIsAddedToEveryLevel() {
        val log = LevelLog(correctionDb = 4.0, zone = zone)
        log.fill(epoch(20, 0), 2, 90.0)
        val s = log.entries.first()
        assertEquals(94.0, s.laeqDb, 1e-9)
        assertEquals(99.0, s.lceqDb, 1e-9)
        assertEquals(109.0, s.lcPeakDb, 1e-9)
    }

    @Test
    fun movingLeqCoversThirtyMinutes() {
        val log = LevelLog(zone = zone)
        val t = epoch(20, 0)
        log.fill(t, 1800, 100.0)
        log.fill(t + 1800, 1800, 90.0)
        assertEquals(90.0, log.movingLaeq(), 1e-6)
        assertEquals(10 * log10((1e10 + 1e9) / 2), log.movingLaeq(nowEpochSec = t + 2699), 1e-6)
        assertEquals(10 * log10((1e10 + 1e9) / 2), log.totalLaeq(), 1e-6)
    }

    @Test
    fun blocksStartOnTheFullAndHalfHour() {
        val log = LevelLog(zone = zone)
        // Starts at 20:10 and runs until 21:05: blocks 20:00, 20:30 and 21:00.
        val start = epoch(20, 10)
        log.fill(start, 20 * 60, 95.0)
        log.fill(start + 20 * 60, 30 * 60, 101.0, peak = 137.0)
        log.fill(start + 50 * 60, 5 * 60, 85.0)
        val blocks = log.blocks()
        assertEquals(listOf(epoch(20, 0), epoch(20, 30), epoch(21, 0)), blocks.map { it.startEpochSec })
        assertEquals(95.0, blocks[0].laeqDb, 1e-6)
        assertEquals(20.0 / 30, blocks[0].coverage, 1e-9)
        assertEquals(101.0, blocks[1].laeqDb, 1e-6)
        assertEquals(137.0, blocks[1].lcPeakMaxDb, 1e-9)
        assertEquals(1.0, blocks[1].coverage, 1e-9)
        assertEquals(5.0 / 30, blocks[2].coverage, 1e-9)
    }

    @Test
    fun blocksFollowLocalTimeInZonesWithHalfHourOffsets() {
        val india = ZoneId.of("Asia/Kolkata") // UTC+5:30
        val log = LevelLog(zone = india)
        val t = LocalDateTime.of(2026, 1, 1, 20, 45).atZone(india).toEpochSecond()
        assertEquals(LocalDateTime.of(2026, 1, 1, 20, 30).atZone(india).toEpochSecond(), log.blockStartOf(t))
        val utc = LevelLog(zone = ZoneOffset.UTC)
        assertEquals(1800L, utc.blockStartOf(1800L + 1799))
    }

    @Test
    fun statusComparesWithTheLimits() {
        assertEquals(LevelStatus.OK, LevelLog.statusOf(90.0, 120.0))
        assertEquals(LevelStatus.WARNING, LevelLog.statusOf(97.0, 120.0))
        assertEquals(LevelStatus.WARNING, LevelLog.statusOf(90.0, 133.0))
        assertEquals(LevelStatus.EXCEEDED, LevelLog.statusOf(99.5, 120.0))
        assertEquals(LevelStatus.EXCEEDED, LevelLog.statusOf(90.0, 136.0))

        val log = LevelLog(zone = zone)
        log.fill(epoch(20, 0), 60, 100.0)
        assertEquals(LevelStatus.EXCEEDED, log.status())
    }

    @Test
    fun csvHasSecondsAndBlocks() {
        val log = LevelLog(correctionDb = 2.0, zone = zone)
        log.fill(epoch(20, 29, 58), 3, 90.0)
        val csv = log.toCsv()
        assertTrue(csv.contains("# Correction K1: 2.0 dB"))
        assertTrue(csv.contains("2026-07-04 20:29:58,92.0,97.0,94.0,107.0,92.0"), csv)
        assertTrue(csv.contains("2026-07-04 20:30:00,92.0"), csv)
        assertTrue(csv.contains("2026-07-04 20:00:00,2026-07-04 20:30:00,92.0,107.0,0"), csv)
        assertTrue(csv.contains("2026-07-04 20:30:00,2026-07-04 21:00:00,92.0,107.0,0"), csv)
    }

    @Test
    fun emptyLogHasNoValues() {
        val log = LevelLog(zone = zone)
        assertTrue(log.isEmpty)
        assertTrue(log.movingLaeq().isNaN())
        assertTrue(log.totalLaeq().isNaN())
        assertTrue(log.maxLcPeak().isNaN())
        assertEquals(LevelStatus.OK, log.status())
        assertTrue(log.blocks().isEmpty())
        log.fill(epoch(20, 0), 1, 80.0)
        log.clear()
        assertTrue(log.isEmpty)
    }
}
