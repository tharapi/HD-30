package com.example

import com.example.audio.TunerPitchAnalyzer
import com.example.model.TemperamentMode
import com.example.model.TranspositionKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class TunerPitchAnalyzerTest {

    private fun generateHarmonicWave(
        frequencyHz: Double,
        sampleRate: Int = TunerPitchAnalyzer.SAMPLE_RATE,
        size: Int = TunerPitchAnalyzer.WINDOW_SIZE,
        amplitude: Float = 0.5f,
        harmonics: DoubleArray = doubleArrayOf(1.0, 0.45, 0.25, 0.12)
    ): FloatArray {
        val out = FloatArray(size)
        val norm = harmonics.sum().coerceAtLeast(1.0)
        for (i in 0 until size) {
            val t = i.toDouble() / sampleRate
            var v = 0.0
            for (h in harmonics.indices) {
                v += harmonics[h] * sin(2.0 * PI * frequencyHz * (h + 1) * t)
            }
            out[i] = ((v / norm) * amplitude).toFloat()
        }
        return out
    }

    @Test
    fun detectPitchYin_accuratelyTracksOrchestralPitches() {
        val testFrequencies = listOf(
            110.0,   // A2 (Bass / Cello / Trombone)
            233.08,  // Concert Bb3 (Band tuning note)
            440.0,   // Concert A4
            442.0,   // Orchestral A4 = 442 Hz
            880.0    // A5 (Flute / Violin)
        )
        for (targetHz in testFrequencies) {
            val wave = generateHarmonicWave(targetHz)
            val result = TunerPitchAnalyzer.detectPitchYin(wave)
            assertNotNull("Expected pitch detection for $targetHz Hz", result.frequencyHz)
            val detected = result.frequencyHz!!
            assertTrue(
                "Expected $targetHz Hz within 0.6 Hz, got $detected Hz",
                abs(detected - targetHz) < 0.6
            )
            assertTrue("Expected high clarity for clean harmonic tone", result.clarity > 0.85f)
        }
    }

    @Test
    fun detectPitchYin_rejectsSilenceAndLowNoise() {
        val silence = FloatArray(TunerPitchAnalyzer.WINDOW_SIZE) { 0f }
        val quietNoise = FloatArray(TunerPitchAnalyzer.WINDOW_SIZE) { i ->
            ((i % 7) - 3) * 0.0005f
        }
        assertNull(TunerPitchAnalyzer.detectPitchYin(silence).frequencyHz)
        assertNull(TunerPitchAnalyzer.detectPitchYin(quietNoise).frequencyHz)
    }

    @Test
    fun analyzePitch_handlesConcertAndTransposingInstruments() {
        // Concert Bb3 (233.08188 Hz) at A4 = 440 Hz
        val concertBb3Hz = 440.0 * Math.pow(2.0, (58 - 69) / 12.0)

        val concertReadout = TunerPitchAnalyzer.analyzePitch(
            detectedHz = concertBb3Hz,
            referenceA4Hz = 440.0,
            transposition = TranspositionKey.CONCERT_C,
            temperament = TemperamentMode.EQUAL,
            rootPitchClass = 10
        )
        assertEquals("Bb3", concertReadout.soundingNoteName)
        assertEquals("Bb3", concertReadout.writtenNoteName)
        assertTrue(concertReadout.isInTuneEt)
        assertEquals(0.0, concertReadout.centsFromEt, 0.1)

        // For Bb Trumpet / Clarinet (semitoneOffset = -2), Concert Bb3 is Written C4
        val bbInstrumentReadout = TunerPitchAnalyzer.analyzePitch(
            detectedHz = concertBb3Hz,
            referenceA4Hz = 440.0,
            transposition = TranspositionKey.BB,
            temperament = TemperamentMode.EQUAL,
            rootPitchClass = 10
        )
        assertEquals("Bb3", bbInstrumentReadout.soundingNoteName)
        assertEquals("C4", bbInstrumentReadout.writtenNoteName)
        assertTrue(bbInstrumentReadout.isInTuneEt)
    }

    @Test
    fun analyzePitch_detectsPureMajorThirdOffsetRelativeToRoot() {
        // Root = C (0), sounding E4 (MIDI 64) tuned to Pure Major 3rd (-13.686 cents from ET)
        val etE4Hz = 440.0 * Math.pow(2.0, (64 - 69) / 12.0)
        val pureE4Hz = etE4Hz * Math.pow(2.0, -13.686 / 1200.0)

        val readout = TunerPitchAnalyzer.analyzePitch(
            detectedHz = pureE4Hz,
            referenceA4Hz = 440.0,
            transposition = TranspositionKey.CONCERT_C,
            temperament = TemperamentMode.PURE,
            rootPitchClass = 0
        )
        assertEquals("E4", readout.writtenNoteName)
        assertNotNull(readout.pureTargetCentsFromEt)
        assertEquals(-13.686, readout.pureTargetCentsFromEt!!, 0.2)
        assertFalse("Pure M3 is -13.7 cents flat of ET", readout.isInTuneEt)
        assertTrue("Pure M3 should lock in-tune in Pure temperament", readout.isInTunePure)
    }
}
