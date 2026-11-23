package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.example.model.PitchTheory
import com.example.model.TemperamentMode
import com.example.model.TranspositionKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class TunerMeasurement(
    val isListening: Boolean = false,
    val isSignalDetected: Boolean = false,
    val frequencyHz: Double = 0.0,
    val rmsLevel: Float = 0f,
    val clarity: Float = 0f,
    val errorMessage: String? = null
)

data class PitchDetectionResult(
    val frequencyHz: Double?,
    val rmsLevel: Float,
    val clarity: Float
)

data class TunerPitchReadout(
    val soundingMidi: Int,
    val writtenMidi: Int,
    val soundingNoteName: String,
    val writtenNoteName: String,
    val targetEtFrequencyHz: Double,
    val detectedFrequencyHz: Double,
    val centsFromEt: Double,
    val pureTargetCentsFromEt: Double?,
    val pureIntervalName: String?,
    val isInTuneEt: Boolean,
    val isInTunePure: Boolean
)

/**
 * Pure-Kotlin YIN pitch detection and orchestral pitch analysis (transposition + Pure Just Intonation).
 * Designed for orchestral winds, brass, strings, and voice across A1 (55 Hz) to C7 (2,100 Hz).
 */
object TunerPitchAnalyzer {
    const val SAMPLE_RATE = 44100
    const val WINDOW_SIZE = 4096
    const val HOP_SIZE = 1024
    private const val MIN_FREQ_HZ = 55.0
    private const val MAX_FREQ_HZ = 2100.0
    private const val RMS_GATE = 0.008f
    private const val YIN_THRESHOLD = 0.16
    private const val IN_TUNE_TOLERANCE_CENTS = 3.0

    fun detectPitchYin(
        samples: FloatArray,
        sampleRate: Int = SAMPLE_RATE
    ): PitchDetectionResult {
        if (samples.size < 1024) {
            return PitchDetectionResult(null, 0f, 0f)
        }

        // 1. Compute DC-removed RMS energy
        var mean = 0.0
        for (s in samples) mean += s
        mean /= samples.size

        var sumSq = 0.0
        for (s in samples) {
            val centered = s - mean
            sumSq += centered * centered
        }
        val rms = sqrt(sumSq / samples.size).toFloat()
        if (rms < RMS_GATE) {
            return PitchDetectionResult(null, rms, 0f)
        }

        val halfLen = samples.size / 2
        val minTau = (sampleRate / MAX_FREQ_HZ).toInt().coerceAtLeast(16)
        val maxTau = (sampleRate / MIN_FREQ_HZ).toInt().coerceAtMost(halfLen - 2)
        if (maxTau <= minTau) {
            return PitchDetectionResult(null, rms, 0f)
        }

        // 2. Difference function d(tau) & Cumulative Mean Normalized Difference Function (CMNDF)
        val cmndf = DoubleArray(maxTau + 1)
        cmndf[0] = 1.0
        var runningSum = 0.0

        for (tau in 1..maxTau) {
            var diffSum = 0.0
            var i = 0
            while (i < halfLen) {
                val delta = (samples[i] - mean) - (samples[i + tau] - mean)
                diffSum += delta * delta
                i++
            }
            runningSum += diffSum
            cmndf[tau] = if (runningSum > 1e-12) diffSum * tau / runningSum else 1.0
        }

        // 3. Absolute threshold search (first local minimum below threshold prevents octave errors)
        var tauEstimate = -1
        var tau = minTau
        while (tau <= maxTau) {
            if (cmndf[tau] < YIN_THRESHOLD) {
                while (tau + 1 <= maxTau && cmndf[tau + 1] < cmndf[tau]) {
                    tau++
                }
                tauEstimate = tau
                break
            }
            tau++
        }

        if (tauEstimate == -1) {
            // Fall back to global minimum only if clarity is still strong
            var bestTau = minTau
            var bestVal = cmndf[minTau]
            for (t in (minTau + 1)..maxTau) {
                if (cmndf[t] < bestVal) {
                    bestVal = cmndf[t]
                    bestTau = t
                }
            }
            if (bestVal > 0.22) {
                return PitchDetectionResult(null, rms, (1.0 - bestVal).toFloat().coerceIn(0f, 1f))
            }
            tauEstimate = bestTau
        }

        val clarity = (1.0 - cmndf[tauEstimate]).toFloat().coerceIn(0f, 1f)

        // 4. Parabolic interpolation around tauEstimate for sub-sample frequency precision
        val refinedTau = if (tauEstimate in (minTau + 1) until maxTau) {
            val s0 = cmndf[tauEstimate - 1]
            val s1 = cmndf[tauEstimate]
            val s2 = cmndf[tauEstimate + 1]
            val denom = 2.0 * (2.0 * s1 - s2 - s0)
            if (abs(denom) > 1e-12) {
                tauEstimate + (s2 - s0) / denom
            } else {
                tauEstimate.toDouble()
            }
        } else {
            tauEstimate.toDouble()
        }

        if (refinedTau <= 0.0) {
            return PitchDetectionResult(null, rms, clarity)
        }
        val freqHz = sampleRate / refinedTau
        if (freqHz !in MIN_FREQ_HZ..MAX_FREQ_HZ) {
            return PitchDetectionResult(null, rms, clarity)
        }
        return PitchDetectionResult(freqHz, rms, clarity)
    }

    fun analyzePitch(
        detectedHz: Double,
        referenceA4Hz: Double,
        transposition: TranspositionKey,
        temperament: TemperamentMode,
        rootPitchClass: Int
    ): TunerPitchReadout {
        val exactMidi = 69.0 + 12.0 * (ln(detectedHz / referenceA4Hz) / ln(2.0))
        val soundingMidi = exactMidi.roundToInt().coerceIn(21, 108)
        val writtenMidi = (soundingMidi - transposition.semitoneOffset).coerceIn(21, 108)
        val targetEtHz = referenceA4Hz * 2.0.pow((soundingMidi - 69) / 12.0)
        val centsFromEt = (1200.0 * (ln(detectedHz / targetEtHz) / ln(2.0))).coerceIn(-50.0, 50.0)

        val pureInfo = if (temperament == TemperamentMode.PURE) {
            PitchTheory.calculatePitchInfo(
                writtenMidi = writtenMidi,
                transposition = transposition,
                referenceA4Hz = referenceA4Hz,
                temperament = TemperamentMode.PURE,
                rootPitchClass = rootPitchClass
            )
        } else {
            null
        }

        val pureTargetCents = pureInfo?.centsOffsetFromEt
        val isInTuneEt = abs(centsFromEt) <= IN_TUNE_TOLERANCE_CENTS
        val isInTunePure = if (pureTargetCents != null) {
            abs(centsFromEt - pureTargetCents) <= IN_TUNE_TOLERANCE_CENTS
        } else {
            isInTuneEt
        }

        return TunerPitchReadout(
            soundingMidi = soundingMidi,
            writtenMidi = writtenMidi,
            soundingNoteName = PitchTheory.noteNameWithOctave(soundingMidi),
            writtenNoteName = PitchTheory.noteNameWithOctave(writtenMidi),
            targetEtFrequencyHz = targetEtHz,
            detectedFrequencyHz = detectedHz,
            centsFromEt = centsFromEt,
            pureTargetCentsFromEt = pureTargetCents,
            pureIntervalName = pureInfo?.intervalName,
            isInTuneEt = isInTuneEt,
            isInTunePure = isInTunePure
        )
    }
}

/**
 * Real-time microphone pitch capture engine using Android [AudioRecord] + YIN detection.
 */
class TunerAudioEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var captureJob: Job? = null

    private val _state = MutableStateFlow(TunerMeasurement())
    val state: StateFlow<TunerMeasurement> = _state.asStateFlow()

    @SuppressLint("MissingPermission")
    fun start() {
        if (captureJob?.isActive == true) return
        _state.value = TunerMeasurement(isListening = true, errorMessage = null)

        captureJob = scope.launch {
            val minBytes = AudioRecord.getMinBufferSize(
                TunerPitchAnalyzer.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBytes <= 0) {
                _state.value = TunerMeasurement(
                    isListening = false,
                    errorMessage = "Microphone audio configuration is not supported on this device."
                )
                return@launch
            }
            val bufferBytes = maxOf(minBytes * 2, TunerPitchAnalyzer.WINDOW_SIZE * 2)

            val recorder = createRecorder(bufferBytes)
            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                try {
                    recorder?.release()
                } catch (_: Throwable) {
                }
                _state.value = TunerMeasurement(
                    isListening = false,
                    errorMessage = "Unable to open microphone. Check microphone permission."
                )
                return@launch
            }

            val hopPcm = ShortArray(TunerPitchAnalyzer.HOP_SIZE)
            val ringWindow = FloatArray(TunerPitchAnalyzer.WINDOW_SIZE)
            var filledSamples = 0
            var smoothedFreqHz = 0.0
            var silentHops = 0

            try {
                recorder.startRecording()
                while (isActive) {
                    val readCount = recorder.read(hopPcm, 0, hopPcm.size)
                    if (readCount <= 0) continue

                    // Shift sliding analysis window left and append latest PCM hop
                    if (readCount < ringWindow.size) {
                        System.arraycopy(
                            ringWindow,
                            readCount,
                            ringWindow,
                            0,
                            ringWindow.size - readCount
                        )
                        val dstStart = ringWindow.size - readCount
                        for (i in 0 until readCount) {
                            ringWindow[dstStart + i] = hopPcm[i] / 32768f
                        }
                    } else {
                        for (i in ringWindow.indices) {
                            ringWindow[i] = hopPcm[i] / 32768f
                        }
                    }

                    filledSamples = (filledSamples + readCount).coerceAtMost(ringWindow.size)
                    if (filledSamples < ringWindow.size) continue

                    val result = TunerPitchAnalyzer.detectPitchYin(
                        samples = ringWindow,
                        sampleRate = TunerPitchAnalyzer.SAMPLE_RATE
                    )
                    val normalizedRms = (result.rmsLevel * 4.5f).coerceIn(0f, 1f)

                    if (result.frequencyHz != null) {
                        silentHops = 0
                        val rawHz = result.frequencyHz
                        smoothedFreqHz = if (smoothedFreqHz <= 0.0) {
                            rawHz
                        } else {
                            // Jump immediately on new note (> 80 cents jump); smooth gently within same note
                            val ratio = rawHz / smoothedFreqHz
                            if (ratio > 1.048 || ratio < 0.954) {
                                rawHz
                            } else {
                                smoothedFreqHz * 0.65 + rawHz * 0.35
                            }
                        }
                        _state.value = TunerMeasurement(
                            isListening = true,
                            isSignalDetected = true,
                            frequencyHz = smoothedFreqHz,
                            rmsLevel = normalizedRms,
                            clarity = result.clarity,
                            errorMessage = null
                        )
                    } else {
                        silentHops++
                        val keepHold = silentHops <= 12 && smoothedFreqHz > 0.0
                        if (!keepHold) {
                            smoothedFreqHz = 0.0
                        }
                        _state.value = TunerMeasurement(
                            isListening = true,
                            isSignalDetected = keepHold,
                            frequencyHz = if (keepHold) smoothedFreqHz else 0.0,
                            rmsLevel = normalizedRms,
                            clarity = if (keepHold) _state.value.clarity else 0f,
                            errorMessage = null
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                _state.value = TunerMeasurement(
                    isListening = false,
                    errorMessage = "Microphone permission is required for the Tuner."
                )
            } catch (e: Throwable) {
                _state.value = TunerMeasurement(
                    isListening = false,
                    errorMessage = e.localizedMessage ?: "Microphone capture stopped unexpectedly."
                )
            } finally {
                try {
                    if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder.stop()
                    }
                    recorder.release()
                } catch (_: Throwable) {
                }
                if (_state.value.errorMessage == null) {
                    _state.value = TunerMeasurement(isListening = false)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createRecorder(bufferBytes: Int): AudioRecord? {
        val sources = listOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            try {
                val candidate = AudioRecord(
                    source,
                    TunerPitchAnalyzer.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    return candidate
                }
                candidate.release()
            } catch (_: Throwable) {
            }
        }
        return null
    }

    fun stop() {
        captureJob?.cancel()
        captureJob = null
        _state.value = TunerMeasurement(isListening = false)
    }

    fun release() {
        stop()
        scope.cancel()
    }
}
