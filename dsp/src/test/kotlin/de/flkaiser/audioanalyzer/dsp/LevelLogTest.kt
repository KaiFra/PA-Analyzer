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
    fun theCsvHasTheMovingLevelOfEveryRow() {
        val log = LevelLog(zone = zone)
        val t = epoch(20, 0)
        // A very loud half hour, then near silence, and a gap in between.
        log.fill(t, 1800, 130.0)
        log.fill(t + 1900, 1850, 20.0)
        val rows = log.toCsv().lines().filter { it.startsWith("2026") && it.count { c -> c == ',' } == 5 }
        assertEquals(3650, rows.size)
        for ((i, s) in log.entries.withIndex()) if (i % 97 == 0 || i > 3600) {
            val expected = String.format(java.util.Locale.ROOT, "%.1f", log.movingLaeq(nowEpochSec = s.epochSec))
            assertEquals(expected, rows[i].substringAfterLast(','), "row $i")
        }
        assertTrue(rows.last().endsWith(",20.0"), rows.last())
    }

    @Test
    fun gapsAreListedAndLeaveTheLevelsAlone() {
        val log = LevelLog(zone = zone)
        val t = epoch(20, 0)
        log.fill(t, 60, 90.0)
        log.fill(t + 61, 60, 90.0) // one second missing: no gap
        assertTrue(log.gaps().isEmpty())
        log.fill(t + 721, 10, 90.0) // ten minutes later
        assertEquals(listOf(LogGap(t + 121, t + 721)), log.gaps())
        assertEquals(600L, log.gaps().single().seconds)
        assertEquals(600L, log.missingSec())
        assertEquals(90.0, log.movingLaeq(), 1e-9)
        assertTrue(log.toCsv().contains("# Not logged\nstart,end,seconds\n2026-07-04 20:02:01,2026-07-04 20:12:01,600\n"), log.toCsv().takeLast(300))
        // Only what lies in the last 30 minutes counts as missing there.
        log.fill(t + 731, 1700, 90.0)
        assertEquals(1800L - 1710, log.missingSec())
        log.fill(t + 2431, 600, 90.0)
        assertEquals(0L, log.missingSec())
        assertEquals(1, log.gaps().size)
    }

    @Test
    fun aSecondIsLoggedOnceWhenTheMeterRestartsWithinIt() {
        val log = LevelLog(zone = zone)
        val t = epoch(20, 0)
        for (r in 0 until 5) log.add(reading(90.0), t * 1000 + r * 100)
        log.flush() // the meter stops
        log.flush()
        for (r in 5 until 10) log.add(reading(80.0), t * 1000 + r * 100)
        log.flush()
        assertEquals(1, log.size)
        assertEquals(10 * log10((1e9 + 1e8) / 2), log.entries.single().laeqDb, 1e-9)
    }

    @Test
    fun aSecondWithTwoMicrophonesKeepsBoth() {
        val log = LevelLog(zone = zone)
        val t = epoch(20, 0)
        log.add(reading(100.0, peak = 137.0), t * 1000 + 100, "usb")
        log.add(reading(60.0, peak = 70.0), t * 1000 + 900, "built-in") // unplugged
        log.add(reading(60.0, peak = 70.0), (t + 1) * 1000, "built-in")
        log.flush()
        assertEquals(listOf("usb", "built-in", "built-in"), log.entries.map { it.microphone })
        assertEquals(137.0, log.maxLcPeak(), 1e-9)
        assertEquals(LevelStatus.EXCEEDED, log.status())
        assertTrue(log.gaps().isEmpty())
    }

    @Test
    fun theCsvIsRightAfterTheClockWasSetBack() {
        val log = LevelLog(zone = zone)
        val t = epoch(20, 0)
        log.fill(t, 1800, 100.0)
        log.fill(t - 1800, 3600, 80.0) // the clock goes back an hour
        assertEquals(80.0, log.movingLaeq(), 1e-6)
        val last = log.toCsv().lines().last { it.count { c -> c == ',' } == 5 }
        assertTrue(last.endsWith(",80.0"), last)
    }

    @Test
    fun aNewCorrectionAppliesToTheWholeLog() {
        val log = LevelLog(zone = zone)
        val t = epoch(20, 0)
        log.fill(t, 5, 90.0)
        log.add(reading(90.0), (t + 5) * 1000)
        log.correctionDb = 3.0
        log.fill(t + 5, 5, 90.0)
        assertEquals(10, log.size)
        for (s in log.entries) {
            assertEquals(93.0, s.laeqDb, 1e-9)
            assertEquals(108.0, s.lcPeakDb, 1e-9)
        }
        log.correctionDb = 0.0
        assertEquals(90.0, log.totalLaeq(), 1e-9)
    }

    @Test
    fun aNewCalibrationCorrectsWhatItsMicrophoneHasLogged() {
        val log = LevelLog(correctionDb = 1.0, zone = zone)
        val t = epoch(20, 0)
        log.add(reading(90.0), t * 1000, "built-in")
        log.add(reading(80.0), (t + 1) * 1000, "usb")
        log.add(reading(80.0), (t + 2) * 1000, "usb") // still open
        log.recalibrate("usb", 10.0)
        log.add(reading(90.0), (t + 2) * 1000 + 100, "usb") // taken with the new calibration
        log.flush()
        assertEquals(listOf(91.0, 91.0, 91.0), log.entries.map { Math.round(it.laeqDb * 1e6) / 1e6 })
        assertEquals(listOf(106.0, 106.0, 106.0), log.entries.map { Math.round(it.lcPeakDb * 1e6) / 1e6 })
        assertEquals(listOf("built-in", "usb"), log.microphones())
    }

    @Test
    fun aSnapshotCanBeExportedWhileTheMeterLogsOn() {
        val log = LevelLog(zone = zone)
        val t = epoch(20, 0)
        log.fill(t, 2_000, 90.0)
        val stop = java.util.concurrent.atomic.AtomicBoolean()
        val started = java.util.concurrent.CountDownLatch(1)
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable>()
        val writer = Thread {
            var s = 2_000
            while (!stop.get()) {
                log.add(reading(90.0), (t + s++) * 1000)
                started.countDown()
                Thread.sleep(1) // seconds come much faster than in the meter, but the log doesn't run away on a slow machine
            }
        }.apply {
            isDaemon = true
            setUncaughtExceptionHandler { _, e -> failure.set(e) }
            start()
        }
        started.await()
        try {
            repeat(20) {
                val copy = log.snapshot()
                val size = copy.size
                val record = SoundLevelRecords.from(copy, "Log", 0L, emptyList())
                assertEquals(size, record.curves.first().x.size)
                assertEquals(size, copy.size)
                log.blocks()
                log.status()
            }
        } finally {
            stop.set(true)
        }
        writer.join(10_000)
        assertEquals(null, failure.get())
    }

    @Test
    fun theSavedCurveIsInterruptedInAGap() {
        val log = LevelLog(zone = zone)
        val t = epoch(20, 0)
        log.fill(t, 3, 90.0)
        log.fill(t + 63, 2, 80.0)
        val record = SoundLevelRecords.from(log.snapshot(), "Log", 0L, emptyList())
        val curve = record.curves.first { it.key == "laeq_1s" }
        assertEquals(listOf(0.0, 1.0, 2.0, 3.0, 63.0, 64.0), curve.x.toList())
        assertEquals(listOf(false, false, false, true, false, false), curve.y.map { it.isNaN() })
        assertEquals(1.0, record.values.first { it.key == "not_logged" }.value, 1e-9)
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
